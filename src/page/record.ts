/** One attempt at a write, by the names the host gave it. */
export interface Named { target: string; submissionId: string; attemptId: string }
interface Entry extends Named { revision: string; accepted: boolean }

const ENTRIES_MAX = 60;
const entries = new Map<string, Entry>();
let floor = 0;

/** Keeps what Reddit said to an attempt. The newest answer for a target replaces the one before. */
export function note({ target, submissionId, attemptId }: Named, accepted: boolean) {
  if (settled(submissionId)) return;
  floor = Math.max(Date.now(), floor + 1);
  entries.delete(target);
  entries.set(target, { target, submissionId, attemptId, revision: String(floor), accepted });
  if (entries.size > ENTRIES_MAX) entries.delete(entries.keys().next().value!);
}

export const settled = (submissionId: string) => [...entries.values()].some(entry => entry.submissionId === submissionId);

/** The host's own look at a write: where things stood before, and then this press's own answer. */
export function writeEvidence(_: Document, args: unknown) {
  const { target, submissionId, attemptId } = (args ?? {}) as Record<string, unknown>;
  if (typeof target !== "string") return null;
  const entry = entries.get(target);
  if (entry && entry.submissionId === submissionId && entry.attemptId === attemptId) return { ...entry };
  return { target, revision: entry?.revision ?? "0" };
}
