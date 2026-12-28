import type { Command } from "@moksha/page";
import type { Area, Result, Row } from "../area.ts";
import { choose, need, Unready } from "../controls.ts";
import { all, attr, deep, has, until, wait, words, within } from "../dom.ts";
import { note } from "../record.ts";
import { html } from "../transport.ts";

const FLAIRS = "r-post-flairs-modal";

/** The flair, NSFW and spoiler choices, which Reddit keeps together behind one button. */
async function mark(flair: string, adult: boolean, spoiler: boolean, affiliate: boolean, signal: AbortSignal) {
  const root = await need(() => deep(document, FLAIRS)?.shadowRoot, signal);
  const find = (selector: string) => need(() => root.querySelector<HTMLElement>(selector), signal);
  const open = () => has(root.querySelector("faceplate-dialog"), "open");
  const button = await find("#reddit-post-flair-button");
  for (let pass = 0; pass < 5 && !open(); pass++) { button.click(); await wait(600); }
  if (!open()) throw new Unready("slow");
  if (flair) {
    const choice = root.querySelector<HTMLElement>(`faceplate-radio-input[value="${CSS.escape(flair)}"]`);
    if (!choice) throw new Unready("missing");
    choice.click();
  }
  for (const [name, on] of [["isNsfw", adult], ["isSpoiler", spoiler], ["isBrandAffiliate", affiliate]] as const) {
    const box = root.querySelector<HTMLElement>(`faceplate-switch-input[name="${name}"]`);
    if (!box) { if (on) throw new Unready("missing"); continue; }
    // Reddit draws the switch from this mark. When the switch itself says something else, neither can be believed.
    const said = attr(box, "aria-checked");
    if (said && said !== String(has(box, "checked"))) throw new Unready("unclear");
    if (has(box, "checked") !== on) {
      if (has(box, "disabled")) throw new Unready("missing");
      box.click();
      await need(() => has(box, "checked") === on, signal);
    }
  }
  await wait(200);
  // The Add button only passes the press on to this form, and only for a person's own finger.
  const add = await find("#post-flair-modal-apply-button");
  const form = add.closest<HTMLElement & Record<string, any>>("faceplate-form");
  if (!form) throw new Unready("missing");
  form.submit(form.action, undefined, add);
  await need(() => !open(), signal);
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

/** How many of the added files Reddit has taken, or -1 when it cannot be told. */
function uploaded(): number {
  const value = (deep(document, MEDIA) as (HTMLElement & { value?: unknown }) | null)?.value;
  try { return typeof value === "string" && value ? [JSON.parse(value)].flat().length : 0; } catch { return -1; }
}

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
  if (uploaded() !== 0) throw new Error("The form has files already");
  field.setAttribute(FILES, "");
  return {
    steps: [{ op: "attachFiles", target: { css: `[${FILES}]`, pierce: true }, files: args.files, via: "input", timeoutMs: 12_000 }],
    until: () => {
      const taken = uploaded() > 0 || deep<HTMLButtonElement>(document, "#inner-post-submit-button")?.disabled === true;
      if (taken) note(args, true);
      return taken;
    },
    deadlineMs: 14_000,
  };
};

/** The words of a flair without its picture codes, such as ":logo:", unless it has nothing else. */
const plain = (text: string) => text.replace(/:[\w-]+:/g, " ").replace(/\s+/g, " ").trim() || text;

export const writing: Area = {
  stages: {
    /**
     * A new post, on Reddit's own form. The applet opened that form with the link in its address, and Reddit filled
     * it in. The title and the body are typed, so they never become part of an address.
     */
    async post(ask, signal) {
      // The address says where the post goes. A form for another place is never sent.
      const here = () => location.pathname.toLowerCase().startsWith(String(ask.place || "/none/").toLowerCase().replace(/\/$/, ""));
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
      if (files) await need(() => uploaded() >= files, signal, 180_000);
      if (uploaded() !== files) throw new Unready("missing");
      const chosen = document.querySelector<HTMLInputElement>('r-post-composer-form > input[name="type"]');
      if (files && chosen?.value === "TEXT") throw new Unready("missing");
      const { flair = "", adult = false, spoiler = false } = ask as { flair?: string; adult?: boolean; spoiler?: boolean };
      const affiliate = ask.affiliate === true;
      if (flair || adult || spoiler || affiliate) await mark(flair, adult, spoiler, affiliate, signal);
      const field = ask.body ? await need(() => all(document, '[name="body"][contenteditable="true"]').find(one => one.offsetHeight > 0), signal) : undefined;
      const target = await need(() => {
        const button = deep<HTMLButtonElement>(document, "#inner-post-submit-button");
        // Where a body is needed the button wakes up only once there is one, and the body is typed after this.
        return button && (field || !button.disabled) ? button : null;
      }, signal);
      await named();
      return { target, field, answers: ["CreatePost"], names: "", holds: () => here() && title.value === ask.title && uploaded() === files, result: made };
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
      return { target, field, answers: ["SendMessageToSubreddit", "SendDirectChatToRedditor"], names: "", holds: () => to.value === ask.id && title.value === ask.title, refuses };
    },

    /** Another flair for a post, or none, on the page of that post. */
    async flair({ id, value }, signal) {
      await need(() => document.querySelector(`shreddit-post[id="${CSS.escape(String(id))}"]`), signal, 12_000);
      (await choose(() => deep(document, `shreddit-post-overflow-menu[post-id="${CSS.escape(String(id))}"] button`), /^(add|edit|change) post flair/i, signal)).click();
      const modal = await need(() => document.querySelector("shreddit-update-post-flair-modal"), signal, 12_000);
      const find = () => modal.querySelector<HTMLElement>(`faceplate-radio-input[value="${CSS.escape(String(value) || "remove-flair")}"]`);
      const choice = await need(find, signal);
      const chosen = () => attr(find(), "aria-checked") === "true";
      // The dialog names the flair the post has now. What is marked in it can be a choice nobody saved.
      if (modal.getAttribute("current-flair-id") === String(value)) return { target: null, answers: [], names: "" };
      if (!chosen()) choice.click();
      const target = await need(() => within<HTMLElement>(modal, 'button[slot="primaryButton"]:not([disabled])'), signal);
      return { target, answers: ["UpdatePostFlair", "ClearPostFlair"], names: String(id), holds: chosen };
    },

    /** New words for a post, on the page of that post. Its phone layout keeps the menu beside the post and not in it. */
    async editPost(ask, signal) {
      const id = String(ask.id);
      if (!/^t3_[a-z0-9]+$/.test(id)) throw new Unready("missing");
      await need(() => document.querySelector(`shreddit-post[id="${id}"]`), signal, 12_000);
      (await choose(() => deep(document, `shreddit-post-overflow-menu[post-id="${id}"] button`), /^edit post/i, signal)).click();
      const form = await need(() => document.querySelector("edit-post-form"), signal, 12_000);
      const field = await need(() => { const found = deep<HTMLElement>(form, "[contenteditable]"); return found?.offsetHeight ? found : null; }, signal, 12_000);
      const target = await need(() => deep<HTMLElement>(form, '[slot="submit-button"]'), signal);
      await wait(300);
      return { target, field, answers: ["/edit-post"], names: id };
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
