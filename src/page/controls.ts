/** Why a control could not be prepared, in a word the applet knows. "absent" means that the loaded page does not show it. */
export class Unready extends Error {
  constructor(readonly reason: "missing" | "slow" | "unclear" | "absent") { super(`The control is ${reason}`); }
}
