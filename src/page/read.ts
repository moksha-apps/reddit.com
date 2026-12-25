import type { FeedHandle } from "@moksha/page";
import type { Ask, Read, Result, Row } from "./area.ts";
import { bytes } from "./rich.ts";
import { Refused } from "./transport.ts";
import { areas } from "./areas/index.ts";

const reads = new Map<string, Read>();
/** One publish may hold 200,000 bytes. Rows past this wait for a second ask. */
const PUBLISH_MAX = 190_000;
/** One record may hold 48,000 bytes. */
const ROW_MAX = 47_000;
/** The applet watches 256 rows at a time, and the first says how it went. */
const ROWS_MAX = 250;
const HELD_MAX = 6;
const held = new Map<string, Row[]>();
let count = 0;

const problem = (error: unknown): Result => ({ rows: [], status: "error", extra: { code: error instanceof Refused ? error.status : 0 } });

/** A row that fits into one record. A body too long for that goes, and the row says so. */
function fitting(row: Row): Row[] {
  if (bytes(row) <= ROW_MAX) return [row];
  const short = { ...row, body: [], cut: true };
  return bytes(short) <= ROW_MAX ? [short] : [];
}

/** Publishes the status and then the rows, so the applet knows an empty answer from a missing one. */
function publish(feed: FeedHandle, result: Result, done: boolean) {
  const { extra } = result;
  const rows = result.rows.flatMap(fitting);
  let next = result.next ?? "";
  let size = bytes(extra ?? {});
  let end = 0;
  while (end < rows.length && end < ROWS_MAX && (size += bytes({ key: String(end), data: rows[end] }) + 1) < PUBLISH_MAX) end++;
  if (end < rows.length && done) {
    const name = `rest:${++count}`;
    held.set(name, [...rows.slice(end), ...(next ? [{ k: "next", id: "next", at: next }] : [])]);
    while (held.size > HELD_MAX) held.delete(held.keys().next().value!);
    next = name;
  }
  const status = result.status ?? (rows.length ? "ok" : "empty");
  feed.publish([{ key: "head", value: { k: "head", id: "head", status, next, done, ...extra } },
    ...rows.slice(0, end).map((row, index) => ({ key: String(index), value: row }))], { complete: done });
}

/** Runs one ask. The applet names it in the feed's key, with a number that makes each ask its own. */
export async function run(key: string, signal: AbortSignal, feed: FeedHandle) {
  const ask = JSON.parse(key) as Ask;
  if (typeof ask.at === "string" && ask.at.startsWith("rest:")) {
    const rows = held.get(ask.at);
    if (!rows) return publish(feed, { rows: [], status: "stale" }, true);
    const last = rows[rows.length - 1];
    const more = last?.k === "next";
    return publish(feed, { rows: more ? rows.slice(0, -1) : rows, next: more ? String(last!.at) : "" }, true);
  }
  if (!reads.size) for (const area of areas) for (const [name, read] of Object.entries(area.reads ?? {})) {
    if (reads.has(name)) throw new Error(`Two parts read ${name}`);
    reads.set(name, read);
  }
  const read = reads.get(ask.kind);
  if (!read) throw new Error(`Nothing reads ${ask.kind}`);
  try {
    publish(feed, await read(ask, signal, early => publish(feed, early, false)), true);
  } catch (error) {
    if (!signal.aborted) publish(feed, problem(error), true);
  }
}
