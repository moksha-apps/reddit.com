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

/** A control of Reddit's own, ready to be pressed. */
export interface Ready {
  /** The element a person would press, or null when the wanted state already holds. */
  target: HTMLElement | null;
  /** An editor or field to fill first, for a write that carries text. */
  field?: HTMLElement;
  /** Operations or addresses whose reply answers this press. */
  answers: string[];
  /** What the request must mention, such as the id of the post. */
  names: string;
  /** Whether everything else on the form still stands as wanted. It is asked right before the press. */
  holds?: () => boolean;
  /** The form's own words when it says no and sends nothing, or "". */
  refuses?: () => string;
  /** Reads what the applet wants back from the reply, such as the id of a new comment. */
  result?: (reply: string) => string;
  /** Whether an accepted reply without a `result` proves nothing. The press then stays without an answer. */
  proves?: boolean;
}

export type Stage = (ask: Ask, signal: AbortSignal) => Promise<Ready>;

/** What one part of the applet adds to the page. Each part has its own file, so two parts never edit the same lines. */
export interface Area { reads?: Record<string, Read>; stages?: Record<string, Stage> }
