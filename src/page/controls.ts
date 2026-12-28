import type { Ready } from "./area.ts";
import { attr, deep, until, unwrap, wait, words } from "./dom.ts";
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
const inside = (node: Node, outer: Node): boolean => {
  for (let at: Node | null = node; at; at = at.parentNode ?? (at as ShadowRoot).host ?? null) if (at === outer) return true;
  return false;
};

/**
 * Whether what opened surely belongs to [opener]. Each prepared part gets a box of its own and takes the last one
 * away, so nothing older can appear in it. Elsewhere it has to be in the same component, or named by the opener.
 */
function owns(opener: HTMLElement, one: HTMLElement): boolean {
  const box = document.getElementById(HOST);
  if (box && inside(opener, box) && inside(one, box)) return true;
  const home = (opener.getRootNode() as ShadowRoot).host;
  const named = attr(opener, "aria-controls");
  return !!home && inside(one, home) || !!named && !!one.closest(`#${CSS.escape(named)}`);
}

/** What the last opener showed, and whether an opener may still show something nobody waits for anymore. */
let last: HTMLElement[] = [];
let owed = false;

/**
 * Presses an opener until its menu or question is there, and gives a look at what it holds now. A late one of an
 * earlier opener would look the same, so when it cannot be told whose it is, this stops. The page is loaded again
 * then, which is the only way to be rid of a menu that is still on its way.
 */
async function open(opener: HTMLElement, press: () => void, all: () => HTMLElement[], signal: AbortSignal, times: number, ms: number): Promise<() => HTMLElement[]> {
  await until(() => !last.some(shown), signal, 1500);
  if (last.some(shown)) throw new Unready("mixed");
  // Some pages always show a menu. It was there before, so it is not the answer.
  const old = new Set(all());
  const opened = () => all().filter(one => !old.has(one));
  const doubtful = owed;
  owed = true;
  for (let pass = 0; pass < times && !signal.aborted; pass++) {
    press();
    if (!await until(() => opened().length, signal, ms)) continue;
    last = opened();
    const own = last.every(one => owns(opener, one));
    if (!own && doubtful) break;
    owed = doubtful || !own && pass > 0;
    return () => {
      const now = opened();
      if (own && !now.every(one => owns(opener, one))) throw new Unready("mixed");
      return last = now;
    };
  }
  throw new Unready("mixed");
}

/** The one question [opener] asks. */
export async function question(opener: HTMLElement, press: () => void, signal: AbortSignal, times = 1, ms = 8000): Promise<HTMLElement> {
  const asked = (await open(opener, press, cards, signal, times, ms))();
  if (asked.length !== 1) throw new Unready("mixed");
  return asked[0]!;
}

/** Opens a menu and finds one of its items by its words. */
export async function choose(trigger: () => HTMLElement | null, label: RegExp, signal: AbortSignal): Promise<HTMLElement> {
  const button = await need(trigger, signal);
  // The button is drawn a moment before it listens.
  const items = await open(button, () => button.click(), choices, signal, 5, 1200);
  const fits = () => items().filter(item => label.test(words(item)));
  if (!await until(() => fits().length, signal, 1200)) throw new Unready("missing");
  // An entry can hold a second one with the same words, which is still one entry.
  const found = fits().filter((item, _, every) => !every.some(other => other !== item && inside(item, other)));
  if (found.length !== 1) throw new Unready("mixed");
  const item = found[0]!;
  // Some items listen on the element inside them.
  return item.localName === "li" ? item.querySelector<HTMLElement>("div") ?? item : item;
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
export function toggle(item: HTMLElement, value: unknown): Pick<Ready, "target" | "holds"> {
  const said = words(item);
  const undoes = /^(remove|un|stop|turn off|disable|don.t)|\bnot\b/i.test(said);
  if (typeof value !== "boolean" || !undoes && !/^(add|save|hide|follow|favorite|mark|mute|turn on|enable|get|receive|send|start)/i.test(said)) throw new Unready("unclear");
  return undoes === value ? { target: null } : { target: item, holds: () => item.isConnected && words(item) === said };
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

/** Opens one of Reddit's own questions and gives the button that answers it. */
export async function confirm(address: string, tag: string, ask: (modal: HTMLElement & Record<string, any>) => void, button: (all: HTMLElement[]) => HTMLElement | undefined, signal: AbortSignal): Promise<HTMLElement> {
  const host = await bring(address, signal);
  const modal = await need(() => {
    const found = host.querySelector<HTMLElement>(tag);
    return found && customElements.get(tag) && found.shadowRoot?.childElementCount ? found : null;
  }, signal);
  await wait(200);
  const card = await question(modal, () => ask(modal), signal);
  return need(() => button([...card.querySelectorAll<HTMLElement>("button")]), signal);
}
