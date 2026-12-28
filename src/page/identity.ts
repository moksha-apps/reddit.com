/** Who the open page belongs to. Every page Reddit draws says so on its outer element. */
export function viewer(doc: Document): { id: string; name: string } | null | undefined {
  const app = doc.querySelector("shreddit-app");
  if (!app) return undefined;
  const state = app.getAttribute("user-logged-in");
  const id = app.getAttribute("logged-in-user-id") ?? "";
  const name = app.getAttribute("logged-in-username") ?? "";
  if (state === "true") return id ? { id, name } : undefined;
  if (id || name) return undefined;
  // A guest document can omit the boolean attribute. Wait for a mounted sign-in control.
  if (state === "false" || state == null && app.querySelector?.('#login-button, a[href^="/login"], shreddit-login')) return null;
  return undefined;
}

export function account(doc: Document): string | false | null {
  const person = viewer(doc);
  return person === null ? false : person?.id ?? null;
}
