import type { Command } from "@moksha/page";
import type { Area, Result, Row } from "../area.ts";
import { choose, empty, names, need, Unready } from "../controls.ts";
import { all, attr, deep, has, inside, until, wait, words, within } from "../dom.ts";
import { note } from "../record.ts";
import { html } from "../transport.ts";

const FLAIRS = "r-post-flairs-modal";
const POST = /^t3_[a-z0-9]+$/;

interface Tags { flair: string; adult: boolean; spoiler: boolean; affiliate: boolean }
const SWITCHES = [["isNsfw", "adult"], ["isSpoiler", "spoiler"], ["isBrandAffiliate", "affiliate"]] as const;

/** Whether one of Reddit's choices is taken. */
const on = (choice: Element | null) => attr(choice, "aria-checked") === "true" || has(choice, "checked");

/** Reddit's choice of no flair has a word and not an id. */
const NONE = /^(|none|remove-flair|no-flair)$/i;
/** The flair that is chosen among [root]'s, "" for none, or null when more than one is or the choice is not known. */
function picked(root: ParentNode): string | null {
  const chosen = [...root.querySelectorAll("faceplate-radio-input")].filter(on).map(choice => attr(choice, "value"));
  const id = chosen[0] ?? "";
  return chosen.length > 1 ? null : NONE.test(id) ? "" : /^[0-9a-f]{8}-[0-9a-f-]{27}$/i.test(id) ? id : null;
}

/**
 * Whether Reddit's form carries exactly these, and nothing a draft of Reddit's own brought along. Without its panel
 * that cannot be told. A switch that the community does not offer is off.
 */
function tagged(want: Tags): boolean {
  const root = deep(document, FLAIRS)?.shadowRoot;
  return !!root && picked(root) === want.flair && SWITCHES.every(([name, tag]) => {
    const box = root.querySelector(`faceplate-switch-input[name="${name}"]`);
    const said = attr(box, "aria-checked");
    return on(box) === want[tag] && (!said || said === String(has(box, "checked")));
  });
}

/** Sets the flair, NSFW and spoiler choices, which Reddit keeps together behind one button. */
async function mark(want: Tags, signal: AbortSignal) {
  const root = await need(() => deep(document, FLAIRS)?.shadowRoot, signal);
  const find = (selector: string) => need(() => root.querySelector<HTMLElement>(selector), signal);
  const open = () => has(root.querySelector("faceplate-dialog"), "open");
  const button = await find("#reddit-post-flair-button");
  for (let pass = 0; pass < 5 && !open(); pass++) { button.click(); await wait(600); }
  if (!open()) throw new Unready("slow");
  if (picked(root) !== want.flair) {
    const choice = want.flair ? root.querySelector<HTMLElement>(`faceplate-radio-input[value="${CSS.escape(want.flair)}"]`)
      : [...root.querySelectorAll<HTMLElement>("faceplate-radio-input")].find(one => NONE.test(attr(one, "value")));
    if (!choice) throw new Unready(want.flair ? "missing" : "unclear");
    choice.click();
    await need(() => picked(root) === want.flair, signal);
  }
  for (const [name, tag] of SWITCHES) {
    const wish = want[tag];
    const box = root.querySelector<HTMLElement>(`faceplate-switch-input[name="${name}"]`);
    if (!box) { if (wish) throw new Unready("missing"); continue; }
    // Reddit draws the switch from this mark. When the switch itself says something else, neither can be believed.
    const said = attr(box, "aria-checked");
    if (said && said !== String(has(box, "checked"))) throw new Unready("unclear");
    if (has(box, "checked") !== wish) {
      if (has(box, "disabled")) throw new Unready("missing");
      box.click();
      await need(() => has(box, "checked") === wish, signal);
    }
  }
  await wait(200);
  // The Add button only passes the press on to this form, and only for a person's own finger.
  const add = await find("#post-flair-modal-apply-button");
  const form = add.closest<HTMLElement & Record<string, any>>("faceplate-form");
  if (!form) throw new Unready("missing");
  form.submit(form.action, undefined, add);
  await need(() => !open(), signal);
  if (!tagged(want)) throw new Unready("unclear");
}

/** Puts words into a plain field in a way its own page notices. */
function type(field: HTMLTextAreaElement | HTMLInputElement, text: string) {
  Object.getOwnPropertyDescriptor(Object.getPrototypeOf(field), "value")!.set!.call(field, text);
  for (const name of ["input", "change"]) field.dispatchEvent(new Event(name, { bubbles: true, composed: true }));
}

/** The id of the post Reddit made. */
const made = (reply: string): string => /"id"\s*:\s*"(t3_[a-z0-9]+)"/.exec(reply)?.[1] ?? "";

const MEDIA = "r-post-media-input";
const FILES = "data-mk-files";

/** What Reddit's form holds as its files, each as Reddit wrote it, or null when it cannot be told. */
function uploads(): string[] | null {
  const value = (deep(document, MEDIA) as (HTMLElement & { value?: unknown }) | null)?.value ?? "";
  if (value === "") return [];
  try { return typeof value === "string" ? [JSON.parse(value)].flat().map(one => JSON.stringify(one)) : null; } catch { return null; }
}
/** The names of the files this applet gave to the form, in the order the person chose. */
let given: string[] = [];

/**
 * Whether [held] is what was given, in that order. The form was empty before, so a single file can only be that one.
 * With more than one, each has to carry the name of the file at its place.
 */
const ordered = (held: string[], files: number) => held.length === files && given.length === files &&
  (files < 2 || new Set(given).size === files && held.every((one, index) => one.includes(JSON.stringify(given[index]).slice(1, -1))));

/**
 * Gives the chosen files to Reddit's own form. The form uploads them, and the post's control waits for that.
 * They go to the form's picture or video button, because only those buttons also say what kind of post this is.
 * Without that Reddit uploads the files and then makes a post that holds none of them.
 */
export const attach: Command<{ files: string[]; video?: boolean; target: string; submissionId: string; attemptId: string }> = (_, args) => {
  // A selector cannot reach from one shadow tree into the next, so the field gets a mark of its own.
  const field = [`post-composer-toolbar-button-${args.video ? "video" : "image"}`, MEDIA]
    .map(name => deep(document, name)?.shadowRoot?.querySelector('input[type="file"]')).find(Boolean);
  if (!field) throw new Error("The form takes no files");
  // Files from anything else would be posted along with these.
  if (uploads()?.length !== 0) throw new Error("The form has files already");
  field.setAttribute(FILES, "");
  given = [];
  field.addEventListener("change", () => { given = [...(field as HTMLInputElement).files ?? []].map(file => file.name); }, { once: true, capture: true });
  return {
    steps: [{ op: "attachFiles", target: { css: `[${FILES}]`, pierce: true }, files: args.files, via: "input", timeoutMs: 12_000 }],
    until: () => {
      const taken = !!uploads()?.length || deep<HTMLButtonElement>(document, "#inner-post-submit-button")?.disabled === true;
      if (taken) note(args, true);
      return taken;
    },
    deadlineMs: 14_000,
  };
};

/** The words of a flair without its picture codes, such as ":logo:", unless it has nothing else. */
const plain = (text: string) => text.replace(/:[\w-]+:/g, " ").replace(/\s+/g, " ").trim() || text;

/** Whether what opened is the only one of its kind and names the post [id]. */
const belongs = (opened: Element, id: string) => opened.isConnected && document.querySelectorAll(opened.localName).length === 1 && names(opened, id);

export const writing: Area = {
  stages: {
    /**
     * A new post, on Reddit's own form. The applet opened that form with the link in its address, and Reddit filled
     * it in. The title and the body are typed, so they never become part of an address.
     */
    async post(ask, signal) {
      // The address says where the post goes, and for a crosspost what it shares. A form for another place is never sent.
      const place = (path: string) => path.toLowerCase().replace(/\/$/, "");
      const here = () => !!ask.id && place(location.pathname) === place(String(ask.id)) && (new URLSearchParams(location.search).get("source_id") ?? "") === String(ask.cross ?? "");
      if (!here()) throw new Unready("missing");
      const title = await need(() => deep<HTMLTextAreaElement>(document, 'textarea[name="title"]'), signal, 12_000);
      // For a link or a crosspost Reddit puts in a title of its own, over anything typed before that.
      const query = new URLSearchParams(location.search);
      if (query.get("type") === "LINK" || query.has("source_id")) await until(() => title.value, signal, 5_000);
      // Reddit may still be putting an old draft into the form, so the title has to stay as it was typed.
      const named = async () => {
        for (let calm = 0, pass = 0; calm < 3; pass++) {
          if (pass > 40 || signal.aborted) throw new Unready("slow");
          if (title.value === ask.title) calm++;
          else { calm = 0; type(title, String(ask.title)); }
          await wait(120);
        }
      };
      await named();
      // A long video takes a while, so this waits far longer than for a control.
      const files = Number(ask.files ?? 0);
      if (files) await need(() => (uploads()?.length ?? 0) >= files, signal, 180_000);
      const held = uploads();
      if (held?.length !== files) throw new Unready("missing");
      const chosen = () => document.querySelector<HTMLInputElement>('r-post-composer-form > input[name="type"]')?.value ?? "";
      if (files && chosen() === "TEXT") throw new Unready("missing");
      // A form for a picture without one is not what was asked for.
      const media = () => uploads()?.join() === held.join() && (files ? ordered(held, files) && chosen() !== "TEXT" : !/image|video|gallery/i.test(chosen()));
      // Every place on the form that can hold a link has to hold this one, whole.
      const web = String(ask.link ?? "");
      const linked = () => {
        const fields = all<HTMLInputElement>(document, '[name="link"], [name="url"]').filter(one => typeof one.value === "string");
        return web ? !!fields.length && fields.every(one => new URL(one.value).href === new URL(web).href) : fields.every(one => !one.value);
      };
      const want: Tags = { flair: String(ask.flair ?? ""), adult: ask.adult === true, spoiler: ask.spoiler === true, affiliate: ask.affiliate === true };
      // Without the panel and without a wish there is nothing to set. The last look then leaves the press to the person.
      const plainly = !want.flair && !want.adult && !want.spoiler && !want.affiliate && !deep(document, FLAIRS);
      if (!plainly && !tagged(want)) await mark(want, signal);
      const body = () => all(document, '[name="body"][contenteditable="true"]').find(one => one.offsetHeight > 0);
      const field = ask.body ? await need(body, signal) : undefined;
      // Words that a draft of Reddit's own put there would go out with a post that has none.
      const spare = () => field ? body() === field : !words(body());
      if (!spare()) await empty(body()!);
      const target = await need(() => {
        const button = deep<HTMLButtonElement>(document, "#inner-post-submit-button");
        // Where a body is needed the button wakes up only once there is one, and the body is typed after this.
        return button && (field || !button.disabled) ? button : null;
      }, signal);
      await named();
      return { target, field, answers: ["CreatePost"], names: "", holds: () => here() && title.isConnected && title.value === ask.title && linked() && media() && spare() && tagged(want), result: made };
    },

    /** A message to a person or to the moderators of a community, on Reddit's own form. Its address names who it is for. */
    async message(ask, signal) {
      const form = await need(() => customElements.get("compose-message-form") && document.querySelector<HTMLElement>("compose-message-form"), signal, 12_000);
      const find = <T extends HTMLElement>(name: string) => need(() => deep<T>(form, `input[name="${name}"], textarea[name="${name}"]`), signal);
      const [to, title, field] = await Promise.all([find<HTMLInputElement>("message-recipient-input"), find<HTMLInputElement>("message-title"), find<HTMLTextAreaElement>("message-content")]);
      await wait(300);
      if (to.value !== ask.id) type(to, String(ask.id));
      type(title, String(ask.title));
      const target = await need(() => form.querySelector<HTMLElement>('button[type="submit"]'), signal);
      const refuses = () => to.getAttribute("aria-invalid") !== "true" ? ""
        : words(deep(to.getRootNode() as ShadowRoot, "#helper-text")) || "Reddit can’t send a message to this account.";
      // Reddit looks up whether a person takes messages as soon as the name stands there.
      if (String(ask.id).startsWith("u/")) await until(refuses, signal, 2500);
      // The form looks at its field before the field knows its new words, so it hears of them once more.
      field.addEventListener("input", () => void wait(250).then(() => field.dispatchEvent(new Event("input", { bubbles: true, composed: true }))), { once: true, signal });
      return { target, field, answers: ["SendMessageToSubreddit", "SendDirectChatToRedditor"], names: "", holds: () => [to, title, target].every(one => one.isConnected && inside(one, form)) && to.value === ask.id && title.value === ask.title, refuses };
    },

    /** Another flair for a post, or none, on the page of that post. */
    async flair(ask, signal) {
      const [id, value] = [String(ask.id), ask.value];
      if (!POST.test(id)) throw new Unready("missing");
      await need(() => document.querySelector(`shreddit-post[id="${id}"]`), signal, 12_000);
      (await choose(() => deep(document, `shreddit-post-overflow-menu[post-id="${id}"] button`), /^(add|edit|change) post flair/i, [id], signal)).item.click();
      const modal = await need(() => document.querySelector("shreddit-update-post-flair-modal"), signal, 12_000);
      if (!belongs(modal, id)) throw new Unready("unclear");
      const find = () => modal.querySelector<HTMLElement>(`faceplate-radio-input[value="${CSS.escape(String(value) || "remove-flair")}"]`);
      const choice = await need(find, signal);
      const chosen = () => {
        const marked = [...modal.querySelectorAll("faceplate-radio-input")].filter(one => attr(one, "aria-checked") === "true");
        return marked.length === 1 && marked[0] === find();
      };
      // The dialog names the flair the post has now. What is marked in it can be a choice nobody saved.
      if (modal.getAttribute("current-flair-id") === String(value)) return { target: null, answers: [], names: "" };
      if (!chosen()) choice.click();
      await need(chosen, signal);
      const target = await need(() => within<HTMLElement>(modal, 'button[slot="primaryButton"]:not([disabled])'), signal);
      return { target, answers: ["UpdatePostFlair", "ClearPostFlair"], names: id, holds: () => belongs(modal, id) && chosen() };
    },

    /** New words for a post, on the page of that post. Its phone layout keeps the menu beside the post and not in it. */
    async editPost(ask, signal) {
      const id = String(ask.id);
      if (!POST.test(id)) throw new Unready("missing");
      await need(() => document.querySelector(`shreddit-post[id="${id}"]`), signal, 12_000);
      (await choose(() => deep(document, `shreddit-post-overflow-menu[post-id="${id}"] button`), /^edit post/i, [id], signal)).item.click();
      const form = await need(() => document.querySelector("edit-post-form"), signal, 12_000);
      if (!belongs(form, id)) throw new Unready("unclear");
      const field = await need(() => { const found = deep<HTMLElement>(form, "[contenteditable]"); return found?.offsetHeight ? found : null; }, signal, 12_000);
      const target = await need(() => deep<HTMLElement>(form, '[slot="submit-button"]'), signal);
      await wait(300);
      return { target, field, answers: ["/edit-post"], names: id, holds: () => belongs(form, id) && inside(field, form) && inside(target, form) };
    },
  },

  reads: {
    /** What a community lets a person post, and the flairs it offers. */
    async flairs({ name }, signal): Promise<Result> {
      const root = await html(`${String(name).replace(/^(?:u_(.+)|(.+))$/, (_, person, sub) => person ? `/user/${person}` : `/r/${sub}`)}/submit/?type=TEXT`, signal);
      const form = root.querySelector("[allowed-post-types]");
      const box = root.querySelector(FLAIRS);
      let types: unknown = [];
      try { types = JSON.parse(attr(form, "allowed-post-types") || "[]"); } catch { /* Reddit gave none. */ }
      const allowed = has(box, "flairs-allowed");
      const affiliate = !!box?.querySelector('faceplate-switch-input[name="isBrandAffiliate"]:not([disabled])');
      const limit = Number(attr(root.querySelector('[name="title"][maxlength]'), "maxlength"));
      const titleLimit = Number.isSafeInteger(limit) && limit > 0 ? limit : 300;
      const rows: Row[] = !allowed ? [] : [...box!.querySelectorAll("data[data-id]")].map(node => ({
        k: "flair", id: attr(node, "data-id"), text: plain((attr(node, "data-text") || words(node)).trim()), color: attr(node, "data-background-color"), light: attr(node, "data-text-color") === "LIGHT",
      })).filter(row => row.text); // Reddit's own form leaves out a flair without words.
      return { rows, status: form ? "ok" : "gate", extra: { types, affiliate, titleLimit, required: has(box, "flairs-required"), spoilers: has(box, "spoiler-tag-allowed"), body: has(form, "body-required") } };
    },
  },
};
