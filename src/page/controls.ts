import type { Ready } from "./area.ts";
import { all as every, attr, deep, inside, until, unwrap, wait, words } from "./dom.ts";
import { html } from "./transport.ts";

/** Why a control could not be prepared, in a word the applet knows. */
export class Unready extends Error {
  constructor(readonly reason: "missing" | "refused" | "slow" | "unclear" | "mixed") { super(`The control is ${reason}`); }
}

const HOST = "mk-stage";

/** The questions Reddit has open now. Reddit moves an open question to the end of the document. */
const cards = () => [...document.querySelectorAll<HTMLElement>("rpl-modal-card")].filter(card => card.offsetHeight > 0);

/** Takes the last prepared part off the page, with any question it left open. */
export function clear() {
  for (const card of cards()) card.querySelector<HTMLElement>('[aria-label^="Close"]')?.click();
  document.getElementById(HOST)?.remove();
}

/**
 * Puts a part Reddit serves for its own pages into the loaded page. Reddit's code finds it there and brings its
 * buttons to life, so a post can be voted on without opening a page for it.
 */
export function put(root: Document, ...selectors: string[]): HTMLElement {
  clear();
  const host = document.createElement("div");
  host.id = HOST;
  host.style.cssText = "position:fixed;inset:0;overflow:auto;background:#fff;z-index:2147483000";
  const nodes = selectors.length ? [...root.querySelectorAll(selectors.join(","))].filter((node, _, all) => !all.some(other => other !== node && other.contains(node))) : [...root.body.childNodes];
  host.append(...nodes.map(node => document.importNode(node, true)));
  unwrap(host);
  // Reddit's buttons ask the element around the page whether anyone is signed in.
  (document.querySelector("shreddit-app") ?? document.body).append(host);
  return host;
}

export const bring = async (address: string, signal: AbortSignal, ...selectors: string[]) => put(await html(address, signal), ...selectors);

/** Waits for something to appear and says so plainly when it does not. */
export async function need<T>(find: () => T | null | undefined | false, signal: AbortSignal, ms = 8000): Promise<T> {
  const found = await until(find, signal, ms);
  if (!found) throw new Unready("slow");
  return found;
}

/** Everything a person can choose in the open menu. */
function choices(): HTMLElement[] {
  const found: HTMLElement[] = [];
  const walk = (root: ParentNode) => {
    for (const node of root.querySelectorAll<HTMLElement>("*")) {
      if ((/^menuitem/.test(attr(node, "role")) || node.matches("faceplate-menu li")) && node.offsetHeight > 0) found.push(node);
      if (node.shadowRoot) walk(node.shadowRoot);
    }
  };
  walk(document.body);
  return found;
}

const shown = (one: HTMLElement) => one.isConnected && one.offsetHeight > 0;

/** The names a thing on Reddit goes by: an ID, the path of a custom feed, or the name of a community or a person. */
const KINDS = [/^(t\d)_[a-z0-9]+$/, /^\/user\/[\w-]+\/m\/\w+\/?$/, /^r\/[\w-]+$/i, /^u\/[\w-]+$/i];
const kind = (name: string) => { const at = KINDS.findIndex(one => one.test(name)); return at === 0 ? name.slice(0, 2) : String(at); };
/** What stands above a thing, or where it came from, is named beside it and is another thing. */
const OTHER = /parent|cross|source/i;

/** The names of these [kinds] that one element carries, in its attributes and in the fields its own code gave it. */
function claims(node: Element, kinds: Set<string>): string[] {
  const own = node as unknown as Record<string, unknown>;
  const fields = [...Object.keys(node), ...((node.constructor as { elementProperties?: Map<string, unknown> }).elementProperties?.keys() ?? [])];
  const said = [...[...node.attributes].map(one => [one.name, one.value] as const), ...fields.map(name => [String(name), own[String(name)]] as const)];
  return said.flatMap(([name, value]) => typeof value === "string" && !OTHER.test(name) && kinds.has(kind(value)) ? [value.replace(/\/$/, "").toLowerCase()] : []);
}

/**
 * Whether [part] belongs to what goes by these [ids]. The closest element around it that names anything of the same
 * kind decides, and everything it names has to be that. Null when nothing around it names anything.
 */
function owned(part: Element, ids: string[]): boolean | null {
  const wanted = new Set(ids.map(id => id.replace(/\/$/, "").toLowerCase()));
  const kinds = new Set(ids.map(kind));
  kinds.delete("-1");
  for (let at: Node | null = part; at; at = at.parentNode ?? (at as ShadowRoot).host ?? null) {
    if (!(at instanceof Element)) continue;
    if (at.id === HOST || at.localName === "shreddit-app" || at === document.body) return null;
    const said = claims(at, kinds);
    if (said.length) return said.every(one => wanted.has(one));
  }
  return null;
}
/** A part that names nothing belongs to nobody known. */
export const names = (part: Element, ...ids: string[]) => owned(part, ids) === true;

/**
 * The control for these [ids] in a part that Reddit was asked for by exactly that name. It is the one that names them,
 * or the only one there when it names nothing. One that names something else is never taken.
 */
export function mine<T extends Element>(found: T[], ...ids: string[]): T | null {
  if (!found.length) return null;
  const own = found.find(one => names(one, ...ids)) ?? (found.length === 1 && owned(found[0]!, ids) === null ? found[0]! : null);
  if (!own) throw new Unready("unclear");
  return own;
}

/** What the last opener showed, and the parts of the page it came from. */
let last: { shows: HTMLElement[]; homes: Element[] } = { shows: [], homes: [] };

/** The part of the page that draws an opener and what it opens. The element around the whole page tells nothing. */
function home(opener: HTMLElement): Element | null {
  if (opener.localName.includes("-")) return opener;
  const outer = (opener.getRootNode() as ShadowRoot).host;
  if (outer) return outer;
  const named = opener.closest("[post-id], [comment-id], [thingid]");
  if (named) return named;
  for (let at = opener.parentElement; at && at.localName !== "shreddit-app"; at = at.parentElement) if (at.localName.includes("-")) return at;
  return null;
}

/**
 * Presses an opener until its menu or question is there, and gives a look at what it holds now. Only what belongs to
 * this opener counts: it stands in the same part of the page, the opener names it, or it is a question that Reddit
 * took out of that part to put it at the end of the page. Anything else could belong to another post, so it stops
 * the press, also when it is the first thing to open.
 */
async function open(opener: HTMLElement, press: () => void, all: () => HTMLElement[], signal: AbortSignal, times: number, ms: number): Promise<() => HTMLElement[]> {
  // An item of the open menu may ask its own question. It belongs to what opened that menu.
  const child = last.shows.some(one => shown(one) && inside(opener, one));
  if (!child) {
    await until(() => !last.shows.some(shown), signal, 1500);
    if (last.shows.some(shown)) throw new Unready("mixed");
  }
  const own = home(opener);
  const homes = [...child ? last.homes : [], ...own ? [own] : []];
  const moved = new Set<Node>();
  for (const part of homes) for (const card of [...part.querySelectorAll("rpl-modal-card"), ...part.shadowRoot ? every(part.shadowRoot, "rpl-modal-card") : []]) moved.add(card);
  const left = (records: MutationRecord[]) => {
    for (const record of records) for (const node of record.removedNodes) if (node instanceof Element) for (const one of [node, ...node.querySelectorAll("rpl-modal-card")]) if (one.localName === "rpl-modal-card") moved.add(one);
  };
  const watch = new MutationObserver(left);
  for (const part of homes) for (const root of [part, part.shadowRoot]) if (root) watch.observe(root, { childList: true, subtree: true });
  // An opener that names its popup means that one and no other in the same part.
  const owns = (one: HTMLElement) => { const panel = popup(opener); return moved.has(one) || (panel ? inside(one, panel) : homes.some(part => inside(one, part))); };
  // Some pages always show a menu. It was there before, so it is not the answer.
  const old = new Set(all());
  const opened = () => {
    left(watch.takeRecords());
    const now = all().filter(one => !old.has(one));
    if (!now.every(owns)) throw new Unready("mixed");
    return now;
  };
  try {
    for (let pass = 0; pass < times && !signal.aborted; pass++) {
      press();
      if (!await until(() => opened().length, signal, ms)) continue;
      last = { shows: opened(), homes };
      return () => last.shows = opened();
    }
  } finally { watch.disconnect(); }
  throw new Unready("mixed");
}

/** The popup that [opener] names as its own, when it is there. */
function popup(opener: HTMLElement): Element | null {
  const named = attr(opener, "aria-controls");
  return named ? (opener.getRootNode() as Document | ShadowRoot).getElementById(named) ?? document.getElementById(named) : null;
}

/** Whether the open menu can only be [opener]'s: no other opener stands in the same part, or this one says that it is the open one. */
function sole(opener: HTMLElement, items: HTMLElement[]): boolean {
  const own = home(opener);
  if (!own || own === opener || popup(opener)) return true;
  const rivals = every<HTMLElement>(own, "[aria-haspopup], [aria-expanded]").concat(own.shadowRoot ? every<HTMLElement>(own.shadowRoot, "[aria-haspopup], [aria-expanded]") : [])
    .filter(one => one !== opener && !items.some(item => inside(one, item)));
  return !rivals.length || attr(opener, "aria-expanded") === "true" && !rivals.some(one => attr(one, "aria-expanded") === "true");
}

/** The one question [opener] asks, and whether it is still the only one open. */
export async function question(opener: HTMLElement, press: () => void, signal: AbortSignal, times = 1, ms = 8000): Promise<{ card: HTMLElement; holds: () => boolean }> {
  const asked = await open(opener, press, cards, signal, times, ms);
  const [card, more] = asked();
  if (!card || more) throw new Unready("mixed");
  return { card, holds: () => sure(() => { const now = asked(); return now.length === 1 && now[0] === card; }) };
}

/** A look at the page right before a press. When it cannot be made, the press is not made either. */
function sure(look: () => boolean): boolean { try { return look(); } catch { return false; } }

/**
 * Opens the menu of what goes by these [ids] and finds one of its items by its words. An opener that does not name
 * them opens nothing. The item [holds] while the opener, its menu and the item are still the same.
 */
export async function choose(trigger: () => HTMLElement | null, label: RegExp, ids: string[], signal: AbortSignal): Promise<{ item: HTMLElement; holds: () => boolean }> {
  const button = await need(trigger, signal);
  if (!names(button, ...ids)) throw new Unready("unclear");
  // The button is drawn a moment before it listens.
  const items = await open(button, () => button.click(), choices, signal, 5, 1200);
  const fits = () => items().filter(item => label.test(words(item)));
  if (!await until(() => fits().length, signal, 1200)) throw new Unready("missing");
  // An entry can hold a second one with the same words, which is still one entry.
  const found = fits().filter((item, _, every) => !every.some(other => other !== item && inside(item, other)));
  if (found.length !== 1) throw new Unready("mixed");
  const item = found[0]!;
  if (button.hasAttribute("aria-expanded")) await until(() => attr(button, "aria-expanded") === "true", signal, 600);
  const holds = () => sure(() => { const now = items(); return button.isConnected && names(button, ...ids) && now.includes(item) && sole(button, now); });
  if (!holds()) throw new Unready("mixed");
  // Some items listen on the element inside them.
  return { item: item.localName === "li" ? item.querySelector<HTMLElement>("div") ?? item : item, holds };
}

/** Whether a control says "true" or "false" in the attribute [name]. Anything else is not an answer, and stops the press. */
export function told(control: Element, name: string): boolean {
  const said = attr(control, name);
  if (said !== "true" && said !== "false") throw new Unready("unclear");
  return said === "true";
}

/** A switch as it has to be pressed for [value], or nothing to press. It is looked at once more right before the press. */
export const flip = (control: HTMLElement, name: string, value: boolean): Pick<Ready, "target" | "holds"> =>
  told(control, name) === value ? { target: null } : { target: control, holds: () => control.isConnected && attr(control, name) === String(!value) };

/**
 * An item that turns something on or off, for the wish [value]. A menu words its item by what a press will do, so
 * "Remove from saved" means saved now. Words that say neither are never guessed.
 */
export function toggle({ item, holds }: { item: HTMLElement; holds: () => boolean }, value: unknown): Pick<Ready, "target" | "holds"> {
  const said = words(item);
  const undoes = /^(remove|un|stop|turn off|disable|don.t)|\bnot\b/i.test(said);
  if (typeof value !== "boolean" || !undoes && !/^(add|save|hide|follow|favorite|mark|mute|turn on|enable|get|receive|send|start)/i.test(said)) throw new Unready("unclear");
  return undoes === value ? { target: null } : { target: item, holds: () => holds() && words(item) === said };
}

/** Waits for Reddit's comment editor to open and gives its text field and its Send button. */
export async function editor(root: ParentNode, signal: AbortSignal): Promise<{ field: HTMLElement; target: HTMLElement }> {
  let asked = Date.now() - 700;
  const field = await need(() => {
    const open = deep<HTMLElement>(root, "[contenteditable]");
    if (open?.offsetHeight) return open;
    const closed = root.querySelector<HTMLElement>("faceplate-textarea-input");
    // Asking again too soon closes the editor that is just opening.
    if (closed && Date.now() - asked > 1500) {
      asked = Date.now();
      closed.dispatchEvent(new FocusEvent("focusin", { bubbles: true, composed: true }));
      closed.focus();
    }
    return null;
  }, signal, 12_000);
  const target = await need(() => deep<HTMLElement>(root, "#comment-composer-submit-button"), signal);
  await wait(300);
  return { field, target };
}

/**
 * Makes Reddit's editor ready to be typed into. What stands in it goes: the old words of an edit, or a draft that
 * Reddit kept. Reddit's sheet about its own app takes the cursor away for as long as it is open, so it is answered
 * with its own Continue button, and the cursor has to stay before anything is typed.
 */
export async function empty(field: HTMLElement) {
  const active = () => (field.getRootNode() as Document | ShadowRoot).activeElement === field;
  for (let pass = 0; pass < 20; pass++) {
    document.querySelector<HTMLElement>('#xpromo-bottom-sheet button[title="Continue"], [id^="xpromo"] [data-testid="secondary-button"]')?.click();
    field.focus({ preventScroll: true });
    document.getSelection()?.selectAllChildren(field);
    // The editor learns of the selection from an event that comes a moment later.
    await wait(80);
    if (!active()) continue;
    if (!field.textContent) return;
    // Its large editor puts back what is taken out behind its back, so it is asked first. The small one leaves this
    // to the browser.
    const asked = new InputEvent("beforeinput", { inputType: "deleteContentBackward", bubbles: true, cancelable: true, composed: true });
    if (field.dispatchEvent(asked)) document.execCommand("delete");
    await wait(60);
  }
  throw new Unready("slow");
}

/** Opens one of Reddit's own questions and gives the button that answers it, once the question [shows] what it is about. */
export async function confirm(address: string, tag: string, ask: (modal: HTMLElement & Record<string, any>) => void, shows: (modal: HTMLElement, card: HTMLElement) => boolean, button: (all: HTMLElement[]) => HTMLElement | undefined, signal: AbortSignal): Promise<{ target: HTMLElement; holds: () => boolean }> {
  const host = await bring(address, signal);
  const modal = await need(() => {
    const found = host.querySelector<HTMLElement>(tag);
    return found && customElements.get(tag) && found.shadowRoot?.childElementCount ? found : null;
  }, signal);
  await wait(200);
  const { card, holds } = await question(modal, () => ask(modal), signal);
  const target = await need(() => button([...card.querySelectorAll<HTMLElement>("button")]), signal);
  if (!shows(modal, card)) throw new Unready("unclear");
  return { target, holds: () => holds() && inside(target, card) && shows(modal, card) };
}
