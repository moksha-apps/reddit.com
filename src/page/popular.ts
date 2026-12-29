import type { Result, Row } from "./area.ts";
import { attr, words } from "./dom.ts";
import { viewer, publicShell } from "./identity.ts";
import { leads, route, post, stray } from "./posts.ts";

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
    if (!/^t3_[a-z0-9]+$/.test(id) || seen.has(id)) continue;
    const permalink = attr(node, "permalink");
    if (!permalink) continue;
    // The card, its link and its title must all be the same post. Otherwise only the link can be opened.
    const titles = [...node.querySelectorAll('a[slot="title"], [slot="title"] a, a[slot="full-post-link"]')].map(one => attr(one, "href"));
    const astray = [permalink, ...titles].find(one => one && !leads(one, id));
    if (astray !== undefined) {
      seen.add(id);
      rows.push(stray("post", id, astray));
      if (rows.length === 40) break;
      continue;
    }
    const path = route(permalink);
    const match = /^\/r\/([a-z0-9_]+)\/comments\//i.exec(path);
    if (!match) continue;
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

// Only return a category. Never copy arbitrary page or post text into a notice.
export function popularNotice(doc: Document): string | undefined {
  const prompts = doc.querySelectorAll?.<HTMLElement>(
    'h1, main h2, [role="dialog"], [role="alert"], shreddit-forbidden, xpromo-app-selector',
  );
  for (const node of prompts ?? []) {
    if (node.closest('shreddit-post, shreddit-comment, aside, nav, template, [hidden], [aria-hidden="true"], .hidden') ||
        !node.checkVisibility?.({ checkOpacity: true, checkVisibilityCSS: true })) continue;
    const text = node.innerText?.slice(0, 400).trim().replace(/\s+/g, " ");
    if (!text) continue;
    if (/^join (?:your favorite |more )?communities (?:on|in|with) the reddit app\b/i.test(text)) return "app";
    if (/^(?:log in|sign in) to (?:continue|view (?:this page|this content))\b/i.test(text)) return "login";
    if (/^(?:you['’]ve been blocked by network security|access denied|request blocked)\b/i.test(text)) return "restricted";
  }
  return undefined;
}

// A batch can arrive just after a read. Give its titles a frame to settle,
// and retain a slower retry for redirects or a page that changes silently.
function nextBatch(doc: Document, signal: AbortSignal, remaining: number) {
  return new Promise<void>(resolve => {
    const observer = typeof MutationObserver === "undefined" ? null : new MutationObserver(changed);
    const timer = setTimeout(finish, Math.min(remaining, 150));
    let settle: ReturnType<typeof setTimeout> | undefined;
    function changed() {
      observer?.disconnect();
      settle ??= setTimeout(finish, 24);
    }
    function finish() {
      clearTimeout(timer);
      clearTimeout(settle);
      observer?.disconnect();
      doc.removeEventListener?.("readystatechange", finish);
      signal.removeEventListener("abort", finish);
      resolve();
    }
    signal.addEventListener("abort", finish, { once: true });
    doc.addEventListener?.("readystatechange", finish, { once: true });
    observer?.observe(doc, { childList: true, subtree: true, attributeFilter: [
      "post-title", "permalink", "id", "hidden", "aria-hidden", "user-logged-in",
      "logged-in-user-id", "logged-in-username",
    ] });
  });
}

/** Popular loads after the shell. Wait for real cards without opening a partial or following a cursor. */
export async function popular(doc: Document, signal: AbortSignal): Promise<Result> {
  const end = Date.now() + 6_500;
  let unclear: Row[] = [];
  while (!signal.aborted && document === doc && isPopular(location) && Date.now() < end) {
    if (viewer(doc) !== null && !publicShell(doc)) break;
    if (doc.readyState !== "loading") {
      const rows = popularRows(doc);
      if (rows.some(row => row.k !== "stray")) return { rows };
      unclear = rows;
      const notice = popularNotice(doc);
      if (notice) return { rows: [], status: "unavailable", extra: { notice } };
    }
    await nextBatch(doc, signal, end - Date.now());
  }
  if (unclear.length && !signal.aborted && document === doc && isPopular(location) && (viewer(doc) === null || publicShell(doc))) return { rows: unclear };
  return { rows: [], status: "unavailable" };
}
