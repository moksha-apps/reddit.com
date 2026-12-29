import type { Area, Effect, Read, Result, Row } from "../area.ts";
import { attr, has, link, number, pause, time, unwrap, words } from "../dom.ts";
import { viewer } from "../identity.ts";
import { commentVote, following, leads, place, post, posts, POST_VOTES, stray } from "../posts.ts";
import { rich } from "../rich.ts";
import { html, MORE, publicHtml } from "../transport.ts";

/** Some communities show a question or a notice where their posts would be. */
export function gate(root: Document): string {
  const box = root.querySelector('community-status-page, xpromo-nsfw-blocking-container, [id*="nsfw-blocking"], shreddit-forbidden, [data-testid*="private-community"]');
  if (box) return words(box).slice(0, 400) || "closed";
  return "";
}

/** A comment of the thread [post], as far as its ID, its link and its thread say the same. */
function comment(node: Element, post: string): Row | null {
  const id = attr(node, "thingid");
  if (!/^t1_[a-z0-9]+$/.test(id)) return null;
  // The children are inside this element too, so only its own parts are read.
  const own = <T extends Element>(selector: string) => [...node.querySelectorAll<T>(selector)].find(found => found.closest("shreddit-comment") === node) ?? null;
  const actions = node.querySelector(`shreddit-comment-action-row[comment-id="${id}"]`);
  const badges = own("shreddit-comment-badges");
  const text = node.querySelector(`[id="${id}-post-rtjson-content"]`) ?? node.querySelector(`[id="${id}-comment-rtjson-content"]`);
  const { body, cut } = rich(text);
  const known = attr(badges, "distinguished-as");
  const menu = own("shreddit-overflow-menu");
  const depth = number(attr(node, "depth"));
  const thread = attr(node, "postid") || post;
  const path = !post || thread === post ? place(attr(node, "permalink"), thread, id) : null;
  if (!path) return stray("comment", id, [attr(node, "permalink")], attr(node, "parentid"), depth);
  return {
    k: "comment", id, parent: attr(node, "parentid"), post: thread, author: attr(node, "author"), avatar: link(attr(node, "avatar")),
    at: time(attr(node, "created")), edited: !!own('[data-testid*="edited"], time[edited]'), score: number(attr(actions, "score") || attr(node, "score")), hidden: has(actions, "is-score-hidden"),
    depth, vote: commentVote(actions), op: has(node, "is-op"),
    mod: known === "MODERATOR" || has(node, "is-mod-distinguished"), admin: known === "ADMIN", pinned: has(badges, "stickied"), locked: has(node, "locked"),
    flair: words(own("author-flair-event-handler")), path, saved: has(menu, "is-saved"), followed: has(menu, "is-followed"), replies: has(menu, "is-send-replies"), folded: has(node, "collapsed"),
    gone: attr(node, "author") === "[deleted]" || attr(node, "author") === "", body, cut,
  };
}

/** Comments of the thread [post] and the places where more of them wait, in the order the website draws them. */
async function thread(root: ParentNode, post: string, signal: AbortSignal, early: (rows: Row[]) => void): Promise<Row[]> {
  const rows: Row[] = [];
  const seen = new Set<string>();
  let count = 0;
  for (const node of root.querySelectorAll('shreddit-comment, faceplate-partial[src*="/more-comments/"], [slot="more-comments-permalink"] a, a[slot="more-comments-permalink"]')) {
    if (node.localName === "shreddit-comment") {
      const row = comment(node, post);
      if (row && !seen.has(row.id)) { seen.add(row.id); rows.push(row); }
      if (++count % 8 === 0) { if (count === 8) early([...rows]); await pause(); if (signal.aborted) return rows; }
      continue;
    }
    const above = node.closest("shreddit-comment");
    const depth = above ? number(attr(above, "depth")) + 1 : 0;
    const parent = attr(above, "thingid");
    if (node.localName === "a") {
      // Without a number, the link under a comment that already has a reply here leads to nothing new.
      if (above?.querySelector("shreddit-comment") && !node.querySelector("faceplate-number")) continue;
      rows.push({ k: "deeper", id: `deeper:${parent || rows.length}`, parent, depth, path: new URL(attr(node, "href"), location.origin).pathname });
      continue;
    }
    const cursors = node.querySelectorAll('input[name="cursor"]');
    const cursor = cursors.length === 1 ? attr(cursors[0]!, "value") : "";
    const method = attr(node, "method").toLowerCase();
    // Only the one kind of row that is known, and only for this thread, can be loaded here. Another leads to the post on Reddit.
    const known = !!cursor && (!method || method === "post") && waits(attr(node, "src"), post);
    const form = known ? { cursor } : {};
    const id = `more:${parent || "top"}:${rows.length}`;
    rows.push({ k: "more", id, parent, depth, at: known ? attr(node, "src") : "", form, count: number(attr(node.querySelector("faceplate-number"), "number") || /[?&]comments-remaining=(\d+)/.exec(attr(node, "src"))?.[1] || "0") });
  }
  // The website also draws a plain link beside most of these, for a browser without scripts.
  const open = new Set(rows.filter(row => row.k === "more").map(row => row.parent));
  return rows.filter(row => row.k !== "deeper" || !open.has(row.parent));
}

/** Whether the address of a "more" row is for the replies of the thread [post]. */
const waits = (address: string, post: string) => !!post && MORE.exec(address)?.[1]?.toLowerCase() === post;

const body = (root: Document): ParentNode => {
  // Replies past the first screen arrive inside a template.
  for (const late of root.querySelectorAll<HTMLTemplateElement>("template#deferred-comments, template[id*=deferred]")) late.replaceWith(late.content);
  unwrap(root);
  return root;
};

const POST = /^t3_[a-z0-9]+$/;
/** The thread in the address of its comments. It stands after the community, whose own name may look like an ID. */
const THREAD = /^\/svc\/shreddit\/comments\/r\/[^/?]+\/(t3_[a-z0-9]+)(?=[/?]|$)/i;

const WAYS = ["upvote", "downvote"] as const;
/** Something that can't be used, or that is inside such a thing. */
const SHUT = `[disabled], [inert], [hidden], [aria-disabled]:not([aria-disabled="false"])`;
/** The one element that fits, or null when there is none, or more than one. */
const only = (root: ParentNode | null | undefined, selector: string): HTMLElement | null => {
  const all = root?.querySelectorAll<HTMLElement>(selector) ?? [];
  return all.length === 1 ? all[0]! : null;
};
/** Whether the page draws this somewhere and it takes up room there. */
const visible = (node: HTMLElement): boolean => {
  const { width, height } = node.getBoundingClientRect();
  return width > 0 && height > 0 && node.checkVisibility({ opacityProperty: true, visibilityProperty: true });
};
/** Whether an element names a post or comment other than [id], or has a place for one that says something else. */
const strange = (node: Element, id: string): boolean => [...node.attributes].some(({ name, value }) =>
  /^(data-)?(thing|post|target)-?id$/.test(name) ? value !== id : (value.match(/\bt[13]_[a-z0-9]+\b/gi) ?? []).some(other => other !== id));

/**
 * Both arrows of a post, or null unless everything around them names this very post: its link, the bar of its buttons,
 * the part that holds the arrows, which also says that somebody is signed in, and the arrows themselves. Each arrow has
 * to say one direction only, in both places where it says so, and be there to be used.
 */
function arrows(node: HTMLElement): { up: HTMLElement; down: HTMLElement } | null {
  const id = attr(node, "id");
  const bar = only(node.shadowRoot, "rpl-action-bar");
  const holder = only(bar, "shreddit-vote-animations");
  if (!POST.test(id) || !leads(attr(node, "permalink"), id) || attr(bar, "thing-id") !== id || attr(holder, "thing-id") !== id) return null;
  if (only(node.shadowRoot, "shreddit-vote-animations") !== holder || !/^(true)?$/.test(holder?.getAttribute("logged-in") ?? "no")) return null;
  if (attr(node, "user-logged-in") === "false" || strange(node, id) || node.closest(SHUT) || !visible(node)) return null;
  const [up, down] = WAYS.map((way, index) => {
    const button = only(holder, `button[${way}]`);
    if (!button || button.hasAttribute(WAYS[1 - index]!) || attr(button, "data-action-bar-action") !== way || button.closest(SHUT) || !visible(button)) return null;
    // Neither the arrow nor anything between it and the post may name something else.
    for (let part: Element | null = button; part; part = part.parentElement) if (strange(part, id)) return null;
    // A second arrow anywhere else in the card makes it unclear which one belongs to it.
    return only(node.shadowRoot, `button[${way}]`) === button && !node.querySelectorAll(`button[${way}]`).length ? button : null;
  });
  return up && down ? { up, down } : null;
}

/** The vote a post says it has, or null when it does not say so plainly. */
const vote = (node: Element): number | null => {
  const mark = node.getAttribute("vote-type");
  // Without a vote the mark is absent. An empty one was never seen, so it says nothing.
  return mark === null ? 0 : POST_VOTES[mark] ?? null;
};

/** How the post stands, or null while its own mark and its two arrows do not all say the same. */
function voted(node: HTMLElement): number | null {
  const said = vote(node);
  const both = arrows(node);
  return both && said !== null && attr(both.up, "aria-pressed") === String(said === 1) && attr(both.down, "aria-pressed") === String(said === -1) ? said : null;
}

/**
 * The upvote of a post that has no vote yet, on the page where that was observed: the loaded front page, or the post's
 * own thread, as Reddit drew it. How a post looks after a vote was not observed, so nothing is ever taken back here, and
 * the downvote is never pressed.
 */
const votePost: Effect = {
  find(id) {
    if (!POST.test(id) || location.pathname !== "/" && !leads(location.pathname, id)) return null;
    // Two of them, wherever they are, leave it open which one the reader means.
    const node = only(document, `[id="${id}"]`);
    return node?.localName === "shreddit-post" && node.isConnected && !node.parentElement?.closest("shreddit-post, shreddit-ad-post") ? node : null;
  },
  state: voted,
  control: (node, from, to) => from === 0 && to === 1 ? arrows(node)?.up ?? null : null,
  request: to => ({ operation: "UpdatePostVoteState", target: "postId", field: "voteState", state: to === 1 ? "UP" : "NONE", reply: "updatePostVoteState" }),
};

/**
 * How the post [id] stands for the person [owner], from an answer of Reddit about it. Null when the answer holds it twice
 * or not at all, when its link or anything else on it names another post, when it does not say that somebody is signed
 * in, or when it does not say its vote plainly. No vote and no answer are different things.
 */
function standing(root: ParentNode, id: string, owner: string | null) {
  const node = only(root, `[id="${id}"]`);
  if (!owner || node?.localName !== "shreddit-post" || node.parentElement?.closest("shreddit-post, shreddit-ad-post")) return null;
  if (!leads(attr(node, "permalink"), id) || !has(node, "user-logged-in") || strange(node, id)) return null;
  const now = vote(node);
  return now === null ? null : { id, owner, vote: now };
}

function pages(page: typeof publicHtml): Record<string, Read> {
  return {
    /** Any page of posts: a feed, a community, a profile or a custom feed. */
    async posts({ at }, signal): Promise<Result> {
      const root = await page(String(at), signal);
      if (signal.aborted) return { rows: [] };
      const closed = gate(root);
      const rows = posts(root);
      if (!rows.length && closed) return { rows, status: "gate", extra: { text: closed } };
      const next = following(root);
      // A successful status can still be a notice instead of Popular's first page.
      if (!rows.length && !next && at?.startsWith("/svc/shreddit/feeds/popular-feed?") &&
          !new URLSearchParams(at.split("?")[1]).has("after")) return { rows, status: "unavailable" };
      return { rows, next };
    },

    async post({ id }, signal): Promise<Result> {
      if (!POST.test(String(id))) return { rows: [], status: "unavailable" };
      const owner = viewer(document)?.id ?? null;
      const root = await page(`/svc/shreddit/partial-feed-post/${id}?pvc=CommentsPage`, signal);
      const node = root.querySelector(`shreddit-post[id="${id}"]`);
      const row = node && post(node, true);
      if (!row && root.querySelector("shreddit-post")) return { rows: [], status: "unavailable" };
      // The same person before and after, or it is not known whose vote this shows.
      const seen = owner && owner === viewer(document)?.id ? standing(root, String(id), owner) : null;
      return { rows: row ? [row] : [], ...(seen ? { extra: { standing: seen } } : {}) };
    },

    async thread({ at }, signal, early): Promise<Result> {
      const root = await page(String(at), signal);
      if (signal.aborted) return { rows: [] };
      const tree = root.querySelector("shreddit-comment-tree");
      const extra = {
        total: number(attr(root.querySelector("shreddit-comment-tree-stats"), "total-comments") || attr(tree, "totalcomments")),
        sort: attr(root.querySelector("shreddit-comment-tree-stats"), "sort"),
        closed: !root.querySelector("comment-composer-host, shreddit-composer, faceplate-textarea-input"),
      };
      return { rows: await thread(body(root), THREAD.exec(String(at))?.[1]?.toLowerCase() ?? "", signal, rows => early({ rows, extra })), extra };
    },
  };
}

export const publicPages = pages(publicHtml);

export const reading: Area = {
  effects: { votePost },

  reads: {
    ...pages(html),

    /** The replies behind a "more" row. The website takes them with a form it gave with that row. */
    async more({ at, form, post }, signal): Promise<Result> {
      if (!waits(String(at), String(post))) return { rows: [], status: "unavailable" };
      const root = await html(String(at), signal, form as Record<string, string>);
      return { rows: await thread(body(root), String(post), signal, () => {}) };
    },
  },
};
