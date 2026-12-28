import type { Area, Ask, Read, Ready, Result, Row, Stage } from "../area.ts";
import { bring, choose, confirm, editor, names, need, toggle, told, Unready } from "../controls.ts";
import { all, attr, deep, has, inside, link, number, pause, time, until, unwrap, wait, within, words } from "../dom.ts";
import { following, post, posts } from "../posts.ts";
import { rich } from "../rich.ts";
import { html, publicHtml } from "../transport.ts";

/** Some communities show a question or a notice where their posts would be. */
export function gate(root: Document): string {
  const box = root.querySelector('community-status-page, xpromo-nsfw-blocking-container, [id*="nsfw-blocking"], shreddit-forbidden, [data-testid*="private-community"]');
  if (box) return words(box).slice(0, 400) || "closed";
  return "";
}

function comment(node: Element): Row | null {
  const id = attr(node, "thingid");
  if (!/^t1_[a-z0-9]+$/.test(id)) return null;
  // The children are inside this element too, so only its own parts are read.
  const own = <T extends Element>(selector: string) => [...node.querySelectorAll<T>(selector)].find(found => found.closest("shreddit-comment") === node) ?? null;
  const actions = node.querySelector(`shreddit-comment-action-row[comment-id="${id}"]`);
  const badges = own("shreddit-comment-badges");
  const vote = attr(actions, "vote-state");
  const text = node.querySelector(`[id="${id}-post-rtjson-content"]`) ?? node.querySelector(`[id="${id}-comment-rtjson-content"]`);
  const { body, cut } = rich(text);
  const known = attr(badges, "distinguished-as");
  const menu = own("shreddit-overflow-menu");
  return {
    k: "comment", id, parent: attr(node, "parentid"), post: attr(node, "postid"), author: attr(node, "author"), avatar: link(attr(node, "avatar")),
    at: time(attr(node, "created")), edited: !!own('[data-testid*="edited"], time[edited]'), score: number(attr(actions, "score") || attr(node, "score")), hidden: has(actions, "is-score-hidden"),
    depth: number(attr(node, "depth")), vote: vote === "UP" ? 1 : vote === "DOWN" ? -1 : 0, op: has(node, "is-op"),
    mod: known === "MODERATOR" || has(node, "is-mod-distinguished"), admin: known === "ADMIN", pinned: has(badges, "stickied"), locked: has(node, "locked"),
    flair: words(own("author-flair-event-handler")), path: attr(node, "permalink"), saved: has(menu, "is-saved"), followed: has(menu, "is-followed"), replies: has(menu, "is-send-replies"), folded: has(node, "collapsed"),
    gone: attr(node, "author") === "[deleted]" || attr(node, "author") === "", body, cut,
  };
}

/** Comments and the places where more of them wait, in the order the website draws them. */
async function thread(root: ParentNode, signal: AbortSignal, early: (rows: Row[]) => void): Promise<Row[]> {
  const rows: Row[] = [];
  const seen = new Set<string>();
  let count = 0;
  for (const node of root.querySelectorAll('shreddit-comment, faceplate-partial[src*="/more-comments/"], [slot="more-comments-permalink"] a, a[slot="more-comments-permalink"]')) {
    if (node.localName === "shreddit-comment") {
      const row = comment(node);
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
    const form = Object.fromEntries([...node.querySelectorAll<HTMLInputElement>('input[type="hidden"], input[name]')].filter(field => field.name && field.name !== "csrf_token").map(field => [field.name, attr(field, "value")]));
    const id = `more:${parent || "top"}:${rows.length}`;
    rows.push({ k: "more", id, parent, depth, at: attr(node, "src"), form, count: number(attr(node.querySelector("faceplate-number"), "number") || new URL(attr(node, "src"), location.origin).searchParams.get("comments-remaining")) });
  }
  // The website also draws a plain link beside most of these, for a browser without scripts.
  const open = new Set(rows.filter(row => row.k === "more").map(row => row.parent));
  return rows.filter(row => row.k !== "deeper" || !open.has(row.parent));
}

const body = (root: Document): ParentNode => {
  // Replies past the first screen arrive inside a template.
  for (const late of root.querySelectorAll<HTMLTemplateElement>("template#deferred-comments, template[id*=deferred]")) late.replaceWith(late.content);
  unwrap(root);
  return root;
};

const POST = /^t3_[a-z0-9]+$/;
const COMMENT = /^t1_[a-z0-9]+$/;

/** A part of the page that shows one post or comment, and the elements in it that carry its ID. */
interface Part { id: string; host: HTMLElement; own: HTMLElement[] }

/** The card Reddit's own feeds show for one post. */
async function card(ask: Ask, signal: AbortSignal): Promise<Part & { node: HTMLElement }> {
  const id = String(ask.id);
  if (!POST.test(id)) throw new Unready("missing");
  const host = await bring(`/svc/shreddit/partial-feed-post/${id}?pvc=SubredditFeed&fvt=cardView`, signal);
  const node = host.querySelector<HTMLElement>(`shreddit-post[id="${id}"]`);
  if (!node) throw new Unready("missing");
  return { id, host, node, own: [node] };
}

/** One comment without its replies. */
async function said(ask: Ask, signal: AbortSignal): Promise<Part> {
  const id = String(ask.id);
  if (!COMMENT.test(id)) throw new Unready("missing");
  const query = new URLSearchParams({ depth: "0", subredditName: String(ask.sub ?? "") });
  const host = await bring(`/svc/shreddit/comment/${id}?${query}`, signal);
  const own = [...host.querySelectorAll<HTMLElement>(`[thingid="${id}"], [comment-id="${id}"]`)];
  if (!own.length) throw new Unready("missing");
  return { id, host, own };
}

/** The button that opens the menu of exactly this post or comment. A crosspost can hold the menu of another one. */
function opener({ id, own }: Part, selector: string): HTMLElement | null {
  const found = own.flatMap(one => [...one.shadowRoot ? all<HTMLElement>(one.shadowRoot, selector) : [], ...all<HTMLElement>(one, selector)]);
  const mine = found.find(button => names(button, id));
  if (found.length && !mine) throw new Unready("unclear");
  return mine ?? null;
}

/** The arrow to press for a wish of 1, -1 or 0. Pressing a lit arrow takes the vote back. */
async function arrow(root: () => ParentNode | null | undefined, wish: unknown, signal: AbortSignal): Promise<Pick<Ready, "target" | "holds">> {
  const up = await need(() => root()?.querySelector<HTMLElement>("button[upvote]"), signal);
  const down = await need(() => root()?.querySelector<HTMLElement>("button[downvote]"), signal);
  const [liked, disliked] = [told(up, "aria-pressed"), told(down, "aria-pressed")];
  if (liked && disliked) throw new Unready("unclear");
  const now = liked ? 1 : disliked ? -1 : 0;
  if (now === wish) return { target: null };
  return {
    target: wish === 1 || !wish && liked ? up : down,
    holds: () => attr(up, "aria-pressed") === String(liked) && attr(down, "aria-pressed") === String(disliked),
  };
}

/** A switch in the menu of a post or a comment. */
const item = (part: (ask: Ask, signal: AbortSignal) => Promise<Part>, trigger: string, label: RegExp, operation: string): Stage =>
  async (ask, signal): Promise<Ready> => {
    const found = await part(ask, signal);
    const entry = await choose(() => opener(found, trigger), label, [found.id], signal);
    return { ...toggle(entry, ask.value), answers: [operation], names: found.id };
  };
const POST_MENU = "shreddit-post-overflow-menu button";
const COMMENT_MENU = "#overflow-trigger";

/** Reddit asks before it deletes. The applet has asked by then, so this opens the question at its Delete button. */
async function deletion(ask: Ask, signal: AbortSignal, kind: "post" | "comment"): Promise<Ready> {
  const id = String(ask.id);
  if (!(kind === "post" ? POST : COMMENT).test(id)) throw new Unready("missing");
  const part = `${kind}-deletion-modal`;
  const ready = await confirm(`/svc/shreddit/${part}`, `shreddit-${part}`, modal => modal[kind === "post" ? "openModalForPost" : "openModalForComment"](id), modal => names(modal, id), all => all.find(button => button.id === "deleteBtn"), signal);
  return { ...ready, answers: [kind === "post" ? "DeletePost" : "DeleteComment"], names: id };
}

/** The new comment in Reddit's reply, when it stands under what was answered. */
function created(reply: string, under: string): string {
  const above = POST.test(under) ? "postid" : "parentid";
  for (const node of new DOMParser().parseFromString(reply, "text/html").querySelectorAll("shreddit-comment[thingid]")) {
    if (COMMENT.test(attr(node, "thingid")) && attr(node, above) === under) return attr(node, "thingid");
  }
  return "";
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
      return { rows: await thread(body(root), signal, rows => early({ rows, extra })), extra };
    },
  };
}

export const publicPages = pages(publicHtml);

export const reading: Area = {
  stages: {
    async votePost(ask, signal) {
      const { id, node } = await card(ask, signal);
      return { ...await arrow(() => node.shadowRoot, ask.value, signal), answers: ["UpdatePostVoteState"], names: id };
    },
    async voteComment(ask, signal) {
      const { id, own } = await said(ask, signal);
      const row = () => own.map(one => one.matches("shreddit-comment-action-row") ? one : one.querySelector("shreddit-comment-action-row")).find(Boolean);
      return { ...await arrow(() => row()?.shadowRoot, ask.value, signal), answers: ["UpdateCommentVoteState"], names: id };
    },
    /** A vote in a poll. Reddit takes one vote and shows the results from then on, so it cannot be changed. */
    async votePoll(ask, signal) {
      const { id, node } = await card(ask, signal);
      const box = await need(() => node.querySelector<HTMLElement>("shreddit-post-poll"), signal);
      // Without options the poll is over or was answered elsewhere, and which option was taken cannot be told from here.
      if (!box.querySelector('faceplate-radio-input[name="poll"]')) throw new Unready("missing");
      const option = [...box.querySelectorAll<HTMLElement>('faceplate-radio-input[name="poll"]')].find(one => attr(one, "value") === String(ask.value));
      if (!option) throw new Unready("missing");
      // The code for polls loads when a poll first appears, which can take a while.
      await need(() => customElements.get("shreddit-post-poll") && customElements.get("faceplate-radio-input"), signal, 20_000);
      await wait(300);
      option.click();
      const target = await need(() => [...box.querySelectorAll<HTMLButtonElement>("button")].filter(one => !one.disabled && /^vote$/i.test(words(one))).at(-1), signal);
      return { target, answers: ["UpdatePostPollVoteState"], names: id, holds: () => attr(option, "aria-checked") === "true" };
    },
    savePost: item(card, POST_MENU, /save/i, "UpdatePostSaveState"),
    hidePost: item(card, POST_MENU, /^(?:un)?hide(?: post)?$/i, "UpdatePostHideState"),
    /** Offered only for a post that Reddit suggested. Its feed says so on the menu, and the card alone does not. */
    async fewerPost(ask, signal) {
      const found = await card(ask, signal);
      const menu = await need(() => found.node.querySelector<HTMLElement>("shreddit-post-overflow-menu"), signal);
      menu.setAttribute("is-recommended-post", "");
      menu.setAttribute("recommendation-source", String(ask.source));
      const { item: target, holds } = await choose(() => opener(found, POST_MENU), /fewer/i, [found.id], signal);
      return { target, holds, answers: ["UpdateRecommendationPreferences"], names: String(ask.sub) };
    },
    followPost: item(card, POST_MENU, /follow/i, "UpdatePostFollowState"),
    repliesPost: item(card, POST_MENU, /reply notifications/i, "UpdatePostSendRepliesState"),
    adultPost: item(card, POST_MENU, /nsfw/i, "UpdatePostNsfwState"),
    spoilerPost: item(card, POST_MENU, /spoiler/i, "UpdatePostSpoilerState"),
    saveComment: item(said, COMMENT_MENU, /save/i, "UpdateCommentSaveState"),
    followComment: item(said, COMMENT_MENU, /follow/i, "UpdateCommentFollowState"),
    repliesComment: item(said, COMMENT_MENU, /reply notifications/i, "UpdateCommentSendRepliesState"),
    deletePost: (ask, signal) => deletion(ask, signal, "post"),
    deleteComment: (ask, signal) => deletion(ask, signal, "comment"),

    /**
     * A new comment, on the page of its own thread. That page carries what Reddit's editor needs to send, which a
     * part put into another page does not. With an `id` of a comment this answers that comment.
     */
    async comment(ask, signal) {
      const id = String(ask.id);
      let host: ParentNode | null = null;
      if (COMMENT.test(id)) {
        const own = () => document.querySelector(`shreddit-comment[thingid="${id}"]`);
        const button = await need(() => {
          const found = own()?.querySelector<HTMLElement>(`:scope > [slot="actionRow"] [slot="comment-reply"] button, shreddit-comment-action-row[comment-id="${id}"] [slot="comment-reply"] button`);
          return found?.closest("shreddit-comment-action-row")?.shadowRoot ? found : null;
        }, signal, 12_000);
        const find = () => document.querySelector(`comment-composer-host[parent-id="${id}"]`);
        for (let pass = 0; pass < 6 && !host; pass++) { button.click(); host = await until(find, signal, 1500); }
      } else if (POST.test(id)) {
        host = await need(() => [...document.querySelectorAll("comment-composer-host")].find(one => one.getAttribute("post-id") === id && !one.closest("shreddit-comment")), signal, 12_000);
      }
      if (!host) throw new Unready("missing");
      const under = host as Element;
      const form = await editor(under, signal);
      const holds = () => attr(under, COMMENT.test(id) ? "parent-id" : "post-id") === id && [form.field, form.target].every(one => inside(one, under));
      return { ...form, holds, answers: ["/create-comment"], names: "", result: reply => created(reply, id), proves: true };
    },
    async editComment(ask, signal) {
      const found = await said(ask, signal);
      const { id, host } = found;
      (await choose(() => opener(found, COMMENT_MENU), /^edit comment/i, [id], signal)).item.click();
      const form = await editor(host, signal);
      // The part that was brought here holds this one comment, and the form that opened in it can only be for that one.
      const holds = () => [form.field, form.target].every(one => inside(one, host)) &&
        found.own.some(one => one.isConnected) && ["thingid", "comment-id"].every(name => all(host, `[${name}]`).every(one => attr(one, name) === id));
      if (!holds()) throw new Unready("unclear");
      return { ...form, holds, answers: ["UpdateComment", "/edit-comment", "/svc/shreddit/comment"], names: id };
    },
  },

  reads: {
    ...pages(html),

    /** The replies behind a "more" row. The website takes them with a form it gave with that row. */
    async more({ at, form }, signal): Promise<Result> {
      const root = await html(String(at), signal, form as Record<string, string>);
      return { rows: await thread(body(root), signal, () => {}) };
    },
  },
};
