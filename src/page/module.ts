import { definePageModule, value } from "@moksha/page";
import { account } from "./identity.ts";
import { writeEvidence } from "./record.ts";
import { press } from "./stage.ts";
import { comment } from "./replies.ts";
import { feeds, start } from "./start.ts";

export default definePageModule({
  start,
  readers: { ...feeds, account: value(account), writeEvidence: value(writeEvidence) },
  /** A single submission uses the existing once command in the action context. */
  commands: { turn: press, turnItem: press, post: comment },
  // Every command names the account it was asked for, so none can run for another.
  allowCommand: (doc, _, args) => {
    const owner = (args as { owner?: unknown } | null)?.owner;
    return typeof owner === "string" && owner.length > 0 && account(doc) === owner;
  },
});
