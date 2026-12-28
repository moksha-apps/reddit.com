/** Who the open page belongs to. Every page Reddit draws says so on its outer element. */
export function viewer(doc: Document): { id: string; name: string } | null | undefined {
  const app = doc.querySelector("shreddit-app");
  if (!app) return undefined;
  const state = app.getAttribute("user-logged-in");
  if (state === "false") return null;
  if (state !== "true") return undefined;
  const id = app.getAttribute("logged-in-user-id") ?? "";
  return id ? { id, name: app.getAttribute("logged-in-username") ?? "" } : undefined;
}

export function account(doc: Document): string | false | null {
  const person = viewer(doc);
  return person === null ? false : person?.id ?? null;
}
