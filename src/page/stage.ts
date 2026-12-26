import type { Command, FeedHandle, NetResponse, Step } from "@moksha/page";
import type { Ask, Ready, Stage } from "./area.ts";
import { areas } from "./areas/index.ts";
import { clear, Unready } from "./controls.ts";
import { wait } from "./dom.ts";
import { note, settled } from "./record.ts";
import { Refused } from "./transport.ts";

/** A control that is ready, and what became of pressing it. */
interface Prepared { key: string; ready: Ready; feed: FeedHandle }
interface Attempt { target: string; submissionId: string; attemptId: string; startedAt: number; prepared: Prepared }

const RECENT_MAX = 60;
const MARK = "data-mk-control";
const stages = new Map<string, Stage>();
let current: Prepared | null = null;
let active: Attempt | null = null;

function find(kind: string): Stage {
  if (!stages.size) for (const area of areas) for (const [name, stage] of Object.entries(area.stages ?? {})) {
    if (stages.has(name)) throw new Error(`Two parts prepare ${name}`);
    stages.set(name, stage);
  }
  const stage = stages.get(kind);
  if (!stage) throw new Error(`Nothing prepares ${kind}`);
  return stage;
}

/** Lets go of the prepared control, wherever it is. */
function release() {
  for (const part of [current?.ready.target, current?.ready.field]) part?.removeAttribute(MARK);
  current = null;
  clear();
}

/**
 * Makes Reddit's editor ready to be typed into. What stands in it goes: the old words of an edit, or a draft that
 * Reddit kept. Reddit's sheet about its own app takes the cursor away for as long as it is open, so it is answered
 * with its own Continue button, and the cursor has to stay before anything is typed.
 */
async function empty(field: HTMLElement) {
  const active = () => (field.getRootNode() as Document | ShadowRoot).activeElement === field;
  for (let pass = 0; pass < 20; pass++) {
    document.querySelector<HTMLElement>('#xpromo-bottom-sheet button[title="Continue"], [id^="xpromo"] [data-testid="secondary-button"]')?.click();
    field.focus({ preventScroll: true });
    document.getSelection()?.selectAllChildren(field);
    // The editor learns of the selection from an event that comes a moment later.
    await wait(80);
    if (!active()) continue;
    if (!field.textContent) return;
    // Its large editor puts back what is taken out behind its back, so it is asked first. The small one leaves this
    // to the browser.
    const asked = new InputEvent("beforeinput", { inputType: "deleteContentBackward", bubbles: true, cancelable: true, composed: true });
    if (field.dispatchEvent(asked)) document.execCommand("delete");
    await wait(60);
  }
  throw new Unready("slow");
}

/** Text as an editor takes it: a line at a time, with a break or an empty line in between. */
const pieces = (text: string) => text.replace(/\r\n?/g, "\n").split(/(\n\n+|\n)/).filter(Boolean).map(piece => /^\n\n+$/.test(piece) ? "\n\n" : piece);

/** Prepares one control while the applet watches this key. The page holds one at a time. */
export async function prepare(key: string, signal: AbortSignal, feed: FeedHandle) {
  release();
  signal.addEventListener("abort", () => { if (!current || current.key === key) release(); });
  feed.set({ phase: "preparing" });
  try {
    const ask = JSON.parse(key) as Ask;
    let ready = await find(ask.kind)(ask, signal);
    for (let pass = 0; pass < 4 && !ready.target && outdated(ask) && !signal.aborted; pass++) {
      await wait(1000);
      ready = await find(ask.kind)(ask, signal);
    }
    // The page still shows the state from before the last press, so "already so" would be a guess.
    if (!ready.target && outdated(ask)) throw new Unready("slow");
    if (signal.aborted) return;
    if (ready.field?.isContentEditable) await empty(ready.field);
    if (signal.aborted) return;
    ready.target?.setAttribute(MARK, "press");
    ready.field?.setAttribute(MARK, "field");
    current = { key, ready, feed };
    if (ready.refuses) void refusing(current);
    if (!ready.refuses?.()) feed.set({ phase: ready.target ? "ready" : "already" });
  } catch (error) {
    if (signal.aborted) return;
    clear();
    feed.set({ phase: "failed", reason: error instanceof Unready ? error.reason : error instanceof Refused ? "refused" : "missing", code: error instanceof Refused ? error.status : 0 });
  }
}

/** Watches a form that can say no by itself, before the press or after it. It sends nothing in that case. */
async function refusing(prepared: Prepared) {
  for (let left = 200; left > 0 && current === prepared; left--) {
    const why = prepared.ready.refuses!();
    if (why) {
      if (active?.prepared === prepared) { note(active, false); active = null; }
      prepared.feed.set({ phase: "answered", accepted: false, message: why, result: "" });
      return;
    }
    await wait(150);
  }
}

/** What Reddit last accepted for each switch, because its pages show the old state for a moment afterwards. */
const recent = new Map<string, { value: unknown; at: number }>();
const same = (ask: Ask) => `${ask.kind} ${ask.id} ${ask.at ?? ""} ${ask.part ?? ""}`;
const outdated = (ask: Ask) => { const last = recent.get(same(ask)); return !!last && last.value !== ask.value && Date.now() - last.at < 30_000; };

interface Press { target: string; submissionId: string; attemptId: string; key: string; text?: string }

/** Presses the prepared control once. The attempt is noted right before the press and at no other time. */
export const press: Command<Press> = (_, args) => {
  const prepared = current;
  if (!prepared || prepared.key !== args.key || !prepared.ready.target?.isConnected) throw new Error("The control is no longer ready");
  const { target, field } = prepared.ready;
  if (!!field !== (typeof args.text === "string")) throw new Error("The control does not take this");
  const at = (name: string) => ({ css: `[${MARK}="${name}"]`, pierce: true });
  // The host's `fill` takes plain fields only, and Reddit's editor is typed into.
  const write: Step[] = !field ? [] : field.isContentEditable
    ? pieces(args.text!).map(text => ({ op: "type", target: at("field"), text, force: true }))
    : [{ op: "fill", target: at("field"), value: args.text!, force: true }];
  const typed = write.length;
  // Reddit's forms take whatever has the focus for what was pressed, so the control gets it first, as under a finger.
  if (field) write.push(
    { op: "wait", for: { target: { css: `[${MARK}="press"]:not([disabled])`, pierce: true }, state: "attached" }, timeoutMs: 3000 },
    { op: "focus", target: at("press"), force: true },
  );
  const last = write.length;
  return {
    steps: [
      ...write,
      { op: "click" as const, target: at("press"), force: true },
    ],
    guard: (element: Element | null, completed: number) => {
      if (current !== prepared || element !== (completed < typed ? field : target)) return false;
      if (completed === last && prepared.ready.holds?.() === false) return false;
      if (completed === last) active = { target: args.target, submissionId: args.submissionId, attemptId: args.attemptId, startedAt: Date.now(), prepared };
      return true;
    },
    until: () => settled(args.submissionId),
    deadlineMs: 14_000,
  };
};

const decode = (text: string) => { try { return decodeURIComponent(text.replace(/\+/g, " ")); } catch { return text; } };

/** The words of Reddit's refusal, when it gave any. */
function refusal(reply: any): string {
  const first = [...(reply?.errors ?? []), ...Object.values<any>(reply?.data ?? {}).flatMap(value => [...(value?.errors ?? []), ...(value?.fieldErrors ?? [])])][0];
  return typeof first === "string" ? first : String(first?.message ?? "");
}

/** Reads Reddit's reply to the press. A reply counts only when it names the same thing and was asked for afterwards. */
export function settle(response: NetResponse) {
  const attempt = active;
  if (!attempt || response.method !== "POST") return;
  if (response.sentAt !== undefined && response.sentAt < attempt.startedAt - 50) return;
  const { ready, feed } = attempt.prepared;
  const { origin, pathname: path } = new URL(response.url, location.origin);
  if (origin !== location.origin) return;
  const sent = decode(response.requestBody ?? "");
  const operation = /"operation"\s*:\s*"(\w+)"/.exec(sent)?.[1];
  const graphql = /^\/svc\/shreddit\/graphql\/?$/.test(path);
  if (!ready.answers.some(answer => {
    if (graphql) return answer === operation;
    if (!answer.startsWith("/")) return false;
    return path.endsWith(answer) || path.includes(answer + "/");
  })) return;
  if (ready.names && !sent.includes(ready.names) && !path.includes(ready.names)) return;
  let accepted = response.status === 200;
  let message = "";
  if (operation) {
    try {
      const reply = JSON.parse(response.body);
      const values = Object.values<any>(reply?.data ?? {});
      accepted &&= !reply?.errors?.length && values.length > 0 && values.every(value => value?.ok === true);
      message = accepted ? "" : refusal(reply);
    } catch { return; }
  }
  const result = accepted ? ready.result?.(response.body) ?? "" : "";
  if (accepted && ready.proves && !result) return;
  active = null;
  if (accepted) {
    const ask = JSON.parse(attempt.prepared.key) as Ask;
    if (recent.size > RECENT_MAX) recent.clear();
    recent.set(same(ask), { value: ask.value, at: Date.now() });
  }
  note(attempt, accepted);
  feed.set({ phase: "answered", accepted, message, result });
}
