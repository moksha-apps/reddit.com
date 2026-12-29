/** An absent account marker alone never proves sign-out. */
export function viewer(doc: ParentNode): { id: string; name: string } | null | undefined {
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

/** The one outer element of a page, which says who is signed in there. Null when nobody is, or when there are two of them. */
export function shell(doc: ParentNode): { node: Element; id: string; name: string } | null {
  const all = doc.querySelectorAll("shreddit-app");
  const person = all.length === 1 ? viewer(doc) : null;
  return person ? { node: all[0]!, ...person } : null;
}

export function account(doc: Document): string | false | null {
  const person = viewer(doc);
  return person === null ? false : person?.id ?? null;
}

/** A mounted shell can show public posts before it has a login control. Never infer an owner here. */
export function publicShell(doc: Document): boolean {
  const app = doc.querySelector("shreddit-app");
  return !!app && app.getAttribute("user-logged-in") == null &&
    !app.getAttribute("logged-in-user-id") && !app.getAttribute("logged-in-username");
}

/** Start public reading as soon as the outer element arrives, without waiting for site scripts. */
export function sessionPhase(doc: Document, person = viewer(doc)) {
  if (person) return "ready";
  if (person === null) return "signin";
  if (publicShell(doc)) return "public";
  return doc.readyState === "loading" ? "pending" : "unavailable";
}
