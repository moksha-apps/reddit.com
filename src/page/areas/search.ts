import type { Area, Result, Row } from "../area.ts";
import { attr, count, has, link, number, sized, time, words } from "../dom.ts";
import { excerpt } from "../rich.ts";
import { html, publicHtml } from "../transport.ts";
import { following, leads, named, place, route, stray } from "../posts.ts";

const numbers = (root: Element | null) => [...root?.querySelectorAll("faceplate-number") ?? []].map(node => number(attr(node, "number")));
const path = (node: Element | null | undefined) => route(attr(node, "href"));
/** The words of an address are enough: the community is its second part. */
const area = (address: string) => /^\/(r|user)\/([^/]+)/.exec(address);

/** The row's own links to a thread, as they are. What somebody wrote may link to any other thread. */
const ways = (node: Element, body = '[id*="rtjson"], .md') =>
  [...node.querySelectorAll('a[href*="/comments/"]')].filter(one => !one.closest(body));
const href = (node: Element | null | undefined) => attr(node, "href");

function found(node: Element): Row | null {
  const kind = attr(node, "data-testid") || attr(node, "data-id");
  if (kind === "search-community") {
    const button = node.querySelector("shreddit-join-button");
    const [visitors = 0, posts = 0] = numbers(node);
    return { k: "community", id: attr(button, "subreddit-id") || words(node.querySelector('[data-testid="search-community-title"]')), name: attr(button, "name") || path(node.querySelector("a")).split("/")[2] || "",
      icon: link(attr(node.querySelector("img"), "src")), text: words(node.querySelector('[data-testid="search-subreddit-desc-text"]')), weekly: visitors, active: posts, joined: has(button, "subscribed") || null };
  }
  if (kind === "search-author") {
    const name = path(node.querySelector("a")).split("/")[2] ?? "";
    return name ? { k: "person", id: `u/${name}`, name, icon: link(attr(node.querySelector("img"), "src")), karma: numbers(node)[0] ?? 0 } : null;
  }
  if (kind === "search-sdui-comment-unit") {
    const text = node.querySelector('[id^="search-comment-t1_"]');
    const id = /t1_[a-z0-9]+/.exec(text?.id ?? "")?.[0];
    if (!id) return null;
    const links = ways(node, '[id^="search-comment-t1_"]').map(href);
    const thread = links[0] ?? "";
    const post = `t3_${named(thread).thread ?? ""}`;
    // A row whose own links lead to two threads, or to another comment, does not say which one it is.
    const astray = links.find(one => !leads(one, post) || named(one).comment && !leads(one, id));
    if (astray !== undefined) return stray("comment", id, astray);
    // A link to the thread alone is no proof of which comment this is, so its address is never made up here.
    const direct = links.find(one => named(one).comment);
    const own = direct ? place(direct, post, id) : null;
    if (!own) return stray("comment", id, thread);
    const [score = 0] = numbers(node.querySelector('[data-testid="search-comment-content"]')?.nextElementSibling ?? null).concat(numbers(node.querySelector('[data-testid="search-comment-content"]')));
    return { k: "said", id, path: own, title: words(node.querySelector("h2")), post, sub: area(route(thread))?.slice(1).join("/").replace("user/", "u/") ?? "",
      icon: link(attr(node.querySelector("img"), "src")), author: words(node.querySelector('[data-testid="search-comment-content"] a')), at: time(attr(node.querySelector('[data-testid="search-comment-content"] faceplate-timeago'), "ts")),
      score, vote: null, text: excerpt(text, 500) };
  }
  if (kind === "search-media-post-unit" || kind === "search-sdui-post") {
    const title = node.querySelector('a[data-testid="post-title"], a[data-testid="post-title-text"]') ?? ways(node).find(one => words(one)) ?? ways(node)[0];
    const address = path(title);
    const id = attr(node, "data-thingid") || `t3_${named(address).thread ?? ""}`;
    if (!/^t3_[a-z0-9]+$/.test(id)) return null;
    // What the title shows, where it leads and what the row is must all be the same post.
    const astray = [title, ...ways(node)].find(one => !leads(href(one), id));
    if (astray !== undefined || !title) return stray("post", id, href(astray));
    const from = area(address);
    const media = node.querySelector('[data-testid="search_post_thumbnail"] img, img[data-post-media-primary]');
    const [votes, said] = node.querySelectorAll('[data-testid="search-counter-row"] faceplate-number');
    return { k: "found", id, path: address, title: attr(title, "aria-label") || words(title ?? null), sub: from?.[2] ?? "", subName: from ? `${from[1] === "r" ? "r" : "u"}/${from[2]}` : "",
      icon: link(attr([...node.querySelectorAll("img")].find(one => one !== media && /community|styles|thumbs|avatar/i.test(attr(one, "src"))), "src")),
      at: time(attr(node.querySelector("faceplate-timeago"), "ts")), score: number(attr(votes, "number")), comments: count(attr(said, "number")), image: sized(media, 640), w: number(attr(media, "width")), h: number(attr(media, "height")),
      // An icon proves a warning. Its absence proves nothing here, so the applet asks for the post itself.
      nsfw: node.querySelector('[icon-name*="nsfw"], .nsfw') ? true : null, spoiler: node.querySelector('[icon-name*="spoiler"]') ? true : null };
  }
  return null;
}

function results(root: Document): Result {
  const rows: Row[] = [];
  const seen = new Set<string>();
  for (const node of root.querySelectorAll('[data-testid="search-sdui-post"], [data-testid="search-community"], [data-testid="search-author"], [data-testid="search-sdui-comment-unit"], [data-id="search-media-post-unit"]')) {
    const row = found(node);
    if (row && !seen.has(row.id)) { seen.add(row.id); rows.push(row); }
  }
  return { rows, next: following(root) };
}

export const search: Area = {
  reads: { search: async ({ at }, signal) => results(await html(String(at), signal)) },
};

export async function publicSearch(at: string, signal: AbortSignal): Promise<Result> {
  if (!/^\/svc\/shreddit\/(?:r\/[a-z0-9_]+\/)?search\/\?/i.test(at)) return { rows: [], status: "unavailable" };
  return results(await publicHtml(at, signal));
}
