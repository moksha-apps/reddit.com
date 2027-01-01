import type { Command, CommandSteps, FeedHandle, NetResponse, PageRuntime } from "@moksha/page";
import { attr, until, unwrap, wait } from "./dom.ts";
import { shell } from "./identity.ts";
import { note, type Named } from "./record.ts";
import { byViewer, editor, matchesText, opener, parent, sendButton, type Destination, type Editor } from "./replyTarget.ts";

interface Input extends Named { key: string; owner: string; text: string }
interface Prepared {
  key: string; owner: string; name: string; page: string; target: Destination; node: HTMLElement;
  open: HTMLElement | null; box: Editor | null; button?: HTMLElement;
  marker: string; signal: AbortSignal; feed: FeedHandle; expires: number;
  started: boolean; entered: boolean; sent: boolean; done: boolean; stop?: () => void;
}

let network: PageRuntime["net"] | undefined;
export function enableReplies(page: PageRuntime) { network = page.net; }

const OPEN = "data-mk-reply-open";
const FIELD = "data-mk-reply-editor";
const SEND = "data-mk-reply-send";
let current: Prepared | null = null;
let serial = 0;

function release(action: Prepared) {
  action.stop?.();
  action.open?.removeAttribute(OPEN);
  action.box?.field.removeAttribute(FIELD);
  action.button?.removeAttribute(SEND);
  if (current === action) current = null;
}

function here(action: Prepared) {
  const viewer = shell(document);
  return current === action && !action.signal.aborted && viewer?.id === action.owner &&
    viewer.name === action.name && location.href === action.page;
}

const empty = (field: HTMLElement) => !field.textContent && !field.innerText.trim();

/** Prepare an empty editor or a way to open one. The draft never enters a feed key. */
export async function prepareReply(key: string, target: Destination, signal: AbortSignal, feed: FeedHandle) {
  const viewer = shell(document);
  const page = location.href;
  if (!network || !viewer?.name || location.pathname.replace(/\/$/, "") !== target.path.replace(/\/$/, ""))
    return feed.set({ phase: "failed", reason: "destination" });
  feed.set({ phase: "preparing" });
  const found = await until(() => {
    const node = parent(document, target);
    if (!node) return null;
    const box = editor(target);
    if (box) return empty(box.field) ? { node, box, open: null } : null;
    const open = opener(node, target);
    return open ? { node, box: null, open } : null;
  }, signal, 2_500);
  if (signal.aborted) return;
  if (!found || location.href !== page || shell(document)?.id !== viewer.id)
    return feed.set({ phase: "failed", reason: "editor" });
  if (current) return feed.set({ phase: "failed", reason: "busy" });
  const action: Prepared = {
    ...found, key, target, owner: viewer.id, name: viewer.name, page, signal, feed, marker: String(++serial),
    expires: performance.now() + 12_000, started: false, entered: false, sent: false, done: false,
  };
  current = action;
  action.open?.setAttribute(OPEN, action.marker);
  action.box?.field.setAttribute(FIELD, action.marker);
  signal.addEventListener("abort", () => release(action), { once: true });
  feed.set({ phase: "ready" });
}

async function locateField(action: Prepared) {
  await wait(0);
  const box = await until(() => here(action) && editor(action.target), action.signal, 2_000);
  if (!box || !here(action) || !empty(box.field)) return;
  action.box = box;
  box.field.setAttribute(FIELD, action.marker);
}

function exact(action: Prepared, text: string) {
  const box = editor(action.target);
  if (!box || box.host !== action.box?.host || box.field !== action.box.field ||
      box.field.innerText !== text || box.field.textContent !== text) return null;
  return sendButton(box, action.target);
}

async function locateSubmit(action: Prepared, text: string) {
  await wait(0);
  const button = await until(() => here(action) && exact(action, text), action.signal, 2_500);
  if (!button || !here(action)) return;
  action.button = button;
  button.setAttribute(SEND, action.marker);
}

/** A new server ID from this submission is evidence. A matching row already in the discussion is not. */
function accepted(reply: NetResponse, action: Prepared, args: Input, before: Set<string>, sent: number) {
  if (!here(action) || !action.sent || action.done || reply.method !== "POST" || reply.status < 200 ||
      reply.status >= 300 || reply.sentAt === undefined || reply.sentAt < sent) return;
  const url = new URL(reply.url, location.origin);
  if (url.origin !== location.origin || url.pathname !== "/svc/shreddit/" + action.target.post + "/create-comment") return;
  const result = new DOMParser().parseFromString(reply.body, "text/html");
  unwrap(result);
  const nodes = result.querySelectorAll("shreddit-comment");
  const node = nodes[0];
  const created = attr(node, "thingid");
  if (nodes.length !== 1 || !node || before.has(created) || !byViewer(node, action.target, action.name) ||
      !matchesText(node, args.text)) return;
  action.done = true;
  note(args, true);
  action.feed.set({ phase: "answered", created });
  release(action);
}

export const comment: Command<Input> = (_, args): CommandSteps => {
  const action = current;
  if (!action || !here(action) || args.key !== action.key || args.owner !== action.owner ||
      args.target !== "comment " + action.target.id || action.started || action.entered || action.sent ||
      typeof args.text !== "string" || !args.text || args.text !== args.text.trim() ||
      args.text.length > 2_000 || /[\u0000-\u001f\u007f]/.test(args.text)) {
    throw new Error("The reply is no longer available");
  }
  const locate = (name: string) => ({ css: "[" + name + '="' + action.marker + '"]', pierce: true, strict: true });
  const steps: CommandSteps["steps"] = [];
  if (action.open) steps.push({ op: "click", target: locate(OPEN), timeoutMs: 750 });
  steps.push(
    { op: "type", target: locate(FIELD), text: args.text, timeoutMs: 2_500 },
    { op: "focus", target: locate(SEND), timeoutMs: 3_000 },
    { op: "click", target: locate(SEND), timeoutMs: 750 },
  );
  return {
    steps,
    guard(element, completed) {
      if (!here(action) || action.sent || !element?.isConnected || performance.now() >= action.expires ||
          parent(document, action.target) !== action.node) return false;
      const step = completed - Number(!!action.open);
      if (step === -1) {
        if (action.started || element !== action.open || editor(action.target) ||
            opener(action.node, action.target) !== element) return false;
        action.started = true;
        void locateField(action);
        return true;
      }
      if (step === 0) {
        const box = editor(action.target);
        if (action.entered || !box || box.host !== action.box?.host || box.field !== element ||
            action.box.field !== element || !empty(box.field)) return false;
        action.entered = true;
        void locateSubmit(action, args.text);
        return true;
      }
      if (!action.entered || action.button !== element || exact(action, args.text) !== element) return false;
      if (step === 1) return true;
      if (step !== 2 || !network || (element.getRootNode() as Document | ShadowRoot).activeElement !== element) return false;
      const before = new Set([...document.querySelectorAll("shreddit-comment")].map(row => attr(row, "thingid")));
      const sent = Date.now();
      action.stop = network.tap(["/create-comment"], reply => accepted(reply, action, args, before, sent));
      action.sent = true;
      action.feed.set({ phase: "sent" });
      return true;
    },
    until: () => action.done,
    deadlineMs: 16_000,
  };
};
