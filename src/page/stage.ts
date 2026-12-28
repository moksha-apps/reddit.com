import type { Command, FeedHandle, NetResponse, Step } from "@moksha/page";
import type { Ask, Ready, Stage } from "./area.ts";
import { areas } from "./areas/index.ts";
import { clear, empty, Unready } from "./controls.ts";
import { wait } from "./dom.ts";
import { note, settled } from "./record.ts";
import { Refused } from "./transport.ts";

/** A control that is ready, and what became of pressing it. */
interface Prepared { key: string; ready: Ready; feed: FeedHandle; handed?: boolean }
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

/** Lets go of the prepared control, wherever it is. A form that was handed to the person stays open. */
function release() {
  const handed = current?.handed;
  for (const part of [current?.ready.target, current?.ready.field]) part?.removeAttribute(MARK);
  current = null;
  if (!handed) clear();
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

/** With [stays] the person can be shown the filled form, so it is left as it is when it cannot be sent from here. */
interface Press { target: string; submissionId: string; attemptId: string; key: string; text?: string; stays?: boolean }

/** Words as they are compared: an editor cuts them into its own lines, and marks an empty place with a sign nobody sees. */
const bare = (text: string) => text.replace(/[\s\u200b\u200c\u200d\u2060\ufeff]+/g, "");

/**
 * Whether the form holds exactly what is to be sent, read from the page as it is now: these words in its field, and
 * everything else that was chosen. What cannot be read does not. An editor that turned a sign into a list or a
 * heading has other words than these.
 */
function sound({ ready: { field, holds } }: Prepared, text = ""): boolean {
  try {
    if (field && !field.isConnected) return false;
    if (field?.isContentEditable && bare(field.textContent ?? "") !== bare(text)) return false;
    if (field && !field.isContentEditable && (field as HTMLInputElement).value.replace(/\r\n?/g, "\n") !== text.replace(/\r\n?/g, "\n")) return false;
    return holds?.() !== false;
  } catch { return false; }
}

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
  // A form without words to type gets the focus too, so that the host counts it as begun and a restart remembers it.
  else if (args.stays) write.push({ op: "focus", target: at("press"), force: true });
  const last = write.length;
  return {
    steps: [
      ...write,
      { op: "click" as const, target: at("press"), force: true },
    ],
    guard: (element: Element | null, completed: number) => {
      if (current !== prepared || element !== (completed < typed ? field : target)) return false;
      if (completed === last && !sound(prepared, args.text)) {
        // Nothing was pressed, and the applet hears so. The person can do it on Reddit's page. A form that is filled in
        // stays there for them, and then only they know whether it was sent, so that attempt keeps no answer.
        if (args.stays) prepared.handed = true; else note(args, false);
        prepared.feed.set({ phase: "handed" });
        return false;
      }
      if (completed === last) active = { target: args.target, submissionId: args.submissionId, attemptId: args.attemptId, startedAt: Date.now(), prepared };
      return true;
    },
    until: () => settled(args.submissionId),
    deadlineMs: 14_000,
  };
};

const decode = (text: string) => { try { return decodeURIComponent(text.replace(/\+/g, " ")); } catch { return text; } };

/**
 * What a reply says about the press: Reddit took it, or refused it by saying so about this very thing. Null when it
 * says neither, as an empty reply or a failure of its servers does. Reddit may have done it all the same then.
 */
function verdict({ status, body }: NetResponse, operation = ""): { accepted: boolean; message: string } | null {
  if (!operation) return status === 200 && body.trim() ? { accepted: true, message: "" } : null;
  let reply: any;
  try { reply = JSON.parse(body); } catch { return null; }
  const values = Object.values<any>(reply?.data ?? {});
  const wrong = values.flatMap(value => [...(value?.errors ?? []), ...(value?.fieldErrors ?? [])]);
  if (status < 500 && (wrong.length || values.some(value => value?.ok === false)))
    return { accepted: false, message: typeof wrong[0] === "string" ? wrong[0] : String(wrong[0]?.message ?? "") };
  return status === 200 && !reply?.errors?.length && values.length && values.every(value => value?.ok === true) ? { accepted: true, message: "" } : null;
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
  const said = verdict(response, operation);
  if (!said) return;
  const { accepted, message } = said;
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
