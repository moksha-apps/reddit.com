import { attr, inside, unwrap } from "./dom.ts";
import { shell } from "./identity.ts";
import { leads, named, route } from "./posts.ts";
import { clickable, commentAt, parts, postAt, signed, unique } from "./targets.ts";
import { wholeHtml } from "./transport.ts";

export interface Destination { id: string; post: string; path: string; author: string }
const POST = /^t3_[a-z0-9]+$/;
const COMMENT = /^t1_[a-z0-9]+$/;
const CLOSED = '[locked], [archived], [removed], [is-locked], [is-archived], [is-deleted]';
const notice = '[slot="post-archived-banner"], [slot="post-removed-banner"], [slot="post-locked-banner"]';

function address({ id, post, path }: Destination) {
  if (!POST.test(post) || !/^\/r\/[a-z0-9_]{2,21}\/comments\//i.test(path) ||
      route(path) !== path || !leads(path, post)) return false;
  return id === post ? !named(path).comment : COMMENT.test(id) && leads(path, id);
}

/** A comment never falls back to its post when the original parent disappeared. */
export function parent(doc: Document, target: Destination) {
  if (!address(target)) return null;
  const { id, post, path, author } = target;
  const root = doc.querySelector('shreddit-post[id="' + post + '"]');
  const own = route(attr(root, "permalink"));
  const postNode = postAt(doc, post, own);
  if (!postNode || named(own).comment || own.split("/")[2]?.toLowerCase() !== path.split("/")[2]?.toLowerCase() ||
      postNode.matches(CLOSED) || postNode.querySelector(notice)) return null;
  const node = id === post ? (own === path ? postNode : null) : commentAt(doc, id, path);
  return node && !node.matches(CLOSED) && author && attr(node, "author") === author && author !== "[deleted]" ? node : null;
}

/** An initially closed editor must be opened by its own post or its exact comment. */
export function opener(node: HTMLElement, { id, post }: Destination) {
  if (id !== post) {
    const controls = [...node.querySelectorAll<HTMLElement>('[slot="comment-reply"]')].filter(part =>
      part.closest("shreddit-comment") === node &&
      (!part.hasAttribute("comment-id") || attr(part, "comment-id") === id) &&
      (!part.closest("shreddit-comment-action-row[comment-id]") ||
        attr(part.closest("shreddit-comment-action-row"), "comment-id") === id));
    const slot = unique(controls);
    if (!slot) return null;
    const buttons = slot.matches("button") ? [slot] : parts(slot, "button");
    return unique(buttons.filter(button => clickable(button) && (!button.hasAttribute("comment-id") || attr(button, "comment-id") === id)));
  }
  const inputs = [...document.querySelectorAll<HTMLElement>("faceplate-textarea-input")].filter(box => {
    if (!clickable(box) || !signed(document, box) || box.closest("shreddit-comment, shreddit-ad-post")) return false;
    const under = attr(box.closest("[parent-id]"), "parent-id");
    const owner = box.closest("[post-id], shreddit-post");
    return (!under || under === post) && (owner === node || !!owner && attr(owner, "post-id") === post);
  });
  return unique(inputs);
}

export interface Editor { host: HTMLElement; field: HTMLElement }

/** Only Reddit's unformatted comment editor, never a post composer or an edit of an older comment. */
export function editor(target: Destination): Editor | null {
  const { id, post } = target;
  const hosts = [...document.querySelectorAll<HTMLElement>('comment-composer-host[post-id="' + post + '"]')].filter(node => {
    const parentId = attr(node, "parent-id");
    const comment = node.closest("shreddit-comment");
    if (comment && attr(comment, "thingid") !== id) return false;
    if (node.matches("[comment-id], [edit], [is-edit], [edit-mode]") || !signed(document, node)) return false;
    return id === post ? !parentId || parentId === post : parentId === id;
  });
  const host = unique(hosts);
  if (!host) return null;
  const field = unique(parts(host, '[contenteditable="true"]').filter(clickable));
  if (!field || !field.isContentEditable || field.matches('[aria-readonly="true"]') ||
      field.querySelector('img, video, audio, [contenteditable="false"]')) return null;
  return { host, field };
}

export function sendButton({ host }: Editor, { id, post }: Destination) {
  const button = unique(parts(host, 'button[slot="submit-button"], button#comment-composer-submit-button').filter(clickable));
  if (!button || !inside(button, host) || button.hasAttribute("formaction") ||
      button.hasAttribute("parent-id") && attr(button, "parent-id") !== id ||
      button.hasAttribute("post-id") && attr(button, "post-id") !== post) return null;
  const label = (attr(button, "aria-label") || button.innerText || "").trim();
  return /^(?:comment|reply|post comment|post reply)$/i.test(label) ? button : null;
}

export function byViewer(node: Element, target: Destination, name: string) {
  const id = attr(node, "thingid");
  const path = route(attr(node, "permalink"));
  const parentId = attr(node, "parentid");
  const top = !parentId && target.id === target.post && attr(node, "depth") === "0" && !node.parentElement?.closest("shreddit-comment");
  return COMMENT.test(id) && id !== target.id && leads(path, id) && leads(path, target.post) &&
    (parentId === target.id || top) && attr(node, "postid") === target.post && attr(node, "author") === name;
}

export function matchesText(node: Element, text: string) {
  const id = attr(node, "thingid");
  if (!COMMENT.test(id)) return false;
  const content = node.querySelector('[id="' + id + '-comment-rtjson-content"], [id="' + id + '-post-rtjson-content"]');
  return content?.closest("shreddit-comment") === node && content.textContent?.trim() === text;
}

/** Reopen an exact parent for an unresolved attempt. The reader decides after seeing this discussion. */
export async function discussion(target: Destination, signal: AbortSignal) {
  if (!address(target)) return null;
  const doc = await wholeHtml(target.path, signal);
  if (signal.aborted) return null;
  for (const part of doc.querySelectorAll<HTMLTemplateElement>("template#deferred-comments")) part.replaceWith(part.content);
  unwrap(doc);
  const viewer = shell(doc);
  if (!viewer?.name || viewer.id !== shell(document)?.id || !parent(doc, target)) return null;
  const replies = [...doc.querySelectorAll("shreddit-comment")].filter(row => byViewer(row, target, viewer.name));
  return { owner: viewer.id, replies };
}
