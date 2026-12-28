const PARTIAL = "text/vnd.reddit.partial+html, text/html;q=0.9";
const NAME = "[A-Za-z0-9_-]{1,50}";

/** The only addresses a read may ask for. Anything else is a mistake or a link from a page. */
const READABLE = [
  /^\/svc\/shreddit\/(feeds|community-more-posts|partial-feed-post|comments?|more-comments|search|profiles|user-hover-card|community-hover-card|(post|comment)-deletion-modal|subreddit-mute-modal|custom-feed-(add|create)-modal|left-nav-[a-z-]+|notifications-inbox-content|header-action-item-inbox|feed)(\/|\?|$)/,
  /^\/search\/\?/, /^\/explore\/([a-z0-9_]+\/)*(\?|$)/, /^\/notifications\/?$/, /^\/drafts\/?$/, /^\/settings\/[a-z]+\/?$/,
  new RegExp(`^/r/${NAME}/(\\?|$|search/|wiki/|submit/)`), new RegExp(`^/r/${NAME}/about(/rules|/moderators)?\\.json(\\?|$)`),
  new RegExp(`^/r/${NAME}/comments/[a-z0-9]+/`),
  new RegExp(`^/user/${NAME}/`), /^\/message\/(inbox|unread|sent|messages)\.json/, /^\/api\/me\.json/,
  new RegExp(`^/svc/shreddit/r/${NAME}/search/\\?`),
];

export class Refused extends Error {
  /** `reason` is the word Reddit gives for closing a community, such as "private" or "banned". */
  constructor(readonly status: number, readonly reason = "") { super(`Reddit answered ${status}`); }
}

export function readable(address: string): string {
  const url = new URL(address, location.origin);
  const path = url.pathname + url.search;
  if (url.origin !== location.origin || !READABLE.some(shape => shape.test(path))) throw new Error("Not an address this applet reads");
  return path;
}

async function request(address: string, signal: AbortSignal, accept: string, form?: Record<string, string>, anonymous = false): Promise<string> {
  const init: RequestInit = { signal, headers: { Accept: accept } };
  if (anonymous) {
    init.credentials = "omit";
    init.redirect = "error";
    init.cache = "no-store";
  }
  if (form) {
    init.method = "POST";
    init.headers = { Accept: accept, "Content-Type": "application/x-www-form-urlencoded" };
    init.body = new URLSearchParams({ ...form, csrf_token: token() }).toString();
  }
  const response = await fetch(readable(address), init);
  if (!response.ok) throw new Refused(response.status, /"reason": *"([a-z_]+)"/.exec((await response.text()).slice(0, 500))?.[1]);
  // Reddit sends a visitor it does not trust to another page with status 200.
  if (new URL(response.url).pathname.startsWith("/login")) throw new Refused(401);
  return response.text();
}

/** One answer asked for before anybody needed it. It is used once, and only while it is new. */
let ready: { current: () => boolean; path: string; at: number; text: Promise<string | null> } | null = null;
const READY_MS = 60_000;

/** Asks for a page now, so that the first read of it does not have to wait for everything that comes before. */
export function ahead(address: string, current: () => boolean) {
  const text = request(address, AbortSignal.timeout(20_000), PARTIAL).catch(() => null);
  ready = { current, path: readable(address), at: Date.now(), text };
}

async function early(address: string): Promise<string | null> {
  const found = ready;
  if (found?.path !== readable(address)) return null;
  ready = null;
  if (!found.current() || Date.now() - found.at >= READY_MS) return null;
  const text = await found.text;
  return found.current() ? text : null;
}

export const html = async (address: string, signal: AbortSignal, form?: Record<string, string>): Promise<Document> =>
  new DOMParser().parseFromString((form ? null : await early(address)) ?? await request(address, signal, PARTIAL, form), "text/html");

/** No session, prefetch, form or redirect while a public page lacks an account marker. */
export async function publicHtml(address: string, signal: AbortSignal): Promise<Document> {
  const path = readable(address);
  if (!/^\/svc\/shreddit\/(?:feeds\/news-feed|(?:r\/[a-z0-9_]+\/)?search\/|community-more-posts\/[a-z]+\/?|partial-feed-post\/t3_[a-z0-9]+|comments\/r\/[a-z0-9_-]+\/t3_[a-z0-9]+(?:\/t1_[a-z0-9]+)?)(?:\?|$)/i.test(path))
    throw new Error("Expected a public feed or discussion");
  const body = await request(path, signal, PARTIAL, undefined, true);
  return new DOMParser().parseFromString(body, "text/html");
}

export const json = async (address: string, signal: AbortSignal): Promise<any> =>
  JSON.parse(await request(address, signal, "application/json"));

/** The page's own form token. It stays inside the page. */
export const token = (): string => /(?:^|; )csrf_token=([^;]*)/.exec(document.cookie)?.[1] ?? "";
