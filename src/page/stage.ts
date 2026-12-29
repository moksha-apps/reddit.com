import type { Command, FeedHandle, NetResponse } from "@moksha/page";
import type { Ask, Effect } from "./area.ts";
import { areas } from "./areas/index.ts";
import { clear, Unready } from "./controls.ts";
import { attr, wait } from "./dom.ts";
import { account } from "./identity.ts";
import { note, settled } from "./record.ts";
import { Refused } from "./transport.ts";

/** A change that was asked for: this effect on this thing, from the state the reader saw to the one they chose. */
interface Wanted { kind: string; id: string; from: number; to: number }
/** Its control, found in the part of the page that carries the thing's own ID. */
interface Prepared extends Wanted { key: string; effect: Effect; node: HTMLElement; target: HTMLElement; feed: FeedHandle }
interface Attempt { target: string; submissionId: string; attemptId: string; startedAt: number; prepared: Prepared; said?: { accepted: boolean; message: string } }

const RECENT_MAX = 60;
/** How long after a press a request can still be its own, when what was heard is judged, and when the host stops waiting for that. */
const SEND_MS = 2_000;
const JUDGE_MS = 8_000;
const DEADLINE_MS = 10_000;
const MARK = "data-mk-control";
let current: Prepared | null = null;
let active: Attempt | null = null;

function find(kind: string): Effect {
  const effect = areas.map(area => area.effects?.[kind]).find(Boolean);
  if (!effect) throw new Unready("missing");
  return effect;
}

/** Lets go of the prepared control and takes its part off the page. */
function release() {
  current?.target.removeAttribute(MARK);
  current = null;
  clear();
}

/** What Reddit last accepted for each thing, because its pages show the old state for a moment afterwards. */
const recent = new Map<string, { to: number; at: number }>();
const accepted = ({ kind, id }: Wanted) => { const last = recent.get(`${kind} ${id}`); return last && Date.now() - last.at < 30_000 ? last.to : null; };

/** Prepares one control while the applet watches this key. The page holds one at a time. */
export async function prepare(key: string, signal: AbortSignal, feed: FeedHandle) {
  release();
  signal.addEventListener("abort", () => { if (!current || current.key === key) release(); });
  feed.set({ phase: "preparing" });
  try {
    const ask = JSON.parse(key) as Ask;
    const wanted: Wanted = { kind: ask.kind, id: String(ask.id), from: Number(ask.from), to: Number(ask.value) };
    const effect = find(wanted.kind);
    for (let pass = 0; ; pass++) {
      const node = await effect.bring(wanted.id, signal);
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
      target.setAttribute(MARK, "press");
      current = { ...wanted, key, effect, node, target, feed };
      return feed.set({ phase: "ready" });
    }
  } catch (error) {
    if (signal.aborted) return;
    clear();
    feed.set({ phase: "failed", reason: error instanceof Unready ? error.reason : error instanceof Refused ? "refused" : "missing", code: error instanceof Refused ? error.status : 0 });
  }
}

/**
 * The one gate in front of every press. The person, the thing, the action, its direction and the state it starts from
 * are all read again from the page in the same step as the press. Anything missing or different, and nothing is pressed.
 */
function allows({ effect, node, target, id, from, to }: Prepared, element: Element | null, owner: string): boolean {
  try {
    return element === target && target.isConnected && account(document) === owner && attr(node, "id") === id &&
      effect.state(node) === from && effect.control(node, from, to) === target;
  } catch { return false; }
}

interface Press { owner: string; target: string; submissionId: string; attemptId: string; key: string }

/** Presses the prepared control once. The attempt is noted right before the press and at no other time. */
export const press: Command<Press> = (_, args) => {
  const prepared = current;
  if (!prepared || prepared.key !== args.key || !prepared.target.isConnected) throw new Error("The control is no longer ready");
  return {
    steps: [{ op: "click" as const, target: { css: `[${MARK}="press"]`, pierce: true }, force: true }],
    guard: (element: Element | null) => {
      if (current !== prepared || !allows(prepared, element, args.owner)) {
        // Nothing was pressed, and the applet hears so.
        note(args, false);
        prepared.feed.set({ phase: "handed" });
        return false;
      }
      active = { target: args.target, submissionId: args.submissionId, attemptId: args.attemptId, startedAt: Date.now(), prepared };
      const attempt = active;
      setTimeout(() => judge(attempt), JUDGE_MS);
      return true;
    },
    until: () => settled(args.submissionId),
    deadlineMs: DEADLINE_MS,
  };
};

const parse = (text: string | undefined): any => { try { return JSON.parse(text ?? ""); } catch { return null; } };

/** Whether every field in [wanted] is in [value] just so. */
const says = (value: any, wanted: Record<string, string>) => Object.entries(wanted).every(([name, one]) => value?.[name] === one);

/**
 * What a reply says about the press: Reddit took it, or refused it by saying so. Null when it says neither, says it of
 * another field or names another state, as an empty reply or a failure of its servers does. Reddit may have done it
 * all the same then.
 */
function verdict({ status, body }: NetResponse, field: string, state: Record<string, string>): { accepted: boolean; message: string } | null {
  const reply = parse(body);
  const value = reply?.data?.[field];
  if (!value || Object.keys(reply.data).length !== 1) return null;
  const wrong = [...(value.errors ?? []), ...(value.fieldErrors ?? [])];
  if (status < 500 && value.ok === false) return { accepted: false, message: typeof wrong[0] === "string" ? wrong[0] : String(wrong[0]?.message ?? "") };
  return status === 200 && !reply.errors?.length && !wrong.length && value.ok === true && says(value, state) ? { accepted: true, message: "" } : null;
}

/**
 * Hears the replies that fit the press: the request left right after it and carries the same operation, the same thing
 * and the same direction, each in its own field. Nothing in it names the press itself, so a reply can never be proven to
 * be its own. With a second such request, one whose time or words are not known, or a reply that says neither yes nor no, the press
 * stays without an answer. A request that never got a reply can't be seen here.
 */
export function settle(response: NetResponse) {
  const attempt = active;
  if (!attempt || response.method !== "POST") return;
  const { sentAt } = response;
  if (sentAt !== undefined && (sentAt < attempt.startedAt || sentAt > attempt.startedAt + SEND_MS)) return;
  const { origin, pathname } = new URL(response.url, location.origin);
  if (origin !== location.origin || !/^\/svc\/shreddit\/graphql\/?$/.test(pathname)) return;
  const { prepared } = attempt;
  const sent = parse(response.requestBody);
  const { operation, input, reply, state } = prepared.effect.request(prepared.id, prepared.to);
  // What a request asked for that can't be read may be the same thing too.
  if (sent === null) { active = null; return; }
  if (sent.operation !== operation || !says(sent.variables?.input, input)) return;
  const said = verdict(response, reply, state);
  if (!said || attempt.said || sentAt === undefined) active = null;
  else attempt.said = said;
}

/** Takes the one reply that was heard, once the replies to other requests of that time had theirs to arrive. */
function judge(attempt: Attempt) {
  if (active !== attempt) return;
  active = null;
  const { said, prepared } = attempt;
  if (!said) return;
  if (said.accepted) {
    if (recent.size > RECENT_MAX) recent.clear();
    recent.set(`${prepared.kind} ${prepared.id}`, { to: prepared.to, at: Date.now() });
  }
  note(attempt, said.accepted);
  prepared.feed.set({ phase: "answered", ...said });
}
