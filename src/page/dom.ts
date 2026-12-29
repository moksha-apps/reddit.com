/** Attributes and small conversions every part uses. */
export const attr = (node: Element | null | undefined, name: string): string => node?.getAttribute(name) ?? "";
export const has = (node: Element | null | undefined, name: string): boolean => node?.hasAttribute(name) === true && node.getAttribute(name) !== "false";
export const words = (node: Element | null | undefined): string => (node?.textContent ?? "").trim().replace(/\s+/g, " ");
export const number = (text: string | null | undefined): number => { const value = Number(text); return Number.isFinite(value) ? value : 0; };

/** A number the page may leave out. What it does not say is null, and not zero. */
export const count = (text: string): number | null => /^\d+$/.test(text) ? Number(text) : null;

/** Milliseconds. The website writes both `2026-12-24T10:22:49.714000+0000` and plain ISO dates. */
export function time(text: string): number {
  const value = Date.parse(text.replace(/(\.\d{3})\d+/, "$1").replace(/([+-]\d\d)(\d\d)$/, "$1:$2"));
  return Number.isFinite(value) ? value : 0;
}

/** An address on the page, whole. Script and other addresses that do not open a page become "". */
export function link(address: string | null | undefined): string {
  if (!address) return "";
  try {
    const url = new URL(address, "https://www.reddit.com");
    return /^(https?|mailto):$/.test(url.protocol) ? url.href : "";
  } catch { return ""; }
}

/** The picture of a `srcset` closest above [width], and the widest one when none is large enough. */
export function sized(image: Element | null | undefined, width: number): string {
  if (!image) return "";
  const set = attr(image, "srcset") || attr(image, "data-lazy-srcset");
  const choices = set.split(/,\s+/).map(part => /^(\S+)\s+(\d+)w$/.exec(part.trim())).filter(found => found !== null)
    .map(found => ({ url: found[1]!, width: Number(found[2]) })).sort((a, b) => a.width - b.width);
  const chosen = choices.find(choice => choice.width >= width) ?? choices[choices.length - 1];
  return link(chosen?.url || attr(image, "src") || attr(image, "data-lazy-src"));
}

export const pause = (): Promise<void> => new Promise(done => setTimeout(done, 0));
export const wait = (ms: number): Promise<void> => new Promise(done => setTimeout(done, ms));

/** Asks again every 40 ms until there is an answer. */
export async function until<T>(find: () => T | null | undefined | false, signal: AbortSignal, ms = 8000): Promise<T | null> {
  const end = Date.now() + ms;
  while (!signal.aborted && Date.now() < end) {
    const found = find();
    if (found) return found;
    await wait(40);
  }
  return null;
}

/** Looks through open shadow roots too. */
export function deep<T extends Element = HTMLElement>(root: ParentNode, selector: string): T | null {
  const direct = root.querySelector<T>(selector);
  if (direct) return direct;
  for (const node of root.querySelectorAll("*")) {
    const found = node.shadowRoot && deep<T>(node.shadowRoot, selector);
    if (found) return found;
  }
  return null;
}

/** The same, beginning with the element's own shadow root. */
export const within = <T extends Element = HTMLElement>(node: Element, selector: string): T | null =>
  (node.shadowRoot && deep<T>(node.shadowRoot, selector)) ?? deep<T>(node, selector);

/** Every match, through open shadow roots. */
export function all<T extends Element = HTMLElement>(root: ParentNode, selector: string): T[] {
  const found: T[] = [];
  for (const node of root.querySelectorAll<T>("*")) {
    if (node.matches(selector)) found.push(node);
    if (node.shadowRoot) found.push(...all<T>(node.shadowRoot, selector));
  }
  return found;
}

/** Whether [node] stands in [outer], also through shadow roots. */
export function inside(node: Node, outer: Node): boolean {
  for (let at: Node | null = node; at; at = at.parentNode ?? (at as ShadowRoot).host ?? null) if (at === outer) return true;
  return false;
}

/** Reddit wraps parts it draws late in a template. This puts their content in place. */
export function unwrap(root: ParentNode) {
  for (let pass = 0; pass < 5; pass++) {
    const found = root.querySelectorAll<HTMLTemplateElement>("ac-render-template > template, rpl-dialog > template:not([shadowrootmode])");
    if (!found.length) return;
    for (const template of found) (template.parentElement!.localName === "rpl-dialog" ? template : template.parentElement!).replaceWith(template.content);
  }
}
