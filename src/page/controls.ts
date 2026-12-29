import { until, unwrap } from "./dom.ts";
import { html } from "./transport.ts";

/** Why a control could not be prepared, in a word the applet knows. */
export class Unready extends Error {
  constructor(readonly reason: "missing" | "slow" | "unclear") { super(`The control is ${reason}`); }
}

/** Finds the part around something that was brought here. */
export const STAGE = "[data-mk-stage]";
/** The part that is being prepared. One at a time, but one that was pressed can still wait beside it. */
let stage: HTMLElement | null = null;

/** Takes the part being prepared off the page. */
export function clear() {
  stage?.remove();
  stage = null;
}

/** Leaves the part where it is, so that its own request is not cut off, and tells how to take it away later. */
export function leave(): () => void {
  const pressed = stage;
  stage = null;
  return () => pressed?.remove();
}

/**
 * Puts a part Reddit serves for its own pages into the loaded page. Reddit's code finds it there and brings its
 * buttons to life, so a post can be voted on without opening a page for it.
 */
export async function bring(address: string, signal: AbortSignal): Promise<HTMLElement> {
  const root = await html(address, signal);
  clear();
  const host = document.createElement("div");
  host.setAttribute("data-mk-stage", "");
  host.style.cssText = "position:fixed;inset:0;overflow:auto;background:#fff;z-index:2147483000";
  host.append(...[...root.body.childNodes].map(node => document.importNode(node, true)));
  unwrap(host);
  // Reddit's buttons ask the element around the page whether anyone is signed in.
  (document.querySelector("shreddit-app") ?? document.body).append(host);
  stage = host;
  return host;
}

/** Waits for something to appear and says so plainly when it does not. */
export async function need<T>(find: () => T | null | undefined | false, signal: AbortSignal, ms = 8000): Promise<T> {
  const found = await until(find, signal, ms);
  if (!found) throw new Unready("slow");
  return found;
}
