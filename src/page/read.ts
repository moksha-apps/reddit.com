import type { FeedHandle } from "@moksha/page";
import type { Ask, Read, Result, Row } from "./area.ts";
import { bytes } from "./rich.ts";
import { anonymously, MORE, Refused } from "./transport.ts";
import { publicShell, viewer } from "./identity.ts";
import { isPopular, popular, POPULAR } from "./popular.ts";
import { publicPages } from "./areas/reading.ts";
import { publicSearch } from "./areas/search.ts";
import { areas } from "./areas/index.ts";

const reads = new Map<string, Read>();
/** One publish may hold 200,000 bytes. Rows past this wait for a second ask. */
const PUBLISH_MAX = 190_000;
/** One record may hold 48,000 bytes. */
const ROW_MAX = 47_000;
/** The applet watches 256 rows at a time, and the first says how it went. */
const ROWS_MAX = 250;
const HELD_MAX = 6;
const held = new Map<string, { owner: string; kind: string; rows: Row[] }>();
let count = 0;

const problem = (error: unknown): Result => ({ rows: [], status: navigator.onLine === false ? "offline" : "error", extra: error instanceof Refused ? { code: error.status, wait: error.wait } : { code: 0 } });

/** A row that fits into one record. A body too long for that goes, and the row says so. */
function fitting(row: Row): Row[] {
  if (bytes(row) <= ROW_MAX) return [row];
  const short = { ...row, body: [], cut: true };
  return bytes(short) <= ROW_MAX ? [short] : [];
}

/** What a row says about the reader. A public answer has nobody to say it of. */
const PRIVATE = new Set(["vote", "saved", "followed", "replies", "joined", "favorite", "muted", "level", "banned", "moderator", "blocked", "crosspostable", "suggested"]);
function general(row: Row): Row {
  const kept = Object.fromEntries(Object.entries(row).filter(([name]) => !PRIVATE.has(name))) as Row;
  const poll = row.poll as { options: object[] } | null | undefined;
  return poll ? { ...kept, poll: { ...poll, options: poll.options.map(one => ({ ...one, chosen: false })) } } : kept;
}

/** Publishes the status and then the rows, so the applet knows an empty answer from a missing one. */
function publish(feed: FeedHandle, result: Result, done: boolean, owner: string, kind: string) {
  const { extra } = result;
  const rows = result.rows.flatMap(fitting);
  let next = result.next ?? "";
  let size = bytes(extra ?? {});
  let end = 0;
  while (end < rows.length && end < ROWS_MAX && (size += bytes({ key: String(end), data: rows[end] }) + 1) < PUBLISH_MAX) end++;
  if (end < rows.length && done) {
    const name = `rest:${++count}`;
    held.set(name, { owner, kind, rows: [...rows.slice(end), ...(next ? [{ k: "next", id: "next", at: next }] : [])] });
    while (held.size > HELD_MAX) held.delete(held.keys().next().value!);
    next = name;
  }
  const status = result.status ?? (rows.length ? "ok" : "empty");
  feed.publish([{ key: "head", value: { k: "head", id: "head", status, next, done, ...extra } },
    ...rows.slice(0, end).map((row, index) => ({ key: String(index), value: row }))], { complete: done });
}

/** A missing sign-in marker must not throw and leave the host retrying an unpublished feed. */
export function guest(key: string, signal: AbortSignal, feed: FeedHandle) {
  if (signal.aborted) return;
  const { kind, at } = JSON.parse(key) as Ask;
  if (kind === "popular") {
    const doc = document;
    const confirmed = viewer(doc) === null;
    const current = () => document === doc && isPopular(location) &&
      (viewer(doc) === null || !confirmed && publicShell(doc)) ? "popular" : null;
    if (current() && (at === POPULAR || at?.startsWith("rest:")))
      return run(key, signal, feed, current, () => popular(doc, signal));
    return publish(feed, { rows: [], status: "unavailable" }, true, "", kind);
  }
  // Never send a guest back to the restricted programmatic Popular listing.
  if (at && kind === "posts") {
    let url: URL;
    try { url = new URL(at, location.origin); }
    catch { return publish(feed, { rows: [], status: "error" }, true, "", kind); }
    if (url.origin === location.origin && url.pathname.startsWith("/svc/shreddit/feeds/popular-feed"))
      return publish(feed, { rows: [], status: "unavailable" }, true, "", kind);
  }
  if (kind === "me") return run(key, signal, feed, () => "identity");
  const doc = document;
  const person = viewer(doc);
  const pathname = location.pathname;
  const current = () => document === doc && location.pathname === pathname &&
    (viewer(doc) === null || person === undefined && publicShell(doc)) ? "public" : null;
  if (current()) {
    anonymously(signal);
    if (kind === "search") return run(key, signal, feed, current, (ask, signal) => publicSearch(String(ask.at), signal));
    if (person === null && (at?.startsWith("rest:") || signedOutRead(kind, at))) return run(key, signal, feed, current);
    if (Object.hasOwn(publicPages, kind)) return run(key, signal, feed, current, publicPages[kind]);
  }
  publish(feed, { rows: [], status: "unavailable" }, true, "", kind);
}

/** Limit the signed-out reader to public destinations. Private lists require a verified owner. */
function signedOutRead(kind: string, at = ""): boolean {
  switch (kind) {
    case "person": case "about": case "community": return true;
    case "explore": return /^\/explore\/(?:[a-z0-9_]+\/)*(?:\?|$)/i.test(at);
    case "wiki": return /^\/r\/[a-z0-9_]+\/wiki\//i.test(at);
    case "more": return MORE.test(at);
    case "posts": return /^\/user\/[a-z0-9_-]+\/(?:(?:submitted|comments)\/)?(?:\?|$)/i.test(at);
    default: return false;
  }
}

/** Runs one ask. The applet names it in the feed's key, with a number that makes each ask its own. */
export async function run(key: string, signal: AbortSignal, feed: FeedHandle, current: () => string | null, anonymous?: Read) {
  const owner = current();
  if (!owner || signal.aborted) return;
  const ask = JSON.parse(key) as Ask;
  if (typeof ask.at === "string" && ask.at.startsWith("rest:")) {
    const page = held.get(ask.at);
    if (!page || page.owner !== owner || page.kind !== ask.kind)
      return publish(feed, { rows: [], status: "stale" }, true, owner, ask.kind);
    const { rows } = page;
    const last = rows[rows.length - 1];
    const more = last?.k === "next";
    return publish(feed, { rows: more ? rows.slice(0, -1) : rows, next: more ? String(last!.at) : "" }, true, owner, ask.kind);
  }
  if (!reads.size) for (const area of areas) for (const [name, read] of Object.entries(area.reads ?? {})) {
    if (reads.has(name)) throw new Error(`Two parts read ${name}`);
    reads.set(name, read);
  }
  const read = anonymous ?? reads.get(ask.kind);
  if (!read) throw new Error(`Nothing reads ${ask.kind}`);
  function send(result: Result, done: boolean) {
    if (!signal.aborted && owner && current() === owner) publish(feed, owner === "public" ? { ...result, rows: result.rows.map(general) } : result, done, owner, ask.kind);
  }
  try {
    send(await read(ask, signal, early => send(early, false)), true);
  } catch (error) {
    send(problem(error), true);
  }
}
