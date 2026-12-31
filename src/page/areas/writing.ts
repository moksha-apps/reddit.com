import type { Area, Result, Row } from "../area.ts";
import { attr, has, words } from "../dom.ts";
import { html } from "../transport.ts";

const FLAIRS = "r-post-flairs-modal";
/** The words of a flair without its picture codes, such as ":logo:", unless it has nothing else. */
const plain = (text: string) => text.replace(/:[\w-]+:/g, " ").replace(/\s+/g, " ").trim() || text;

export const writing: Area = {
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
