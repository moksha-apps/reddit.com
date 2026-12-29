import type { Area, Effect, Read, Result, Row } from "../area.ts";
import { bring, need, Unready, STAGE } from "../controls.ts";
import { attr, has, link, number, pause, time, until, unwrap, words } from "../dom.ts";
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
  if (!path) return stray("comment", id, attr(node, "permalink"), attr(node, "parentid"), depth);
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
const SHUT = `[disabled], [aria-disabled]:not([aria-disabled="false"])`;
/** The one element that fits, or null when there is none, or more than one. */
const only = (root: ParentNode | null | undefined, selector: string): HTMLElement | null => {
  const all = root?.querySelectorAll<HTMLElement>(selector) ?? [];
  return all.length === 1 ? all[0]! : null;
};

/**
 * Both arrows of a post, or null unless everything around them names this very post: its link, the bar of its buttons
 * and the part that holds the arrows, which also says that somebody is signed in. Each arrow has to say one direction
 * only, in both places where it says so, and be usable.
 */
function arrows(node: HTMLElement): { up: HTMLElement; down: HTMLElement } | null {
  const id = attr(node, "id");
  const bar = only(node.shadowRoot, "rpl-action-bar");
  const holder = only(bar, "shreddit-vote-animations");
  if (!POST.test(id) || !leads(attr(node, "permalink"), id) || attr(bar, "thing-id") !== id || attr(holder, "thing-id") !== id) return null;
  if (only(node.shadowRoot, "shreddit-vote-animations") !== holder || !/^(true)?$/.test(holder?.getAttribute("logged-in") ?? "no")) return null;
  // The part that was fetched holds this post and no other.
  if (only(node.closest(STAGE), "shreddit-post") !== node) return null;
  const [up, down] = WAYS.map((way, index) => {
    const button = only(holder, `button[${way}]`);
    const plain = button && !button.hasAttribute(WAYS[1 - index]!) && attr(button, "data-action-bar-action") === way &&
      !button.closest(SHUT) && !node.closest(SHUT);
    if (!plain) return null;
    // Nothing between the arrow and the bar may name something else.
    for (let part = button.parentElement; part && part !== bar; part = part.parentElement) if (part.hasAttribute("thing-id") && attr(part, "thing-id") !== id) return null;
    // A second arrow anywhere else in the card makes it unclear which one belongs to it.
    return only(node.shadowRoot, `button[${way}]`) === button && !node.querySelectorAll(`button[${way}]`).length ? button : null;
  });
  return up && down ? { up, down } : null;
}

/** How the post stands, or null while its own mark and its two arrows do not all say the same. */
function voted(node: HTMLElement): number | null {
  // Without a vote the mark is absent. An empty one was never seen, so it says nothing.
  const mark = node.getAttribute("vote-type");
  const vote = mark === null ? 0 : mark ? POST_VOTES[mark] : undefined;
  const both = arrows(node);
  return both && vote !== undefined && attr(both.up, "aria-pressed") === String(vote === 1) && attr(both.down, "aria-pressed") === String(vote === -1) ? vote : null;
}

/**
 * The upvote of a post that has no vote yet. How a post looks after a vote was not observed, so nothing is ever taken
 * back here, and the downvote is never pressed.
 */
const votePost: Effect = {
  async bring(id, signal) {
    if (!POST.test(id)) throw new Unready("missing");
    const host = await bring(`/svc/shreddit/partial-feed-post/${id}?pvc=SubredditFeed&fvt=cardView`, signal);
    const all = host.querySelectorAll<HTMLElement>(`shreddit-post[id="${id}"]`);
    const node = all[0];
    if (all.length !== 1 || !node || !leads(attr(node, "permalink"), id)) throw new Unready("missing");
    await need(() => node.shadowRoot?.querySelector("button[upvote]"), signal);
    // The arrows are there. What they say settles at once, or it is not what is known here.
    if (!await until(() => voted(node) !== null, signal, 1500)) throw new Unready("unclear");
    return node;
  },
  state: voted,
  control: (node, from, to) => from === 0 && to === 1 ? arrows(node)?.up ?? null : null,
  request: to => ({ operation: "UpdatePostVoteState", target: "postId", field: "voteState", state: to === 1 ? "UP" : "NONE", reply: "updatePostVoteState" }),
};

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
      const root = await page(`/svc/shreddit/partial-feed-post/${id}?pvc=CommentsPage`, signal);
      const node = root.querySelector(`shreddit-post[id="${id}"]`);
      const row = node && post(node, true);
      return row || !root.querySelector("shreddit-post") ? { rows: row ? [row] : [] } : { rows: [], status: "unavailable" };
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
