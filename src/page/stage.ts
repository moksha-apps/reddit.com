import type { Command, FeedHandle, NetResponse } from "@moksha/page";
import type { Ask, Effect } from "./area.ts";
import { areas } from "./areas/index.ts";
import { Unready } from "./controls.ts";
import { attr, until, wait } from "./dom.ts";
import { account } from "./identity.ts";
import { note } from "./record.ts";
import { Refused } from "./transport.ts";

/** A change that was asked for: this effect on this thing, from the state the reader saw to the one they chose. */
interface Wanted { kind: string; id: string; path: string; from: number; to: number }
/** Its control, found in the one part of the loaded page that is the thing itself. */
interface Prepared extends Wanted { key: string; effect: Effect; node: HTMLElement; target: HTMLElement; feed: FeedHandle }
/** One press that went out, until it is known how it ended. */
interface Attempt extends Press { startedAt: number; prepared: Prepared; said?: Verdict }
interface Verdict { accepted: boolean; message: string }

const RECENT_MAX = 60;
/** How long after a press a request can still be its own, and when what was heard is judged. */
const SEND_MS = 2_000;
const JUDGE_MS = 8_000;
const MARK = "data-mk-control";
let current: Prepared | null = null;
let marks = 0;
/** The presses without an end yet, one for each thing at most. They end on their own, in any order. */
const open = new Set<Attempt>();

function find(kind: string): Effect {
  const effect = areas.map(area => area.effects?.[kind]).find(Boolean);
  if (!effect) throw new Unready("missing");
  return effect;
}

/** Lets go of the prepared control. */
function release() {
  current?.target.removeAttribute(MARK);
  current = null;
}

/** The thing on the loaded page, once it says plainly how it stands. Reddit's code can still be building its buttons. */
async function ready(effect: Effect, { id, path }: Wanted, signal: AbortSignal): Promise<HTMLElement> {
  const node = effect.find(id, path);
  if (!node) throw new Unready("absent");
  if (!await until(() => effect.state(node) !== null, signal, 1500) && !signal.aborted) throw new Unready("unclear");
  return node;
}

/** What Reddit last accepted for each thing, because its pages show the old state for a moment afterwards. */
const recent = new Map<string, { to: number; at: number }>();
const accepted = ({ kind, id }: Wanted) => { const last = recent.get(`${kind} ${id}`); return last && Date.now() - last.at < 30_000 ? last.to : null; };

/** Prepares one control while the applet watches this key. The page holds one at a time. */
export async function prepare(key: string, signal: AbortSignal, feed: FeedHandle) {
  release();
  signal.addEventListener("abort", () => {
    if (!current || current.key === key) release();
    // Nobody waits for this one any more, so it ends without an answer.
    for (const attempt of [...open]) if (attempt.key === key) end(attempt, { phase: "unsure" });
  });
  feed.set({ phase: "preparing" });
  try {
    const ask = JSON.parse(key) as Ask;
    const wanted: Wanted = { kind: ask.kind, id: String(ask.id), path: String(ask.path ?? ""), from: Number(ask.from), to: Number(ask.value) };
    const effect = find(wanted.kind);
    for (let pass = 0; ; pass++) {
      const node = await ready(effect, wanted, signal);
      if (signal.aborted) return;
      const now = effect.state(node);
      if (now === null) throw new Unready("unclear");
      const last = accepted(wanted);
      if (last !== null && last !== now) {
        // The page still shows the state from before the last press, so what it says cannot be used yet.
        if (pass === 4) throw new Unready("slow");
        await wait(1000);
        if (signal.aborted) return;
        continue;
      }
      if (now === wanted.to) return feed.set({ phase: "already" });
      // Somebody changed it elsewhere. The reader sees how it stands now and chooses again.
      if (now !== wanted.from) return feed.set({ phase: "changed", now });
      const target = effect.control(node, now, wanted.to);
      if (!target) throw new Unready("unclear");
      target.setAttribute(MARK, String(++marks));
      current = { ...wanted, key, effect, node, target, feed };
      return feed.set({ phase: "ready" });
    }
  } catch (error) {
    if (signal.aborted) return;
    feed.set({ phase: "failed", reason: error instanceof Unready ? error.reason : error instanceof Refused ? "refused" : "missing", code: error instanceof Refused ? error.status : 0 });
  }
}

/**
 * The one gate in front of every press. The person, the thing, its address, the action, its direction and the state it
 * starts from are all read again from the page in the same step as the press. Anything missing or different, and nothing is pressed.
 */
function allows({ effect, node, target, id, path, from, to }: Prepared, element: Element | null, owner: string): boolean {
  try {
    return element === target && target.isConnected && account(document) === owner && attr(node, "id") === id && effect.find(id, path) === node &&
      effect.state(node) === from && effect.control(node, from, to) === target;
  } catch { return false; }
}

interface Press { owner: string; target: string; submissionId: string; attemptId: string; key: string }

/**
 * Presses the prepared control once. It returns right after the press without waiting for Reddit, so the host has the
 * press as not confirmed and the next one can go out. What Reddit says is heard below, for each press on its own.
 */
export const press: Command<Press> = (_, args) => {
  const prepared = current;
  if (!prepared || prepared.key !== args.key || !prepared.target.isConnected) throw new Error("The control is no longer ready");
  return {
    steps: [{ op: "click" as const, target: { css: `[${MARK}="${prepared.target.getAttribute(MARK)}"]`, pierce: true }, force: true }],
    guard: (element: Element | null) => {
      const twice = [...open].some(attempt => attempt.target === args.target);
      if (twice || current !== prepared || !allows(prepared, element, args.owner)) {
        // Nothing was pressed, and the applet hears so.
        note(args, false);
        prepared.feed.set({ phase: "handed" });
        return false;
      }
      current = null;
      const attempt: Attempt = { ...args, startedAt: Date.now(), prepared };
      open.add(attempt);
      setTimeout(() => judge(attempt), JUDGE_MS);
      return true;
    },
    deadlineMs: 10_000,
  };
};

/** Ends one press. */
function end(attempt: Attempt, said: { phase: "unsure" } | { phase: "answered" } & Verdict) {
  if (!open.delete(attempt)) return;
  attempt.prepared.target.removeAttribute(MARK);
  attempt.prepared.feed.set(said);
}

const parse = (text: string | undefined): any => { try { return JSON.parse(text ?? ""); } catch { return null; } };
const plain = (value: any): value is Record<string, any> => typeof value === "object" && value !== null && !Array.isArray(value);
/** The words of a list of errors, none when there is no such list, or null for any shape that is not known. */
function faults(errors: unknown): string[] | null {
  if (errors == null) return [];
  if (!Array.isArray(errors)) return null;
  const words = errors.map(one => typeof one === "string" ? one : plain(one) && typeof one.message === "string" ? one.message : null);
  return words.includes(null) ? null : words as string[];
}

/** The names under which a reply says what it changed, as an ID or as a part of its own. */
const TARGET = /^(post|thing|target)_?id$/i;
const THING = /^(post|thing|target)$/i;
/** A person or a community. A reply may name one beside the thing it changed. */
const OTHER = /^t[25]_[a-z0-9]+$/;

/**
 * Whether a reply names [id] as what it changed. False when it names nothing, and null when any part of it names
 * something else, or has a place for a name that is empty. [thing] is whether [value] itself stands for what was changed.
 */
function names(value: object, id: string, thing: boolean): boolean | null {
  let found = false;
  for (const [name, one] of Object.entries(value)) {
    const part = THING.test(name);
    if (TARGET.test(name) || thing && /^id$/i.test(name) || part && typeof one === "string") {
      if (one !== id) return null;
      found = true;
    } else if (typeof one === "object" && one !== null) {
      const inner = names(one, id, part);
      if (inner === null || part && !inner) return null;
      found ||= part;
    } else if (part || /^id$/i.test(name) && one !== id && !OTHER.test(String(one))) return null;
    if ((`${name} ${typeof one === "string" ? one : ""}`.match(/\bt[13]_[a-z0-9]+\b/gi) ?? []).some(other => other !== id)) return null;
  }
  return found;
}

/**
 * What a reply says about the press: Reddit took it, or refused it. Null when any part of it says something else, such
 * as another post, another state or an error beside a yes, or when the post or the new state is missing. Reddit may have done it all
 * the same then.
 */
function verdict({ status, body }: NetResponse, { effect, id, from, to }: Prepared): Verdict | null {
  const { reply: name, field, state } = effect.request(to);
  const reply = parse(body);
  if (status !== 200 || !plain(reply) || faults(reply.errors)?.length !== 0 || !plain(reply.data) || Object.keys(reply.data).join() !== name) return null;
  const value = reply.data[name];
  if (!plain(value) || names(value, id, true) !== true) return null;
  const general = faults(value.errors), fields = faults(value.fieldErrors);
  if (!general || !fields) return null;
  const wrong = [...general, ...fields];
  if (value.ok === true) return !wrong.length && value[field] === state ? { accepted: true, message: "" } : null;
  if (value.ok !== false || value[field] != null && value[field] !== effect.request(from).state) return null;
  return { accepted: false, message: wrong[0] ?? "" };
}

/** Whether a request is this very change, may be about the same thing, or is about something else. */
function about(sent: any, { effect, id, to }: Prepared): "same" | "unclear" | "other" {
  if (!plain(sent) || typeof sent.operation !== "string") return "unclear";
  const { operation, target, field, state } = effect.request(to);
  if (sent.operation !== operation) return /vote/i.test(sent.operation) && JSON.stringify(sent).includes(`"${id}"`) ? "unclear" : "other";
  const input = sent.variables?.input;
  if (typeof input?.[target] !== "string") return "unclear";
  return input[target] !== id ? "other" : input[field] === state ? "same" : "unclear";
}

/**
 * Hears the replies to the page's own requests, and gives each to the press it fits: the same operation, the same thing
 * and the same direction, sent right after the press. Nothing in it names the press itself. So with anything else about
 * the same thing before the press is judged, or a request that can't be read or timed, the press stays without an
 * answer. A request that never got a reply can't be seen here.
 */
export function settle(response: NetResponse) {
  if (!open.size || response.method !== "POST") return;
  try {
    const { origin, pathname } = new URL(response.url, location.origin);
    if (origin !== location.origin || !/^\/svc\/shreddit\/graphql\/?$/.test(pathname)) return;
    const sent = parse(response.requestBody);
    const { sentAt } = response;
    for (const attempt of [...open]) {
      const fits = about(sent, attempt.prepared);
      if (fits === "other") continue;
      const own = fits === "same" && !attempt.said && account(document) === attempt.owner &&
        sentAt !== undefined && sentAt >= attempt.startedAt && sentAt <= attempt.startedAt + SEND_MS;
      const said = own ? verdict(response, attempt.prepared) : null;
      if (said) attempt.said = said;
      else end(attempt, { phase: "unsure" });
    }
  } catch {
    // What this reply was about is not known, so it may be about any of them.
    for (const attempt of [...open]) end(attempt, { phase: "unsure" });
  }
}

/** Takes the one reply that was heard, once the replies to other requests of that time had theirs to arrive. */
function judge(attempt: Attempt) {
  if (!open.has(attempt)) return;
  const { said, prepared } = attempt;
  if (!said || account(document) !== attempt.owner) return end(attempt, { phase: "unsure" });
  if (said.accepted) {
    if (recent.size > RECENT_MAX) recent.clear();
    recent.set(`${prepared.kind} ${prepared.id}`, { to: prepared.to, at: Date.now() });
  }
  note(attempt, said.accepted);
  end(attempt, { phase: "answered", ...said });
}
