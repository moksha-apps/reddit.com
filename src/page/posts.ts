import type { Row } from "./area.ts";
import { attr, count, has, link, number, sized, time, words } from "./dom.ts";
import { excerpt, rich } from "./rich.ts";

/** The widest picture a phone needs in a list. The viewer asks for the whole one. */
const WIDE = 1080;

/** How the reader voted. Reddit leaves the attribute out without a vote. Any other word is not known, and an empty one is not either. */
export const POST_VOTES: Record<string, number> = { upvote: 1, downvote: -1 };
const COMMENT_VOTES: Record<string, number> = { "": 0, NONE: 0, UP: 1, DOWN: -1 };
/** The same for a comment, from the row of its buttons. */
export const commentVote = (actions: Element | null): number | null => actions ? COMMENT_VOTES[attr(actions, "vote-state")] ?? null : null;

function films(player: Element): { u: string; w: number; h: number; b: number }[] {
  try {
    const packaged = JSON.parse(attr(player, "packaged-media-json"));
    return packaged.playbackMp4s.permutations.map((one: any) => ({
      u: link(one.source.url), w: one.source.dimensions.width, h: one.source.dimensions.height, b: one.source.bitrateBps ?? 0,
    })).filter((one: any) => one.u).sort((a: any, b: any) => a.h - b.h);
  } catch { return []; }
}

function picture(image: Element | null, whole: Element | null = null) {
  const u = sized(image, WIDE);
  if (!u) return null;
  return { u, s: sized(image, 320), full: link(attr(whole, "src") || attr(whole, "data-lazy-src")) || u, w: number(attr(image, "width")), h: number(attr(image, "height")) };
}

/**
 * The first of these images that has an address to show. One that is empty or not loaded yet must not hide the next.
 * An address can also turn out to give no picture, so the next two go along as `also`.
 */
function usable(images: Iterable<Element>, whole: Element | null = null) {
  let first: ReturnType<typeof picture> = null;
  const also: string[] = [];
  for (const image of images) {
    const found = picture(image, whole);
    if (!found) continue;
    first ??= found;
    for (const one of [found.u, link(attr(image, "src"))]) if (one && one !== first.u && !also.includes(one)) also.push(one);
    if (also.length > 1) break;
  }
  return first && { ...first, ...(also.length ? { also: also.slice(0, 2) } : {}) };
}

/** Width over height, which the website works out for each post before its picture arrives. */
function shape(post: Element): number {
  const box = post.querySelector("shreddit-aspect-ratio, [id$='-aspect-ratio']");
  const style = attr(box, "style");
  const found = /--aspect-ratio:\s*([\d.]+)(?:\s*\/\s*([\d.]+))?/.exec(style) ?? /aspect-ratio:\s*([\d.]+)(?:\s*\/\s*([\d.]+))?/.exec(style);
  return found ? number(found[1]) / (number(found[2]) || 1) : 0;
}

function media(post: Element, type: string): Record<string, unknown> | null {
  const box = attr(post, "slot") === "post-media-container" ? post : post.querySelector('[slot="post-media-container"]');
  const player = post.querySelector("shreddit-player, shreddit-player-2");
  if (player && (type === "video" || type === "gif" || type === "multi_media")) {
    const list = films(player);
    const first = list[list.length - 1];
    let seconds = 0;
    try { seconds = JSON.parse(attr(player, "packaged-media-json")).playbackMp4s.duration ?? 0; } catch { /* It has no length. */ }
    return { t: "video", poster: link(attr(player, "poster")), films: list, src: link(attr(player, "src")), captions: link(attr(player, "caption-url")),
      w: first?.w ?? 0, h: first?.h ?? 0, ratio: shape(post), seconds, silent: type === "gif" || attr(player, "post-type") === "gif" };
  }
  const pages = [...post.querySelectorAll('gallery-carousel li[slot^="page-"], shreddit-gallery-carousel li[slot^="page-"], [slot="post-media-container"] li[slot^="page-"]')];
  if (pages.length) {
    const items = pages.map(page => {
      const all = [...page.querySelectorAll("img")];
      const sets = all.filter(one => attr(one, "srcset") || attr(one, "data-lazy-srcset"));
      const found = usable([...sets, ...all], all.find(one => /^https:\/\/i\.redd\.it\//.test(attr(one, "src") || attr(one, "data-lazy-src"))) ?? null);
      return found && { ...found, text: words(page.querySelector("figcaption")), link: link(attr(page.querySelector('figcaption a[href^="http"], a[href^="http"]:not(:has(img))'), "href")) };
    }).filter(Boolean);
    if (items.length) return { t: "gallery", items };
  }
  if (type === "image" || type === "multi_media" || type === "gif") {
    const found = usable(box ? [...box.querySelectorAll("img#post-image, img.preview-img, img[srcset]"), ...box.querySelectorAll("img")] : [], box?.querySelector('img[src^="https://i.redd.it"]') ?? null);
    return found && { t: "image", items: [found] };
  }
  const embed = post.querySelector("shreddit-embed");
  const thumb = usable([...post.querySelectorAll('[slot="thumbnail"] img'), ...box?.querySelectorAll("img[srcset], img") ?? [], ...post.querySelectorAll("img[data-link-preview-image]")]);
  if (type === "link" || embed) return { t: "link", ...(thumb ? { items: [thumb] } : {}), from: attr(embed, "providername") };
  return null;
}

function poll(post: Element): Record<string, unknown> | null {
  const box = post.querySelector("shreddit-post-poll");
  if (!box) return null;
  const ends = time(attr(box.querySelector("faceplate-timeago"), "ts"));
  const choices = [...box.querySelectorAll('faceplate-radio-input[name="poll"]')].map(one => ({ id: attr(one, "value"), text: words(one), votes: -1, chosen: false }));
  // Results show once the reader has voted or the poll has closed. Every option then has a bar with its number beside it.
  const results = choices.length ? choices : [...box.querySelectorAll("rpl-tooltip")].flatMap(bar => {
    const count = bar.parentElement?.parentElement?.querySelector("faceplate-number");
    const option = bar.parentElement?.parentElement?.parentElement;
    return count && option ? [{ id: "", text: words(option.querySelector("span")), votes: number(attr(count, "number")), chosen: !!option.querySelector('.font-bold, [src*="self-avatar-polls"]') }] : [];
  });
  return { open: ends > 0, options: results, total: number(attr(box.querySelector("faceplate-number"), "number")), ends };
}

/** Only links to the same external article belong together. Keep query parameters that select content. */
export function story(address: string): string {
  let url: URL;
  try { url = new URL(address); } catch { return ""; }
  if (!["https:", "http:"].includes(url.protocol) || url.username || url.password ||
      /(^|\.)(reddit\.com|redd\.it)$/i.test(url.hostname) || url.pathname === "/" && !url.search) return "";
  for (const key of [...url.searchParams.keys()]) {
    if (/^(utm_|fbclid$|gclid$)/i.test(key)) url.searchParams.delete(key);
  }
  if (url.pathname === "/" && !url.search) return "";
  url.hash = "";
  return url.href;
}

/** Whether an element is a whole post: what every post has is there, makes sense, and belongs to this very post. */
export const complete = (node: Element): boolean => node.localName === "shreddit-post" && /^t3_[a-z0-9]+$/.test(attr(node, "id")) &&
  /\/comments\/([a-z0-9]+)(\/|$)/.exec(attr(node, "permalink"))?.[1] === attr(node, "id").slice(3) &&
  !!attr(node, "post-title").trim() && (!!attr(node, "author").trim() || has(node, "is-author-deleted")) && time(attr(node, "created-timestamp")) > 0;

/**
 * Whether a post carries a warning, or null when this element cannot tell. Reddit leaves the attribute out on ordinary posts,
 * so its absence means no only on a whole post.
 */
const warning = (node: Element, name: "nsfw" | "spoiler"): boolean | null => has(node, name) ? true : complete(node) ? false : null;

/**
 * The path of an address on Reddit, or "" for any other. Its other hosts, such as old.reddit.com, show the same posts
 * under the same paths, so one of theirs counts like the website's own.
 */
export function route(address: string): string {
  if (!address) return "";
  try {
    const url = new URL(address, "https://www.reddit.com");
    return /^https?:$/.test(url.protocol) && /^([a-z0-9-]+\.)*reddit\.com$/.test(url.hostname) && !url.port && !url.username ? url.pathname : "";
  } catch { return ""; }
}

/** The post and the comment that an address of Reddit names, each without its kind, or nothing for any other address. */
export function named(address: string): { thread?: string; comment?: string } {
  const [, thread, comment] = /^(?:\/(?:r|u|user)\/[^/]+)?\/comments\/([a-z0-9]+)(?:\/[^/]*\/([a-z0-9]+))?(?=\/|$)/.exec(route(address)) ?? [];
  return { thread, comment };
}
/** Whether an address leads to this very post or comment. A row whose link and ID name different things can't be acted on. */
export const leads = (address: string, id: string): boolean => named(address)[id.startsWith("t1_") ? "comment" : "thread"] === id.slice(3);
/**
 * The path of the comment [id] in the thread [post], or null when nothing says it. Its own link has to name both. Only
 * a comment without any link gets one made from the IDs.
 */
export function place(address: string, post: string, id: string): string | null {
  if (!address) return post ? `/comments/${post.slice(3)}/comment/${id.slice(3)}/` : null;
  return leads(address, id) && (!post || leads(address, post)) ? route(address) : null;
}
/** What an address leads to: a thread or a comment of Reddit whatever its host and title, and otherwise the address itself. */
const target = (address: string) => { const { thread, comment } = named(address); return thread ? `${thread}/${comment ?? ""}` : link(address); };
/**
 * What stands for a post or comment whose links do not all name it. Nothing can be done with it here but open the one
 * place its links lead to. When they lead to [several], none of them is chosen.
 */
export function stray(what: "post" | "comment", id: string, addresses: string[], parent = "", depth = 0): Row {
  const several = new Set(addresses.map(target)).size > 1;
  return { k: "stray", id: `stray:${id}`, what, path: several ? "" : link(addresses[0]), several, parent, depth };
}

/** Rows once each, in their order. A row whose links name it takes the place of one with the same ID whose links do not. */
export function once(rows: Row[]): Row[] {
  const found = new Map<string, Row>();
  for (const row of rows) {
    const same = found.get(row.id);
    if (!same) found.set(row.id, row);
    // Two unclear copies that lead to different places say no more than one with several links.
    else if (row.k === "stray" && target(String(row.path)) !== target(String(same.path))) found.set(row.id, { ...same, path: "", several: true });
  }
  return [...found.values()].filter(row => row.k !== "stray" || !found.has(row.id.slice(6)));
}

/** The phone layout can place this outside the post. A menu on a nested crosspost never belongs to its parent. */
export function postActions(node: Element): HTMLElement | null {
  const id = attr(node, "id");
  if (!/^t3_[a-z0-9]+$/.test(id)) return null;
  const matches = node.ownerDocument?.querySelectorAll<HTMLElement>('shreddit-post-overflow-menu[post-id="' + id + '"]');
  return matchingMenu(node, matches?.length === 1 ? matches[0] : null);
}

function matchingMenu(node: Element, menu: HTMLElement | null | undefined): HTMLElement | null {
  if (!menu || menu.closest("shreddit-ad-post")) return null;
  const parent = menu.closest("shreddit-post");
  if (parent && parent !== node) return null;
  return menu.hasAttribute("permalink") && route(attr(menu, "permalink")) !== route(attr(node, "permalink")) ? null : menu;
}

/** A post from its `shreddit-post` element. A whole one also has its body, which a list leaves out. */
export function post(node: Element, whole = false, lookup: typeof postActions | null = postActions): Row | null {
  const id = attr(node, "id");
  const permalink = attr(node, "permalink");
  if (!/^t3_[a-z0-9]+$/.test(id) || permalink && !leads(permalink, id)) return null;
  const type = attr(node, "post-type");
  const crossed = type === "crosspost";
  // What a crosspost shows belongs to the first post, whose own warnings decide whether it is covered.
  const text = [...node.querySelectorAll('[slot="text-body"]')].find(one => !crossed || one.closest("shreddit-post") === node && !one.closest('[slot="post-media-container"]')) ?? null;
  const content = text?.querySelector('[id$="-post-rtjson-content"], .md') ?? text;
  const flair = node.querySelector("shreddit-post-flair");
  const menu = lookup?.(node);
  const body = whole ? rich(content) : null;
  return {
    k: "post", id, type,
    story: type === "link" ? story(link(attr(node, "content-href"))) : "",
    affiliate: has(node, "is-brand-affiliate") || !!node.querySelector('[slot="brand-affiliate"], [data-testid="brand-affiliate"]'),
    promoted: has(node, "promoted") || has(node, "is-promoted"),
    title: attr(node, "post-title"), path: route(permalink) || `/comments/${id.slice(3)}/`, url: link(attr(node, "content-href")),
    author: attr(node, "author"), authorId: attr(node, "author-id"), gone: has(node, "is-author-deleted"),
    sub: attr(node, "subreddit-name"), subName: attr(node, "subreddit-prefixed-name").replace(/^u_/, "u/"), subId: attr(node, "subreddit-id"),
    icon: link(attr(node.querySelector('[data-testid="subreddit-name"] img, [slot="credit-bar"] img'), "src")) || link(attr(node, "icon").replace(/^.*\/avatars\/defaults\/.*$/, "")),
    score: number(attr(node, "score")), hidden: !node.hasAttribute("score"), comments: count(attr(node, "comment-count")), awards: number(attr(node, "award-count")),
    ratio: number(attr(node, "upvote-ratio")), at: time(attr(node, "created-timestamp")), domain: attr(node, "domain"),
    flair: words(flair?.querySelector('[aria-label^="Flair"]') ?? flair), language: attr(node, "post-language"),
    nsfw: warning(node, "nsfw"), spoiler: warning(node, "spoiler"), locked: has(node, "locked"), pinned: has(node, "stickied") || has(node, "pinned"),
    archived: !!node.querySelector('[slot="post-archived-banner"]'), removed: words(node.querySelector('[slot="post-removed-banner"]')),
    vote: node.hasAttribute("vote-type") ? POST_VOTES[attr(node, "vote-type")] ?? null : 0, saved: has(menu, "is-post-saved"), followed: has(menu, "is-post-followed"), replies: has(menu, "is-receiving-post-replies"),
    suggested: has(menu, "is-recommended-post") ? attr(menu, "recommendation-source") : "",
    joined: has(node, "is-subscribed"), crosspostable: has(node, "is-crosspostable"),
    text: whole ? "" : excerpt(content), ...(body ? { body: body.body, cut: body.cut } : {}),
    media: crossed ? null : media(node, type), poll: crossed ? null : poll(node),
    cross: crossed ? cross(node) : null,
  };
}

/**
 * The first post inside the crosspost [outer]. It counts only when the box holds one post whose own ID and link name
 * the same thing, and everything about it is read from inside that post. Otherwise nothing is said about it, so the
 * applet covers it and leads to the crosspost on Reddit.
 */
function cross(outer: Element): Record<string, unknown> {
  const inside = [...outer.querySelectorAll('[slot="post-media-container"] shreddit-post')];
  const node = inside.length === 1 ? inside[0]! : null;
  const id = attr(node, "id");
  const address = link(attr(node, "permalink"));
  const path = address ? new URL(address).pathname : "";
  const place = /^\/(r|user)\/([^/]+)\/comments\/([a-z0-9]+)\//.exec(path);
  if (!node || !place || id !== `t3_${place[3]}`)
    return { id: "", path: attr(outer, "permalink"), sub: "", title: "", media: null, text: "", nsfw: null, spoiler: null };
  return {
    id, path, sub: `${place[1] === "r" ? "r" : "u"}/${place[2]}`, title: attr(node, "post-title"), media: media(node, attr(node, "post-type")),
    text: excerpt(node.querySelector(`[id="${id}-post-rtjson-content"]`), 200), nsfw: warning(node, "nsfw"), spoiler: warning(node, "spoiler"),
  };
}

/** Every post of a page in its order, once each. Advertising is left out. */
export function posts(root: Document): Row[] {
  // Only this synchronous read shares a menu index. Every live action checks the current document again.
  const menus = new Map<string, HTMLElement | null>();
  for (const menu of root.querySelectorAll<HTMLElement>("shreddit-post-overflow-menu[post-id]")) {
    const id = attr(menu, "post-id");
    menus.set(id, menus.has(id) ? null : menu);
  }
  const lookup = (node: Element) => matchingMenu(node, menus.get(attr(node, "id")));
  const rows: Row[] = [];
  for (const node of root.querySelectorAll("shreddit-post, shreddit-profile-comment")) {
    // A crosspost holds the first post inside itself.
    if (node.parentElement?.closest("shreddit-post, shreddit-ad-post")) continue;
    const whole = node.localName === "shreddit-post";
    const id = attr(node, whole ? "id" : "comment-id");
    if (!(whole ? /^t3_[a-z0-9]+$/ : /^t1_[a-z0-9]+$/).test(id)) continue;
    // One malformed item must not turn every post and comment in Saved into a connection failure.
    let row: Row | null = null;
    try { row = whole ? post(node, false, lookup) : profileComment(node); } catch { /* Keep only its own verified link. */ }
    rows.push(row ?? stray(whole ? "post" : "comment", id, [attr(node, whole ? "permalink" : "href")]));
  }
  return once(rows);
}

/** A comment as a profile lists it, with the thread it belongs to. */
function profileComment(node: Element): Row | null {
  const id = attr(node, "comment-id");
  if (!/^t1_[a-z0-9]+$/.test(id)) return null;
  const actions = node.querySelector("shreddit-comment-action-row");
  const title = node.querySelector("h2 a");
  const sub = [...node.querySelectorAll('[data-testid="location-anchor"]')].find(link => words(link)) ?? null;
  const post = attr(node.querySelector("shreddit-overflow-menu"), "post-id");
  const path = place(attr(node, "href"), post, id);
  if (!path) return null;
  return {
    k: "said", id, path, title: words(title), post,
    sub: words(sub) || (path.startsWith("/user/") ? `u/${path.split("/")[2]}` : ""), icon: link(attr(node.querySelector('[data-testid="location-anchor"] img'), "src")),
    author: words(node.querySelector('[id^="poster-info-"] a')), at: time(attr(node.querySelector("faceplate-timeago"), "ts")),
    score: number(attr(actions, "score")), vote: commentVote(actions), text: excerpt(node.querySelector('[id$="-post-rtjson-content"]'), 900),
  };
}

/** What asks for the page after this one. */
export function following(root: ParentNode, marks = 'faceplate-partial[src*="after="], faceplate-partial[src*="cursor="]'): string {
  const all = [...root.querySelectorAll(marks)].filter(node => !node.closest("shreddit-post"));
  return attr(all[all.length - 1], "src");
}

/** What a row says about the reader. A public answer has nobody to say it of. */
const PRIVATE = new Set(["vote", "saved", "followed", "replies", "joined", "favorite", "muted", "level", "banned", "moderator", "blocked", "crosspostable", "suggested"]);
export function general(row: Row): Row {
  const kept = Object.fromEntries(Object.entries(row).filter(([name]) => !PRIVATE.has(name))) as Row;
  const poll = row.poll as { options: object[] } | null | undefined;
  return poll ? { ...kept, poll: { ...poll, options: poll.options.map(one => ({ ...one, chosen: false })) } } : kept;
}
