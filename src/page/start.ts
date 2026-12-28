import { feed, readBatch, type PageRuntime } from "@moksha/page";
import { sessionPhase, viewer } from "./identity.ts";
import { isPopular, popularNotice } from "./popular.ts";
import { quiet } from "./quiet.ts";
import { guest, run } from "./read.ts";
import { prepare, settle } from "./stage.ts";
import { ahead } from "./transport.ts";

const ORIGIN = "https://www.reddit.com";
const ROWS_MAX = 600;
/** The list the applet opens with. It is the same address as the first feed in Home.kt. */
const HOME = "/svc/shreddit/feeds/interest-home-feed?feed=for-you";

export const feeds = {
  /** Whether someone is signed in, without saying who. */
  session: feed({ shape: "value" }),
  /** The same for the page that opens when the website itself is shown. */
  visit: feed({ shape: "value" }),
  self: feed({ shape: "value" }),
  /** What a screen asked for, read for the signed-in account. */
  list: feed({ shape: "list", keyed: true, max: ROWS_MAX, load: (key, signal, handle) => run(key, signal, handle, () => viewer(document)?.id ?? null) }),
  /** The same without an account. */
  guest: feed({ shape: "list", keyed: true, max: ROWS_MAX, load: guest }),
  /** One of Reddit's controls, made ready for one press. */
  stage: feed({ shape: "value", keyed: true, load: prepare }),
  /** The same on the page that opens for a new post or comment. */
  desk: feed({ shape: "value", keyed: true, load: prepare }),
};

/** Runs once per document. */
export function start(page: PageRuntime) {
  if (page.location.origin !== ORIGIN) return;
  // Signing in happens on the website itself, so its pages load as Reddit made them.
  const signing = /^\/(login|register|account)(\/|$)/.test(page.location.pathname);
  // The applet draws the pictures itself. The website gets its own back whenever it is shown.
  // The form for a new post keeps them, because it measures each picture before it uploads it, and a block holds
  // back even a picture that never leaves the page.
  if (!signing) {
    page.net.block({ types: page.location.pathname.includes("/submit") ? ["font"] : ["image", "font"] });
    page.net.holdMedia(true);
  }
  page.net.tap(["/svc/shreddit/graphql", "/create-comment", "/edit-comment", "/edit-post", "/svc/shreddit/comment"], settle, { requestBody: true });
  // The account is proven only once this page has drawn itself, which takes seconds. The posts come in that time.
  let requested = false;
  let phase = "";
  let onPopular = false;
  let lastNotice = "";
  let name = "";
  let owner = "";
  let made = "";
  // Tells this page from the one before it, even when both have the same address.
  const mark = Math.random().toString(36).slice(2);
  const look = () => {
    // Reddit moves here once it has taken a new post, often before its reply could be read. It soon tidies this away.
    const created = new URLSearchParams(page.location.search).get("created") ?? "";
    const person = viewer(page.document);
    if (!requested && person !== undefined && page.location.pathname === "/") {
      requested = true;
      if (person) ahead(HOME, () => viewer(page.document)?.id === person.id);
    }
    const next = sessionPhase(page.document, person);
    const popular = isPopular(page.location);
    // A standalone notice can replace the whole page. It proves neither sign-out nor access.
    const notice = popular && next === "unavailable" && !page.document.querySelector("shreddit-app")
      ? popularNotice(page.document) ?? "" : "";
    if (next !== phase || popular !== onPopular || notice !== lastNotice || created && created !== made) {
      lastNotice = notice;
      onPopular = popular;
      made = created || made;
      page.feed("session").set({ phase: next, popular, mark, notice });
      page.feed("visit").set({ phase: next, path: page.location.pathname, made, mark });
      phase = next;
    }
    if (!person) { owner = ""; name = ""; }
    if (person && (person.name !== name || person.id !== owner)) {
      owner = person.id;
      name = person.name;
      page.feed("self").set({ id: owner, name });
    }
  };
  const batch = readBatch(look, 120, 400);
  const rest = readBatch(quiet(page.document), 1_000, 3_000);
  const observer = new MutationObserver(() => { batch.schedule(); rest.schedule(); });
  // Reddit's first element already says who is signed in, long before the rest of the page is there.
  observer.observe(page.document, { childList: true, subtree: true, attributes: true, attributeFilter: ["user-logged-in", "logged-in-user-id", "logged-in-username"] });
  look();
  page.onDocument(() => { look(); rest.schedule(); });
}
