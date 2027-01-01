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

/** All controls are resolved on the live page. A fresh server document supplies independent state only. */
export interface Effect {
  find: (doc: Document, id: string, path: string) => HTMLElement | null;
  state: (node: HTMLElement, live: boolean) => number | null;
  control: (node: HTMLElement, from: number, to: number) => HTMLElement | null;
  /** For an overflow action the first control only opens this menu. */
  option?: (node: HTMLElement, to: number, trigger: HTMLElement) => HTMLElement | null;
}

/** What one part of the applet adds to the page. Each part has its own file, so two parts never edit the same lines. */
export interface Area { reads?: Record<string, Read> }
