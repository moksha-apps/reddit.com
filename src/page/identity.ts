/** Who the open page belongs to. Every page Reddit draws says so on its outer element. */
export function viewer(doc: Document): { id: string; name: string } | null | undefined {
  const app = doc.querySelector("shreddit-app");
  if (!app) return undefined;
  if (app.getAttribute("user-logged-in") !== "true") return null;
  const id = app.getAttribute("logged-in-user-id") ?? "";
  return id ? { id, name: app.getAttribute("logged-in-username") ?? "" } : undefined;
}

export const account = (doc: Document): string | null => viewer(doc)?.id ?? null;
