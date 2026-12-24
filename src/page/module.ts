import { definePageModule, value } from "@moksha/page";
import { account } from "./identity.ts";
import { attach } from "./areas/writing.ts";
import { writeEvidence } from "./record.ts";
import { press } from "./stage.ts";
import { feeds, start } from "./start.ts";

export default definePageModule({
  start,
  readers: { ...feeds, account: value(account), writeEvidence: value(writeEvidence) },
  /** The same press twice: a switch may replace one that still waits, and a message may not. */
  commands: {
    turn: press,
    send: press,
    // The same on the page that opens for a new post or comment.
    post: press,
    attach,
  },
  // Every command names the account it was asked for, so none can run for another.
  allowCommand: (doc, _, args) => {
    const owner = (args as { owner?: unknown } | null)?.owner;
    return typeof owner === "string" && owner.length > 0 && account(doc) === owner;
  },
});
