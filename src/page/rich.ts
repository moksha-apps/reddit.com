import { attr, link, sized, words } from "./dom.ts";

/** Text with its marks: [text, marks, link]. Marks add up from `Mark`. */
export type Span = [string, number?, string?];
/** A paragraph, heading, list line, quote, code, table, picture or rule. */
export interface Block { t: string; d?: number; n?: number; x?: Span[]; s?: string; u?: string; w?: number; h?: number; r?: Span[][][] }

export const Mark = { BOLD: 1, ITALIC: 2, CODE: 4, STRIKE: 8, SPOILER: 16, RAISED: 32 } as const;
const MARKS: Record<string, number> = { strong: 1, b: 1, em: 2, i: 2, code: 4, del: 8, s: 8, strike: 8, "shreddit-spoiler": 16, sup: 32 };
const BLOCKS = new Set(["p", "h1", "h2", "h3", "h4", "h5", "h6", "ul", "ol", "li", "blockquote", "pre", "table", "hr", "figure", "div", "img", "shreddit-player", "article", "section"]);
/** Together a body stays under what one record may hold, in bytes. */
const BODY_MAX = 36_000;
const encoder = new TextEncoder();
/** The size of a value as it travels, which is in UTF-8. */
export const bytes = (value: unknown): number => encoder.encode(JSON.stringify(value)).length;

function add(spans: Span[], text: string, marks: number, to: string) {
  if (!text) return;
  const last = spans[spans.length - 1];
  if (last && (last[1] ?? 0) === marks && (last[2] ?? "") === to) { last[0] += text; return; }
  spans.push(to ? [text, marks, to] : marks ? [text, marks] : [text]);
}

function inline(node: Node, spans: Span[], marks = 0, to = "", blocks?: Block[]) {
  if (node.nodeType === 3) { add(spans, (node.nodeValue ?? "").replace(/[\t\n\r ]+/g, " "), marks, to); return; }
  if (!(node instanceof Element)) return;
  const tag = node.localName;
  if (tag === "br") { add(spans, "\n", marks, to); return; }
  if (tag === "img" || tag === "shreddit-player" || tag === "figure") {
    const picture = blocks && media(node);
    if (picture) blocks.push(picture); else if (attr(node, "alt")) add(spans, attr(node, "alt"), marks, to);
    return;
  }
  if (/^(script|style|template|svg|button)$/.test(tag)) return;
  const next = marks | (MARKS[tag] ?? 0);
  const address = tag === "a" ? link(attr(node, "href")) : to;
  for (const child of node.childNodes) inline(child, spans, next, address, blocks);
}

function media(node: Element): Block | null {
  const image = node.localName === "img" ? node : node.querySelector("img");
  const player = node.localName === "shreddit-player" ? node : node.querySelector("shreddit-player, shreddit-player-2");
  const caption = words(node.querySelector("figcaption"));
  if (player) return { t: "film", u: link(attr(player, "src")), s: link(attr(player, "poster")), x: caption ? [[caption]] : [] };
  const url = sized(image, 960);
  // Small pictures inside a line are custom emoji. Their name is enough.
  if (!image || !/^https:\/\/(i|preview|external-preview)\.redd\.it\//.test(url)) return null;
  return { t: "img", u: url, w: Number(attr(image, "width")) || 0, h: Number(attr(image, "height")) || 0, x: caption ? [[caption]] : [] };
}

function tidy(spans: Span[]): Span[] {
  const first = spans[0], last = spans[spans.length - 1];
  if (first) first[0] = first[0].replace(/^[ \n]+/, "");
  if (last) last[0] = last[0].replace(/[ \n]+$/, "");
  return spans.filter(span => span[0] !== "");
}

function walk(root: Element, out: Block[], depth: number, quoted: number) {
  let spans: Span[] = [];
  const kind = quoted ? "quote" : "p";
  const flush = () => { const x = tidy(spans); if (x.length) out.push(quoted ? { t: kind, d: quoted, x } : { t: kind, x }); spans = []; };
  for (const node of root.childNodes) {
    const tag = node instanceof Element ? node.localName : "";
    if (!BLOCKS.has(tag)) { inline(node, spans, 0, "", out); continue; }
    flush();
    const element = node as Element;
    if (tag === "hr") out.push({ t: "hr" });
    else if (tag === "pre") out.push({ t: "code", x: [[(element.textContent ?? "").replace(/\n$/, "")]] });
    else if (/^h\d$/.test(tag)) { inline(element, spans); const x = tidy(spans); if (x.length) out.push({ t: "h", d: Number(tag[1]), x }); spans = []; }
    else if (tag === "table") out.push(table(element));
    else if (tag === "ul" || tag === "ol") list(element, out, depth, tag === "ol", quoted);
    else if (tag === "blockquote") walk(element, out, depth, quoted + 1);
    else if (tag === "img" || tag === "figure" || tag === "shreddit-player") { const picture = media(element); if (picture) out.push(picture); }
    else if (tag === "p") { const seen = out.length; inline(element, spans, 0, "", out); if (out.length > seen) { const x = tidy(spans); if (x.length) out.splice(seen, 0, { t: kind, x }); spans = []; } else flush(); }
    else walk(element, out, depth, quoted);
  }
  flush();
}

function list(root: Element, out: Block[], depth: number, ordered: boolean, quoted: number) {
  let count = Number(attr(root, "start")) || 1;
  for (const item of root.children) {
    if (item.localName !== "li") continue;
    const inner: Block[] = [];
    walk(item, inner, depth + 1, 0);
    const first = inner[0];
    if (first && first.t === "p") inner.shift();
    out.push({ t: "li", d: depth, ...(ordered ? { n: count } : {}), x: first?.t === "p" ? first.x ?? [] : [], ...(quoted ? { w: quoted } : {}) });
    // Whatever else the line holds stays under it, one step further in.
    out.push(...inner);
    count++;
  }
}

function table(root: Element): Block {
  const rows = [...root.querySelectorAll("tr")].slice(0, 60).map(row => [...row.children].slice(0, 12).map(cell => { const spans: Span[] = []; inline(cell, spans); return tidy(spans); }));
  return { t: "table", n: root.querySelector("thead") ? 1 : 0, r: rows };
}

/** The start of a block that alone is more than a body may hold. A character takes at most three bytes. */
function start(block: Block | undefined): Block[] {
  if (!block?.x) return [];
  let left = Math.floor(BODY_MAX / 3) - 1_000;
  return [{ ...block, x: block.x.slice(0, 200).map(([text, ...rest]): Span => { const kept = text.slice(0, left); left -= kept.length; return [kept, ...rest]; }).filter(span => span[0]) }];
}

/** A body as blocks. The second value says that some of it did not fit. */
export function rich(root: Element | null | undefined): { body: Block[]; cut: boolean } {
  if (!root) return { body: [], cut: false };
  const out: Block[] = [];
  walk(root, out, 0, 0);
  let size = 0;
  for (let index = 0; index < out.length; index++) {
    size += bytes(out[index]) + 1;
    if (size > BODY_MAX) return { body: index ? out.slice(0, index) : start(out[0]), cut: true };
  }
  return { body: out, cut: false };
}

/** The words of an element with every hidden part covered, because a card has nothing to tap. */
function shown(node: Element): string {
  if (!node.querySelector("shreddit-spoiler")) return words(node);
  const copy = node.cloneNode(true) as Element;
  for (const hidden of copy.querySelectorAll("shreddit-spoiler")) hidden.replaceWith("▇▇▇");
  return words(copy);
}

/** The first words of a body, for a card. */
export const excerpt = (root: Element | null | undefined, length = 420): string => {
  if (!root) return "";
  const parts: string[] = [];
  for (const node of root.querySelectorAll("p, li, h1, h2, h3, pre")) {
    if (node.parentElement?.closest("li, pre") && root.contains(node.parentElement)) continue;
    parts.push(shown(node));
    if (parts.join("\n").length > length) break;
  }
  const text = parts.filter(Boolean).join("\n") || shown(root);
  return text.length > length ? text.slice(0, length).replace(/[\s.,;:…]+$/, "") + "…" : text;
};
