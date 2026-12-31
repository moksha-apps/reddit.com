import { attr, has, words } from "./dom.ts";

/** Whether a post may be kept on the phone, and in one word why not. "unclear" is for all that proves neither. */
export type Verdict = { take: "yes"; spoiler: boolean } | { take: "left" | "unclear"; why: string };

const left = (why: string): Verdict => ({ take: "left", why });
const unclear = (why: string): Verdict => ({ take: "unclear", why });

/** The elements that Reddit puts where posts would be. The last two are plain ones, known by how their names begin. */
const GATES = "community-status-page, xpromo-nsfw-blocking-container, shreddit-forbidden, " +
  '[id*="nsfw-blocking"]:not(button, a, input, label), [data-testid^="private-community"]:not(button, a, input, label)';
/** An element of Reddit's own that is named after a limit. One whose name also says that it stands in the way is a gate. */
const LIMIT = /quarantin|nsfw|over-?18|adult|forbidden|banned|age-(gate|verif|confirm)|(private|restricted|premium|gold)-(community|subreddit|only)|community-status/;
const GATE = /(gate|page|container|interstitial|blocking|blocker|forbidden|wall)$/;

/** Who may see a community, as an attribute says it. Only these two let everybody in. */
const COMMUNITY = /^(subreddit|community)-(type|access|access-type|visibility)$/;
const OPEN = /^(public|user)$/;
const SHUT = /^(private|restricted|gold_only|gold_restricted|employees_only|archived|premium_only|banned|quarantined?)$/;

/** The marks of a post by what they are about. Each is an attribute that is empty, or says yes or no. */
const MARKS: [string, RegExp][] = [
  ["adult", /^((is|post|subreddit|community)-)*(nsfw|over-?18|adult)$/],
  ["limited", /^((is|post|subreddit|community)-)*(quarantined?|private|restricted|banned)$/],
  ["removed", /^((is|post|author)-)*(removed|deleted|spam)$/],
  ["ad", /^(is-)?promoted$/],
  ["spoiler", /^((is|has|post)-)*spoiler$/],
];
/** A name that speaks of a limit or a removal without being one of those marks. */
const NEARLY = /quarantin|nsfw|over-?18|adult|private|restricted|banned|removed|deleted|spam|spoiler|promoted/;

/** What a mark says, or null for a value that was never seen. */
function said(name: string, value: string): boolean | null {
  const word = value.trim().toLowerCase();
  return /^(|true|1|yes)$/.test(word) || word === name ? true : /^(false|0|no)$/.test(word) ? false : null;
}

/** What the marks about one thing say together: null when they contradict each other or one can't be read. */
function agreed(node: Element, names: RegExp): boolean | null {
  const all = [...node.attributes].filter(one => names.test(one.name)).map(one => said(one.name, one.value));
  return all.includes(null) || new Set(all).size > 1 ? null : all[0] ?? false;
}

const gone = (text: string) => /^\[\s*(deleted|removed)\b[^\]]*\]$/i.test(text.trim());

/**
 * Decides about the post [id] in an answer that Reddit gave to somebody without an account. It reads the structure only:
 * elements by their names and marks by their values, and never what people wrote, except the words that stand in the place
 * of something deleted. A mark that is absent means no, as everywhere in this reader, but only on a [whole] post. For
 * ordinary link posts that was seen in Reddit's own answers, which carry an empty verdict and no mark at all. For other
 * kinds, and for posts that are marked or removed, it was not. A limit leaves a post out, and so does everything that
 * contradicts itself or was never seen.
 */
export function eligible(root: Document, id: string, whole: (node: Element) => boolean): Verdict {
  if (root.querySelector(GATES)) return left("gate");
  const own = [...root.querySelectorAll("*")];
  const parts = own.filter(node => node.localName.includes("-") && LIMIT.test(node.localName));
  if (parts.some(node => GATE.test(node.localName))) return left("gate");
  if (parts.length) return unclear("part");

  const all = root.querySelectorAll("shreddit-post");
  const node = [...all].find(one => attr(one, "id") === id);
  if (!node) return unclear("shape");
  if (node.closest("shreddit-ad-post")) return left("ad");
  // A post inside or beside it is one that nobody checked.
  if (attr(node, "post-type") === "crosspost" || node.querySelector("shreddit-post")) return left("crosspost");
  if (all.length > 1) return left("second");

  const access = new Set(own.flatMap(one => [...one.attributes]).filter(one => COMMUNITY.test(one.name)).map(one => one.value.trim().toLowerCase()));
  if (access.size > 1) return unclear("conflict");
  for (const word of access) if (!OPEN.test(word)) return SHUT.test(word) ? left("community") : unclear("community");

  const marks = new Map(MARKS.map(([why, names]) => [why, agreed(node, names)]));
  for (const [why, mark] of marks) if (mark && why !== "spoiler") return left(why);
  if ([...marks.values()].includes(null)) return unclear("conflict");
  if ([...node.attributes].some(({ name, value }) => NEARLY.test(name) && !MARKS.some(([, names]) => names.test(name)) && said(name, value) !== false)) return unclear("mark");

  const state = [attr(node, "item-state"), attr(node, "moderation-verdict")].map(word => word.trim().toLowerCase()).filter(Boolean);
  if (state.some(word => /remov|delet|spam|filter|reject/.test(word))) return left("removed");
  if (state.some(word => !/^(unmoderated|approved|mod_approved|admin_approved|none)$/.test(word))) return unclear("state");
  const banner = node.querySelector('[slot="post-removed-banner"]');
  if (words(banner) || [attr(node, "author"), attr(node, "post-title"), words(node.querySelector('[slot="text-body"]'))].some(gone)) return left("removed");
  if (banner) return unclear("state");

  if (!attr(node, "post-type").trim() || !attr(node, "subreddit-name").trim() || !whole(node)) return unclear("shape");
  return { take: "yes", spoiler: marks.get("spoiler") === true };
}
