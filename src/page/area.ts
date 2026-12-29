/** One row for the applet. `k` says what kind it is, and `id` is the same whenever the same thing is read again. */
export interface Row { k: string; id: string; [field: string]: unknown }

/** What a read returns. The status row goes first, so an empty answer is never mistaken for a missing one. */
export interface Result {
  rows: Row[];
  /** "ok", "empty", "gate" for a page that asks something first, or "error". */
  status?: string;
  /** What asks for the next part, or "" at the end. */
  next?: string;
  /** Anything else the screen needs once, such as the chosen sort. */
  extra?: Record<string, unknown>;
}

/** What the applet asked for. `kind` picks the read and the rest are its own fields. */
export interface Ask { kind: string; at?: string; id?: string; name?: string; [field: string]: unknown }

export type Read = (ask: Ask, signal: AbortSignal, early: (result: Result) => void) => Promise<Result>;

/**
 * One change this applet can press for on Reddit's own page. It is written only from markup that was observed there,
 * where the element around the control carries the ID of the thing. Every other change is made on Reddit itself.
 */
export interface Effect {
  /**
   * The one place where the loaded page itself shows the thing with this exact ID and address to the person who is signed
   * in there, or null. Nothing is ever fetched or put there for it, because only what Reddit drew on its own page was observed.
   */
  find: (id: string, path: string) => HTMLElement | null;
  /** How it stands now, or null when the page does not say so plainly. */
  state: (node: HTMLElement) => number | null;
  /** The control that takes it from one state to the other, or null when none is known to. */
  control: (node: HTMLElement, from: number, to: number) => HTMLElement | null;
  /**
   * What Reddit's own request for this change says: its operation, the field with the thing's ID, and the field with the
   * new state, which the reply must repeat under the name in [reply].
   */
  request: (to: number) => { operation: string; target: string; field: string; state: string; reply: string };
}

/** What one part of the applet adds to the page. Each part has its own file, so two parts never edit the same lines. */
export interface Area { reads?: Record<string, Read>; effects?: Record<string, Effect> }
