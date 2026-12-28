import type { Ready } from "./area.ts";
import { attr, deep, until, unwrap, wait, words } from "./dom.ts";
import { html } from "./transport.ts";

/** Why a control could not be prepared, in a word the applet knows. */
export class Unready extends Error {
  constructor(readonly reason: "missing" | "refused" | "slow" | "unclear") { super(`The control is ${reason}`); }
}

const HOST = "mk-stage";

/** The questions Reddit has open now. Reddit moves an open question to the end of the document. */
export const cards = () => [...document.querySelectorAll<HTMLElement>("rpl-modal-card")].filter(card => card.offsetHeight > 0);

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

/** What [all] finds beyond what was open already. A menu or question of the last press can take a moment to go. */
export function fresh(all: () => HTMLElement[]): () => HTMLElement[] {
  let old = new Set(all());
  return () => {
    const now = all();
    old = new Set(now.filter(one => old.has(one)));
    return now.filter(one => !old.has(one));
  };
}

/** Opens a menu and finds one of its items by its words. */
export async function choose(trigger: () => HTMLElement | null, label: RegExp, signal: AbortSignal): Promise<HTMLElement> {
  const button = await need(trigger, signal);
  const opened = fresh(choices);
  const find = () => opened().find(item => label.test(words(item)));
  // The button is drawn a moment before it listens.
  for (let pass = 0; pass < 5; pass++) {
    button.click();
    const found = await until(find, signal, 1200);
    // Some items listen on the element inside them.
    if (found) return found.localName === "li" ? found.querySelector<HTMLElement>("div") ?? found : found;
    if (opened().length) throw new Unready("missing");
    if (signal.aborted) break;
  }
  throw new Unready("slow");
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

/** Opens one of Reddit's own questions and gives the button that answers it. */
export async function confirm(address: string, tag: string, open: (modal: HTMLElement & Record<string, any>) => void, button: (all: HTMLElement[]) => HTMLElement | undefined, signal: AbortSignal): Promise<HTMLElement> {
  const host = await bring(address, signal);
  const modal = await need(() => {
    const found = host.querySelector<HTMLElement>(tag);
    return found && customElements.get(tag) && found.shadowRoot?.childElementCount ? found : null;
  }, signal);
  await wait(200);
  const asked = fresh(cards);
  open(modal);
  return need(() => button(asked().flatMap(card => [...card.querySelectorAll<HTMLElement>("button")])), signal);
}
