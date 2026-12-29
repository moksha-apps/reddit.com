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
interface Attempt { target: string; submissionId: string; attemptId: string; startedAt: number; prepared: Prepared }

const RECENT_MAX = 60;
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
      return true;
    },
    until: () => settled(args.submissionId),
    deadlineMs: 14_000,
  };
};

const parse = (text: string | undefined): any => { try { return JSON.parse(text ?? ""); } catch { return null; } };

/**
 * What a reply says about the press: Reddit took it, or refused it by saying so. Null when it says neither, as an
 * empty reply or a failure of its servers does. Reddit may have done it all the same then.
 */
function verdict({ status, body }: NetResponse): { accepted: boolean; message: string } | null {
  const reply = parse(body);
  const values = Object.values<any>(reply?.data ?? {});
  const wrong = values.flatMap(value => [...(value?.errors ?? []), ...(value?.fieldErrors ?? [])]);
  if (status < 500 && (wrong.length || values.some(value => value?.ok === false)))
    return { accepted: false, message: typeof wrong[0] === "string" ? wrong[0] : String(wrong[0]?.message ?? "") };
  return status === 200 && !reply?.errors?.length && values.length && values.every(value => value?.ok === true) ? { accepted: true, message: "" } : null;
}

/**
 * Reads Reddit's reply to the press. It counts only when its request left after the press and carries the same
 * operation, the same thing and the same direction, each in its own field. Otherwise the press stays without an answer.
 */
export function settle(response: NetResponse) {
  const attempt = active;
  if (!attempt || response.method !== "POST" || response.sentAt === undefined || response.sentAt < attempt.startedAt) return;
  const { origin, pathname } = new URL(response.url, location.origin);
  if (origin !== location.origin || !/^\/svc\/shreddit\/graphql\/?$/.test(pathname)) return;
  const { prepared } = attempt;
  const sent = parse(response.requestBody);
  const { operation, input } = prepared.effect.request(prepared.id, prepared.to);
  if (sent?.operation !== operation || !Object.entries(input).every(([name, value]) => sent.variables?.input?.[name] === value)) return;
  const said = verdict(response);
  if (!said) return;
  active = null;
  if (said.accepted) {
    if (recent.size > RECENT_MAX) recent.clear();
    recent.set(`${prepared.kind} ${prepared.id}`, { to: prepared.to, at: Date.now() });
  }
  note(attempt, said.accepted);
  prepared.feed.set({ phase: "answered", ...said });
}
