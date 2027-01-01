import { definePageModule, value } from "@moksha/page";
import { account } from "./identity.ts";
import { writeEvidence } from "./record.ts";
import { press } from "./stage.ts";
import { feeds, start } from "./start.ts";

export default definePageModule({
  start,
  readers: { ...feeds, account: value(account), writeEvidence: value(writeEvidence) },
  /** Both contexts use the same guarded press. Legacy declarations retain their old receipts only. */
  commands: { turn: press, turnItem: press },
  // Every command names the account it was asked for, so none can run for another.
  allowCommand: (doc, _, args) => {
    const owner = (args as { owner?: unknown } | null)?.owner;
    return typeof owner === "string" && owner.length > 0 && account(doc) === owner;
  },
});
