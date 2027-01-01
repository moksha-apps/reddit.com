import type { Effect } from "./area.ts";
import { all, attr, inside as contains, unwrap } from "./dom.ts";
import { shell } from "./identity.ts";
import { commentVote, leads, named, postActions, POST_VOTES, route } from "./posts.ts";
import { json, wholeHtml } from "./transport.ts";

const POST = /^t3_[a-z0-9]+$/;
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

/** Where Reddit says whose page this is. Who wrote a post is another matter, and never counts as the one who votes. */
const OWNER = /^(logged-in-user|current-user|viewer|voter|user)-?id$/;
/** Whether an element speaks of somebody else than the person [id] called [name] as the one who is signed in, or of nobody. */
const foreign = (node: Element, id: string, name: string): boolean => [...node.attributes].some(({ name: mark, value }) =>
  mark === "user-logged-in" ? !/^(true)?$/.test(value) : mark === "logged-in-username" ? value !== name : OWNER.test(mark) ? value !== id :
    !/^(?:(?:data-)?(?:post-|comment-)?author|subreddit|profile)-/.test(mark) && (value.match(/\bt2_[a-z0-9]+\b/gi) ?? []).some(other => other !== id));

/** What is inside a post. A page that was only fetched still has it in the template it came in. */
const inside = (node: Element): ParentNode | null =>
  node.shadowRoot ?? [...node.children].find((part): part is HTMLTemplateElement => part.localName === "template" && part.hasAttribute("shadowrootmode"))?.content ?? null;

/**
 * Both arrows of a post, or null unless everything around them names this very post: its link, the bar of its buttons,
 * the part that holds the arrows, and the arrows themselves. The part that holds them has the empty mark of somebody who
 * is signed in, as it was observed, and nothing up to the one outer element of the page speaks of another person. Each
 * arrow has to say one direction only, in both places where it says so. On the [loaded] page it is there to be used.
 */
function arrows(node: HTMLElement, loaded = true): { up: HTMLElement; down: HTMLElement } | null {
  const id = attr(node, "id");
  const home = shell(node.ownerDocument);
  const root = inside(node);
  if (!home || !root || node.closest("shreddit-app") !== home.node) return null;
  for (let part: Element | null = node; part; part = part.parentElement) if (foreign(part, home.id, home.name)) return null;
  const bar = only(root, "rpl-action-bar");
  const holder = only(bar, "shreddit-vote-animations");
  if (!POST.test(id) || !leads(attr(node, "permalink"), id) || attr(bar, "thing-id") !== id || attr(holder, "thing-id") !== id) return null;
  if (only(root, "shreddit-vote-animations") !== holder || holder?.getAttribute("logged-in") !== "") return null;
  if (strange(node, id) || node.closest(SHUT) || loaded && !visible(node)) return null;
  const [up, down] = WAYS.map((way, index) => {
    const button = only(holder, `button[${way}]`);
    if (!button || button.hasAttribute(WAYS[1 - index]!) || attr(button, "data-action-bar-action") !== way || button.closest(SHUT) || loaded && !visible(button)) return null;
    // Neither the arrow nor anything between it and the post may name something or somebody else.
    for (let part: Element | null = button; part; part = part.parentElement) if (strange(part, id) || foreign(part, home.id, home.name)) return null;
    // A second arrow anywhere else in the card makes it unclear which one belongs to it.
    return only(root, `button[${way}]`) === button && !node.querySelectorAll(`button[${way}]`).length ? button : null;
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
function voted(node: HTMLElement, loaded = true): number | null {
  const said = vote(node);
  const both = arrows(node, loaded);
  return both && said !== null && attr(both.up, "aria-pressed") === String(said === 1) && attr(both.down, "aria-pressed") === String(said === -1) ? said : null;
}

/** The one post [id] of a page, whose own link is the address the reader's post has. Two of them leave it open which one is meant. */
function card(root: Document, id: string, path: string): HTMLElement | null {
  const node = POST.test(id) && leads(path, id) ? only(root, `[id="${id}"]`) : null;
  return node?.localName === "shreddit-post" && node.isConnected && route(attr(node, "permalink")) === path && !node.parentElement?.closest("shreddit-post, shreddit-ad-post") ? node : null;
}


/** Full names alone are insufficient. A comment must also name its parent post and permalink. */
function remark(root: Document, id: string, path: string): HTMLElement | null {
  const { thread } = named(path);
  if (!/^t1_[a-z0-9]+$/.test(id) || !thread || !leads(path, id)) return null;
  const node = only(root, 'shreddit-comment[thingid="' + id + '"]');
  if (!node || attr(node, "postid") !== "t3_" + thread || !node.isConnected ||
      route(attr(node, "permalink")) !== path || node.closest("shreddit-ad-post")) return null;
  return node;
}

export const signed = (doc: Document, node: HTMLElement | null): HTMLElement | null => {
  const home = shell(doc);
  if (!node || !home || node.closest("shreddit-app") !== home.node || doc.querySelector("community-status-page, xpromo-nsfw-blocking-container, shreddit-forbidden")) return null;
  for (let part: HTMLElement | null = node; part; part = part.parentElement) {
    if (foreign(part, home.id, home.name) || part.matches(SHUT)) return null;
  }
  return node;
};

export const postAt = (doc: Document, id: string, path: string) => signed(doc, card(doc, id, path));
export const commentAt = (doc: Document, id: string, path: string) => signed(doc, remark(doc, id, path));

/** A vote always names the direction to press. Tapping an active arrow clears it. */
function choice(arrows: { up: HTMLElement; down: HTMLElement } | null, from: number, to: number) {
  if (!arrows || from === to || ![-1, 0, 1].includes(from) || ![-1, 0, 1].includes(to)) return null;
  return (to || from) === 1 ? arrows.up : arrows.down;
}

const votePost: Effect = {
  find: postAt,
  state: voted,
  control: (node, from, to) => choice(arrows(node), from, to),
};

function actionRow(node: HTMLElement) {
  const id = attr(node, "thingid");
  const row = only(node, 'shreddit-comment-action-row[comment-id="' + id + '"]');
  if (!row || row.closest("shreddit-comment") !== node || row.closest(SHUT)) return null;
  const post = attr(row, "post-id");
  if (post && post !== attr(node, "postid")) return null;
  return row;
}

/** Never descend through a child comment, even when its own arrows are the only visible pair. */
function commentArrows(node: HTMLElement) {
  const row = actionRow(node);
  if (!row) return null;
  const ways = WAYS.map(direction => {
    const buttons = parts(row, 'button[' + direction + '], button[data-action-bar-action="' + direction + '"]');
    if (buttons.length !== 1) return null;
    const button = buttons[0]!;
    const other = direction === "upvote" ? "downvote" : "upvote";
    const action = attr(button, "data-action-bar-action");
    if (button.hasAttribute(other) || action && action !== direction || button.closest(SHUT) || !visible(button)) return null;
    return button;
  });
  const [up, down] = ways;
  return up && down && up !== down ? { up, down } : null;
}

const voteComment: Effect = {
  find: commentAt,
  state(node, live) {
    const mark = commentVote(actionRow(node));
    if (!live || mark === null) return mark;
    const both = commentArrows(node);
    return both && attr(both.up, "aria-pressed") === String(mark === 1) &&
      attr(both.down, "aria-pressed") === String(mark === -1) ? mark : null;
  },
  control: (node, from, to) => choice(commentArrows(node), from, to),
};

/** Only traverse the identified toolbar. Page-wide labels can refer to an unrelated item. */
export function parts(host: HTMLElement, selector: string): HTMLElement[] {
  return [...(host.shadowRoot ? all<HTMLElement>(host.shadowRoot, selector) : []), ...all<HTMLElement>(host, selector)];
}

function postMenu(doc: Document, id: string, path: string) {
  const node = postAt(doc, id, path);
  if (!node) return null;
  const menu = postActions(node);
  return signed(doc, menu);
}

function commentMenu(doc: Document, id: string, path: string) {
  const node = commentAt(doc, id, path);
  if (!node) return null;
  const menus = [...node.querySelectorAll<HTMLElement>("shreddit-overflow-menu")].filter(menu => menu.closest("shreddit-comment") === node);
  if (menus.length !== 1) return null;
  const menu = menus[0]!;
  if (menu.hasAttribute("comment-id") && attr(menu, "comment-id") !== id ||
      menu.hasAttribute("permalink") && route(attr(menu, "permalink")) !== path) return null;
  return signed(doc, menu);
}

export const clickable = (item: HTMLElement) => !item.closest(SHUT) && visible(item);
export const unique = (items: HTMLElement[]) => items.length === 1 ? items[0]! : null;
const ROW = 'button, li, [role="menuitem"], [role="menu-item"], [role="button"], faceplate-menu-item, rpl-menu-item, [slot="menu-item"], [role="option"]';
const HANDLE = '#overflow-trigger, [slot="trigger"], [slot="button"], [data-testid="overflow-menu-trigger"], [data-testid="post-overflow-menu-button"]';
const ENTRY = 'li, [role="menuitem"], [role="menu-item"], [role="option"], [role="menu"], [slot="menu-item"], faceplate-menu-item, rpl-menu-item';
const triggerLabel = (button: HTMLElement) => (attr(button, "aria-label") || attr(button, "title") || button.innerText || "")
  .trim().toLowerCase().replace(/\s+/g, " ");
const menuWords = /^(?:(?:open|show|expand|toggle) )?(?:more )?(?:(?:post|comment) )?(?:action menu|actions(?: menu)?|options(?: menu)?|menu(?: options)?|overflow(?: menu)?|more(?: options)?)(?: for (?:this )?(?:post|comment))?$/;

/** On the phone the post ellipsis is called "Open user actions". That name alone is ambiguous. */
function mobilePostButton(menu: HTMLElement, button: HTMLElement) {
  if (!menu.matches("shreddit-post-overflow-menu[post-id]") || !button.matches("button") ||
      menu.ownerDocument.readyState === "loading" || !menu.isConnected || !button.isConnected ||
      attr(button, "aria-expanded") === "true" || parts(menu, ENTRY).some(clickable)) return false;
  const id = attr(menu, "post-id");
  if (!POST.test(id) || strange(button, id)) return false;
  const post = menu.ownerDocument.getElementById(id);
  return !!post?.matches("shreddit-post") && postActions(post) === menu;
}

function bound(button: HTMLElement, menu: HTMLElement) {
  if (!clickable(button) || button.hasAttribute("formaction") || button.hasAttribute("form") ||
      button.hasAttribute("href") || attr(button, "type") === "submit") return false;
  let at: HTMLElement | null = button;
  while (at && at !== menu) {
    if (at.matches(ENTRY + ", form, a[href], shreddit-post, shreddit-comment, shreddit-post-overflow-menu, shreddit-overflow-menu") ||
        at.hasAttribute("post-id") && attr(at, "post-id") !== attr(menu, "post-id") ||
        at.hasAttribute("comment-id") && attr(at, "comment-id") !== attr(menu, "comment-id")) return false;
    at = at.parentElement ?? ((at.getRootNode() as ShadowRoot).host as HTMLElement | undefined) ?? null;
  }
  return at === menu;
}

const innerOnly = (items: HTMLElement[]) => items.filter(outer => !items.some(inner => inner !== outer && contains(inner, outer)));
function handles(menu: HTMLElement) {
  const buttons = parts(menu, 'button, [role="button"]').filter(button => bound(button, menu));
  if (buttons.some(button => triggerLabel(button) === "open user actions")) {
    const single = unique(buttons);
    return single && mobilePostButton(menu, single) ? [single] : [];
  }
  const marked = buttons.filter(button => {
    if (attr(button, "aria-expanded") === "true") return false;
    if (button.matches('[aria-haspopup="menu"], [aria-haspopup="true"], [aria-expanded="false"]')) return true;
    const slot = button.closest(HANDLE);
    return !!slot && contains(slot, menu) || menuWords.test(triggerLabel(button));
  });
  if (marked.length) return innerOnly(marked);

  // The phone can use a native button directly in the named post-overflow component.
  // Refuse arbitrary descendants, competing controls, existing menus and contradictory labels.
  const single = unique(buttons);
  if (!single || !menu.matches("shreddit-post-overflow-menu[post-id]") || !single.matches("button") ||
      single.hasAttribute("aria-expanded") || single.hasAttribute("aria-haspopup") ||
      single.hasAttribute("data-action-bar-action") || parts(menu, ENTRY).some(clickable)) return [];
  return !triggerLabel(single) && !single.hasAttribute("aria-labelledby") && (single.parentElement === menu || single.parentNode === menu.shadowRoot) ? [single] : [];
}

/** Describe the reason without returning page labels, HTML or account data. */
export function menuStatus(menu: HTMLElement) {
  if (handles(menu).length > 1) return "ambiguous";
  const buttons = parts(menu, 'button, [role="button"]');
  if (!buttons.length) return "missing";
  if (!buttons.some(clickable)) return "hidden";
  if (buttons.some(button => attr(button, "aria-expanded") === "true")) return "open";
  const eligible = buttons.filter(button => bound(button, menu));
  if (!eligible.length) return "unbound";
  if (eligible.length > 1) return "ambiguous";
  return triggerLabel(eligible[0]!) ? "unmarked" : "unnamed";
}

/** A popover can leave its toolbar. Resolve only explicit ownership within the trigger's own tree. */
function popover(menu: HTMLElement, trigger: HTMLElement) {
  const root = trigger.getRootNode() as Document | ShadowRoot;
  const refs = ["aria-controls", "aria-owns", "popovertarget"].map(name => attr(trigger, name)).filter(Boolean);
  const id = refs[0];
  const choices = '[role="menu"], [popover], rpl-dialog, faceplate-menu, rpl-menu';
  let popup: HTMLElement | null = null;
  if (id && /^[a-z0-9._:-]+$/i.test(id) && refs.every(ref => ref === id)) {
    if (only(root, '[aria-controls="' + id + '"], [aria-owns="' + id + '"], [popovertarget="' + id + '"]') !== trigger) return null;
    popup = only(root, '[id="' + id + '"]');
  } else if (!refs.length && /^[a-z0-9._:-]+$/i.test(trigger.id) && only(root, '[id="' + trigger.id + '"]') === trigger) {
    // Some menus name their button in the reverse direction.
    popup = only(root, ':is(' + choices + ')[aria-labelledby="' + trigger.id + '"]');
  }
  if (!popup || contains(popup, menu) || contains(menu, popup) || !popup.matches(choices) ||
      !signed(document, popup) || popup.hasAttribute("post-id") && attr(popup, "post-id") !== attr(menu, "post-id") ||
      popup.hasAttribute("comment-id") && attr(popup, "comment-id") !== attr(menu, "comment-id")) return null;
  return popup;
}

function options(menu: HTMLElement, trigger: HTMLElement) {
  if (!trigger.isConnected || !contains(trigger, menu)) return [];
  const popup = popover(menu, trigger);
  const rows = parts(menu, ROW);
  if (popup) rows.push(...parts(popup, ROW));
  const id = attr(menu, "post-id");
  return rows.filter(item => {
    if (item === trigger || contains(trigger, item) || contains(item, trigger)) return false;
    // Reject nested actions, links and controls for a different target, even under the right button.
    let at: HTMLElement | null = item;
    while (at && at !== menu && at !== popup) {
      if (at.matches(SHUT + ", a[href], form, [formaction], shreddit-post, shreddit-comment, shreddit-post-overflow-menu, shreddit-overflow-menu") ||
          id && strange(at, id) || at.hasAttribute("comment-id") && attr(at, "comment-id") !== attr(menu, "comment-id")) return false;
      at = at.parentElement ?? ((at.getRootNode() as ShadowRoot).host as HTMLElement | undefined) ?? null;
    }
    return !!at;
  });
}

/** Bounded feedback only. Never return a page label, account or post identifier. */
export function optionStatus(menu: HTMLElement, trigger: HTMLElement) {
  if (!trigger.isConnected || !contains(trigger, menu)) return "changed";
  if (options(menu, trigger).some(clickable)) return "choice";
  return attr(trigger, "aria-expanded") === "true" ? "unrecognized" : "menu";
}

function menuEffect(find: Effect["find"], mark: string, add: RegExp, remove: RegExp): Effect {
  return {
    find,
    state(menu) {
      const value = menu.getAttribute(mark);
      return value === null ? 0 : value === "" || value === "true" ? 1 : null;
    },
    control(menu, from, to) {
      return from === 1 - to && (to === 0 || to === 1) ? unique(handles(menu)) : null;
    },
    option(menu, to, trigger) {
      const matches = options(menu, trigger).filter(item => {
        if (!clickable(item)) return false;
        const label = attr(item, "aria-label").trim() || item.innerText?.trim().replace(/\s+/g, " ");
        return !!label && (to ? add : remove).test(label);
      });
      // A faceplate wrapper and its own inner button represent a single choice.
      return unique(innerOnly(matches));
    },
  };
}

const communityPath = /^\/r\/([a-z0-9_]{2,21})\/$/i;

/** A community may also appear in cards or recommendations. Only its own header can offer membership. */
function membershipControl(node: HTMLElement, joined: boolean) {
  const name = attr(node, "name") || attr(node, "prefixed-name").replace(/^r\//i, "");
  const choices = parts(node, 'button, [role="button"]').filter(button => {
    if (!clickable(button) || button.hasAttribute("aria-haspopup") || button.hasAttribute("aria-expanded")) return false;
    const pressed = button.getAttribute("aria-pressed");
    if (pressed !== null && pressed !== String(joined)) return false;
    const label = (attr(button, "aria-label") || button.innerText || "").trim().toLowerCase().replace(/\s+/g, " ");
    const verbs = joined ? ["leave", "joined"] : ["join"];
    return verbs.some(word => label === word || label === word + " community" || label === word + " r/" + name.toLowerCase());
  });
  return unique(choices.filter(outer => !choices.some(inner => inner !== outer && contains(inner, outer))));
}

const membership: Effect = {
  find(doc, id, path) {
    const name = communityPath.exec(path)?.[1]?.toLowerCase();
    if (!name || !/^t5_[a-z0-9]+$/.test(id)) return null;
    const matches = [...doc.querySelectorAll<HTMLElement>('shreddit-join-button[subreddit-id="' + id + '"]')].filter(node => {
      if (node.closest("shreddit-post, shreddit-ad-post, shreddit-comment, community-recommendation")) return false;
      const own = attr(node, "name").toLowerCase();
      const prefix = attr(node, "prefixed-name").toLowerCase();
      return !!(own || prefix) && (!own || own === name) && (!prefix || prefix === "r/" + name);
    });
    return signed(doc, unique(matches));
  },
  state(node) {
    const flag = node.getAttribute("subscribed");
    if (flag !== null && !["", "true", "false"].includes(flag)) return null;
    const joined = flag !== null && flag !== "false";
    return membershipControl(node, joined) ? Number(joined) : null;
  },
  control(node, from, to) {
    return from === 1 - to && (to === 0 || to === 1) ? membershipControl(node, from === 1) : null;
  },
};

export const marks: Record<string, Effect> = {
  votePost, voteComment,
  savePost: menuEffect(postMenu, "is-post-saved", /^save(?: post)?$/i, /^(?:unsave(?: post)?|remove from saved)$/i),
  saveComment: menuEffect(commentMenu, "is-saved", /^save(?: comment)?$/i, /^(?:unsave(?: comment)?|remove from saved)$/i),
  followPost: menuEffect(postMenu, "is-post-followed", /^follow(?: post)?$/i, /^(?:unfollow|stop following)(?: post)?$/i),
  followComment: menuEffect(commentMenu, "is-followed", /^follow(?: comment)?$/i, /^(?:unfollow|stop following)(?: comment)?$/i),
};

export function mark(kind: string, id: string, path: string): Effect | null {
  if (kind === "membership") return /^t5_[a-z0-9]+$/.test(id) && communityPath.test(path) ? membership : null;
  if (!Object.hasOwn(marks, kind) || !/^\/(?:r|user)\/[a-z0-9_-]+\/comments\//i.test(path) ||
      route(path) !== path || !leads(path, id)) return null;
  if (kind.endsWith("Post") && (!POST.test(id) || named(path).comment)) return null;
  if (kind.endsWith("Comment") && !/^t1_[a-z0-9]+$/.test(id)) return null;
  return marks[kind] ?? null;
}

/** Read the item again without reusing a feed, a prefetched result or the optimistic control. */
export async function standing(kind: string, id: string, path: string, signal: AbortSignal) {
  const effect = mark(kind, id, path);
  if (!effect) return null;
  if (kind === "membership") {
    const owner = shell(document)?.id;
    if (!owner) return null;
    // The navigation list can lag a change for a minute. Read the account-specific flag instead.
    const about = (await json(path + "about.json", signal, true))?.data;
    if (signal.aborted || about?.name !== id || typeof about.user_is_subscriber !== "boolean" ||
        about.display_name?.toLowerCase() !== communityPath.exec(path)?.[1]?.toLowerCase()) return null;
    const viewer = (await json("/api/me.json", signal, true))?.data;
    if (signal.aborted || !viewer?.id || "t2_" + viewer.id !== owner || shell(document)?.id !== owner) return null;
    return { owner, id, path, kind, value: Number(about.user_is_subscriber) };
  }
  const root = await wholeHtml(path, signal);
  if (signal.aborted) return null;
  for (const part of root.querySelectorAll<HTMLTemplateElement>("template#deferred-comments")) part.replaceWith(part.content);
  unwrap(root);
  const owner = shell(root)?.id;
  const node = owner && effect.find(root, id, path);
  if (!owner || !node) return null;
  const value = effect.state(node, false);
  return value == null ? null : { owner, id, path, kind, value };
}
