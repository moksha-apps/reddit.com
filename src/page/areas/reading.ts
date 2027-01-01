import type { Area, Read, Result, Row } from "../area.ts";
import { attr, has, link, number, pause, time, unwrap, words } from "../dom.ts";
import { eligible } from "../eligible.ts";
import { standing } from "../targets.ts";
import { discussion } from "../replyTarget.ts";
import { commentVote, complete, following, general, place, post, posts, stray } from "../posts.ts";
import { bytes, rich } from "../rich.ts";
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
/** A kept post must fit into one record with room to spare. */
const KEPT_MAX = 46_000;
/** The thread in the address of its comments. It stands after the community, whose own name may look like an ID. */
const THREAD = /^\/svc\/shreddit\/comments\/r\/[^/?]+\/(t3_[a-z0-9]+)(?=[/?]|$)/i;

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
      if (!row && root.querySelector("shreddit-post")) return { rows: [], status: "unavailable" };
      return { rows: row ? [row] : [] };
    },

    /**
     * One post as somebody without an account sees it, to keep on the phone. That Reddit answered says little, so the answer
     * itself has to show that nothing limits who may see the post. Otherwise the status is "barred", or "unclear" when it
     * can't be told, and `why` is the one word for the reason.
     */
    async kept({ id }, signal): Promise<Result> {
      if (!POST.test(String(id))) return { rows: [], status: "unavailable" };
      const root = await publicHtml(`/svc/shreddit/partial-feed-post/${id}?pvc=CommentsPage`, signal);
      const out = (status: "barred" | "unclear", why: string): Result => ({ rows: [], status, extra: { why } });
      const verdict = eligible(root, String(id), complete);
      if (verdict.take !== "yes") return out(verdict.take === "left" ? "barred" : "unclear", verdict.why);
      const node = root.querySelector(`shreddit-post[id="${id}"]`);
      const whole = node && post(node, true), card = node && post(node);
      if (!whole || !card) return out("unclear", "shape");
      const row = general({ ...whole, nsfw: false, spoiler: verdict.spoiler, text: card.text });
      const kept = { k: "kept", id: String(id), row };
      const short = bytes(kept) <= KEPT_MAX ? kept : { ...kept, row: { ...row, body: [], cut: true } };
      return bytes(short) <= KEPT_MAX ? { rows: [short] } : out("unclear", "long");
    },

    async thread({ at }, signal, early): Promise<Result> {
      const root = await page(String(at), signal);
      if (signal.aborted) return { rows: [] };
      const closed = gate(root);
      if (closed) return { rows: [], status: "gate", extra: { text: closed } };
      const contents = body(root);
      const tree = root.querySelector("shreddit-comment-tree");
      const stats = root.querySelector("shreddit-comment-tree-stats");
      // A successful notice or sign-in page cannot replace the last conversation with an empty one.
      if (!tree && !stats && !root.querySelector("shreddit-comment, comment-composer-host")) {
        return { rows: [], status: "unavailable" };
      }
      const extra = {
        total: number(attr(stats, "total-comments") || attr(tree, "totalcomments")),
        sort: attr(stats, "sort"),
        closed: !root.querySelector("comment-composer-host, shreddit-composer, faceplate-textarea-input"),
      };
      return { rows: await thread(contents, THREAD.exec(String(at))?.[1]?.toLowerCase() ?? "", signal, rows => early({ rows, extra })), extra };
    },
  };
}

export const publicPages = pages(publicHtml);

export const reading: Area = {
  reads: {
    ...pages(html),

    /** Only replies by this account to the exact original parent are relevant to a lost submission. */
    async reviewReply({ id, post, path, author }, signal): Promise<Result> {
      const target = { id: String(id), post: String(post), path: String(path), author: String(author) };
      const checked = await discussion(target, signal);
      if (!checked) return { rows: [], status: "unavailable" };
      const rows = checked.replies.slice(0, 10).map(node => comment(node, target.post)).filter((row): row is Row => row?.k === "comment");
      return { rows, extra: { owner: checked.owner, parent: target.id, post: target.post, path: target.path } };
    },

    async standing({ action, id, path }, signal): Promise<Result> {
      const value = await standing(String(action), String(id), String(path), signal);
      return value ? { rows: [], extra: { standing: value } } : { rows: [], status: "unavailable" };
    },

    /** The replies behind a "more" row. The website takes them with a form it gave with that row. */
    async more({ at, form, post }, signal): Promise<Result> {
      if (!waits(String(at), String(post))) return { rows: [], status: "unavailable" };
      const root = await html(String(at), signal, form as Record<string, string>);
      return { rows: await thread(body(root), String(post), signal, () => {}) };
    },
  },
};
