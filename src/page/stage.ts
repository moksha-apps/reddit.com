import type { Command, FeedHandle } from "@moksha/page";
import type { Effect } from "./area.ts";
import { until, wait } from "./dom.ts";
import { shell } from "./identity.ts";
import { note, type Named } from "./record.ts";
import { mark, menuStatus, optionStatus, standing } from "./targets.ts";
import { prepareReply } from "./replies.ts";

interface Press extends Named { owner: string; key: string }
interface Prepared {
  key: string;
  owner: string;
  page: string;
  kind: string;
  id: string;
  path: string;
  from: number;
  to: number;
  effect: Effect;
  node: HTMLElement;
  button: HTMLElement;
  choice?: HTMLElement;
  marker: string;
  firstUntil: number;
  opening?: { command: Press; expires: number };
  feed: FeedHandle;
  signal: AbortSignal;
  pressed: boolean;
  done: boolean;
}

const FIRST_WINDOW = 6_000;
const OPTION_WINDOW = 4_000;
const CONTROL = "data-mk-control";
const CHOICE = "data-mk-menu-choice";
let serial = 0;
let current: Prepared | null = null;

function release(action: Prepared) {
  action.button.removeAttribute(CONTROL);
  action.choice?.removeAttribute(CHOICE);
  if (current === action) current = null;
}

/** Preparation only reads and labels a control. It never opens a menu or sends a website change. */
export async function prepare(key: string, signal: AbortSignal, feed: FeedHandle) {
  if (current && !current.done && !current.signal.aborted) return feed.set({ phase: "failed", reason: "busy" });
  const request = JSON.parse(key);
  const { kind, id, path, from, value: to, desk, inspect } = request;
  if (kind === "comment" && desk === true && typeof path === "string") return prepareReply(key, request, signal, feed);
  const owner = shell(document)?.id;
  const page = location.href;
  const effect = typeof kind === "string" && typeof path === "string" && typeof id === "string" && mark(kind, id, path);
  if (!effect || !owner || !Number.isInteger(from) || !Number.isInteger(to) || from === to ||
      (desk ? location.pathname.replace(/\/$/, "") !== path.replace(/\/$/, "") : location.pathname !== "/")) {
    return feed.set({ phase: "failed", reason: "destination" });
  }
  feed.set({ phase: "preparing" });
  const find = () => effect.find(document, id, path);
  const readyBy = performance.now() + 5_200;
  const initial = find() ?? (desk ? await until(find, signal, 2_200) : null);
  if (!initial) return feed.set({ phase: "failed", reason: "absent" });
  // A post or comment can replace its server-rendered menu during hydration. Only the
  // pre-input read may follow that replacement, and the new control must settle from scratch.
  let node = initial;
  let prior: HTMLElement | null = null;
  let priorState: number | null = null;
  let since = 0;
  const ready = await until(() => {
    if (page !== location.href || shell(document)?.id !== owner) return { changed: true };
    if (effect.option) {
      const found = find();
      if (node !== found) prior = null;
      if (!found) return null;
      node = found;
    }
    const now = effect.state(node, true);
    if (now !== priorState) { prior = null; priorState = now; }
    if (now === null) return null;
    if (now !== from && !inspect) return { now };
    const button = inspect ? effect.control(node, now, 1 - now) : effect.control(node, from, to);
    if (effect.option) {
      const custom = node.localName.includes("-") && typeof customElements !== "undefined";
      const mounted = custom ? node.matches(":defined") : document.readyState === "complete";
      if (!button || document.readyState === "loading" || !mounted) {
        prior = null;
        return null;
      }
      if (prior !== button) { prior = button; since = performance.now(); }
      if (performance.now() - since < 240) return null;
    }
    return button ? { now, button } : null;
  }, signal, !desk ? 600 : effect.option ? Math.max(0, readyBy - performance.now()) : 3_000);
  if (signal.aborted) return;
  if (ready?.changed || page !== location.href || shell(document)?.id !== owner || find() !== node) {
    return feed.set({ phase: "failed", reason: "changed" });
  }
  // A deliberate status read never registers a press or labels a DOM element.
  if (inspect === true) {
    const now = effect.state(node, true);
    if (now === null) return feed.set({ phase: "failed", reason: "state" });
    const control = effect.control(node, now, 1 - now);
    const available = !!control && ready?.button === control;
    return feed.set({ phase: "inspected", now, available, reason: available ? "" : control ? "settling" : menuStatus(node) });
  }
  if (!ready) return feed.set({ phase: "failed", reason: effect.state(node, true) === null ? "state" : "control" });
  if (ready.now === to) return feed.set({ phase: "already" });
  if (ready.now !== from) return feed.set({ phase: "changed", now: ready.now });
  if (!ready.button || current) return feed.set({ phase: "failed", reason: "unclear" });

  const marker = String(++serial);
  const action: Prepared = {
    key, owner, page, kind, id, path, from, to, effect, node, button: ready.button,
    marker, firstUntil: performance.now() + FIRST_WINDOW, feed, signal, pressed: false, done: false,
  };
  current = action;
  action.button.setAttribute(CONTROL, marker);
  signal.addEventListener("abort", () => release(action), { once: true });
  feed.set({ phase: "ready" });
}

function owned(action: Prepared): boolean {
  return !action.signal.aborted && current === action && action.page === location.href &&
    shell(document)?.id === action.owner;
}

function matches(action: Prepared, args: Press) {
  return (!action.opening || action.opening.command === args) &&
    args.key === action.key && args.owner === action.owner &&
    args.target === (action.kind + " " + action.id).toLowerCase();
}

const expired = (action: Prepared) => performance.now() >= (action.opening?.expires ?? action.firstUntil);

function refusal(action: Prepared, args: Press) {
  if (action.done || action.pressed || !owned(action) || !matches(action, args)) return "changed";
  if (expired(action)) return "expired";
  return action.effect.find(document, action.id, action.path) === action.node &&
    action.effect.state(action.node, true) === action.from ? null : "changed";
}

function finish(action: Prepared, args: Press, accepted: boolean | null, reason = "") {
  if (action.done || !owned(action) || !matches(action, args) || accepted === false && action.pressed) return;
  action.done = true;
  if (accepted !== null) note(args, accepted);
  action.feed.set(accepted === null ? { phase: "unsure" } : { phase: "answered", accepted, reason });
  release(action);
}

/** Only label an option in the exact menu this command just opened. The SDK rechecks it at input time. */
async function locateOption(action: Prepared, args: Press) {
  await wait(0);
  const choice = await until(() => action.effect.option?.(action.node, action.to, action.button), action.signal, 2_500);
  const stopped = refusal(action, args);
  if (stopped) return finish(action, args, false, stopped);
  if (!choice) return finish(action, args, false, optionStatus(action.node, action.button));
  action.choice = choice;
  choice.setAttribute(CHOICE, action.marker);
}

/** A DOM update alone may be optimistic. Require a new server page for this owner and exact item. */
async function verify(action: Prepared, args: Press) {
  const controller = new AbortController();
  const abort = () => controller.abort();
  action.signal.addEventListener("abort", abort, { once: true });
  const timer = setTimeout(abort, 7_500);
  try {
    for (const pause of [550, 1_100]) {
      await wait(pause);
      if (!owned(action) || controller.signal.aborted) break;
      const state = await standing(action.kind, action.id, action.path, controller.signal);
      if (!state || state.owner !== action.owner || !owned(action)) break;
      if (state.value === action.to) return finish(action, args, true);
      if (state.value !== action.from) break;
    }
  } catch {
    // A lost, refused or unreadable check says nothing about whether the earlier press reached Reddit.
  } finally {
    clearTimeout(timer);
    action.signal.removeEventListener("abort", abort);
  }
  finish(action, args, null);
}

export const press: Command<Press> = (_, args) => {
  const action = current;
  if (!action || action.opening) throw new Error("This change is no longer available");
  const blocked = refusal(action, args);
  if (blocked) {
    if (blocked === "expired") finish(action, args, false, blocked);
    throw new Error("This change is no longer available");
  }
  const menu = !!action.effect.option;
  // The verified phone opener can wait for pointer input. Never send a second tap or
  // synthesize additional events for the actual Save, Follow or direct action.
  const touch = menu && action.node.matches("shreddit-post-overflow-menu[post-id]");
  const click = (attribute: string, timeoutMs: number) => ({
    op: "click" as const,
    gesture: touch && attribute === CONTROL ? "tap" as const : "click" as const,
    target: { css: "[" + attribute + '="' + action.marker + '"]', pierce: true, strict: true },
    timeoutMs,
  });
  const steps = [click(CONTROL, menu ? 1_500 : 750)];
  if (menu) steps.push(click(CHOICE, 3_200));
  return {
    steps,
    guard(element: Element | null, completed: number) {
      const { effect, node, from, to } = action;
      const stopped = refusal(action, args);
      if (completed === 0) {
        if (action.opening) return false;
        if (stopped === "expired") finish(action, args, false, stopped);
        if (stopped || !element?.isConnected || element !== action.button || effect.control(node, from, to) !== element) return false;
        if (menu && effect.option?.(node, to, action.button)) return false;
        if (expired(action)) { finish(action, args, false, "expired"); return false; }
        if (menu) {
          // Start a fresh, bounded window only after the opener passes its own guard.
          action.opening = { command: args, expires: performance.now() + OPTION_WINDOW };
          void locateOption(action, args);
          return true;
        }
      } else {
        if (completed !== 1 || !menu || action.opening?.command !== args || action.pressed) return false;
        if (stopped || !element?.isConnected || element !== action.choice || effect.option?.(node, to, action.button) !== element) {
          // The only completed input opened the menu. No option was pressed.
          finish(action, args, false, stopped ?? "changed");
          return false;
        }
        if (expired(action)) { finish(action, args, false, "expired"); return false; }
      }
      action.pressed = true;
      action.feed.set({ phase: "sent" });
      void verify(action, args);
      return true;
    },
    until: () => action.done,
    deadlineMs: 12_000,
  };
};
