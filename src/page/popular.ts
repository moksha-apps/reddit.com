import type { Result, Row } from "./area.ts";
import { attr, wait, words } from "./dom.ts";
import { viewer, publicShell } from "./identity.ts";
import { post } from "./posts.ts";

export const POPULAR = "/r/popular/";

export function isPopular(url: Location): boolean {
  return url.origin === "https://www.reddit.com" && (url.pathname === POPULAR || url.pathname === "/r/popular") && !url.search;
}

/** A guest may see only the cards that Reddit mounted in the main Popular feed. */
export function popularRows(doc: Document): Row[] {
  const guest = viewer(doc) === null;
  if (!guest && !publicShell(doc)) return [];
  const root = doc.querySelector("main, [role=main]") ?? doc.querySelector("shreddit-app");
  if (!root) return [];
  const seen = new Set<string>();
  const rows: Row[] = [];
  for (const node of root.querySelectorAll("shreddit-post")) {
    if (node.closest('aside, nav, template, [hidden], [aria-hidden="true"], .hidden, shreddit-ad-post') ||
        node.parentElement?.closest("shreddit-post")) continue;
    // Some guest shells have no login button yet. Require an explicit guest marker on each card then.
    const state = node.getAttribute("user-logged-in");
    if (state != null ? state !== "false" : !guest) continue;
    const id = attr(node, "id");
    const path = attr(node, "permalink").replace(/^https:\/\/www\.reddit\.com\//, "/");
    const match = /^\/r\/([a-z0-9_]+)\/comments\/([a-z0-9]+)(?:\/|$)/i.exec(path);
    if (!match || id !== "t3_" + match[2] || seen.has(id)) continue;
    const title = attr(node, "post-title").trim() || words(node.querySelector('[slot="title"], h2'));
    if (!title) continue;
    const row = post(node);
    if (!row) continue;
    seen.add(id);
    rows.push({ ...row, path, title, sub: row.sub || match[1], vote: 0, joined: false,
      saved: false, followed: false, replies: false, suggested: "" });
    if (rows.length === 40) break;
  }
  return rows;
}

/** Popular loads after the shell. Wait for real cards without opening a partial or following a cursor. */
export async function popular(doc: Document, signal: AbortSignal): Promise<Result> {
  const end = Date.now() + 6_500;
  while (!signal.aborted && document === doc && isPopular(location) && Date.now() < end) {
    if (viewer(doc) !== null && !publicShell(doc)) break;
    if (doc.readyState !== "loading") {
      const rows = popularRows(doc);
      if (rows.length) return { rows };
    }
    await wait(150);
  }
  return { rows: [], status: "unavailable" };
}
