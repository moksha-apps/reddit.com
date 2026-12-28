import type { Area, Ready, Result, Row } from "../area.ts";
import { bring, cards, flip, fresh, need, Unready } from "../controls.ts";
import { all, attr, deep, link, until, wait, within, words } from "../dom.ts";
import { html, Refused } from "../transport.ts";

const TAGS: Record<string, string> = { profile: "settings-profile-section", privacy: "settings-privacy-section", preferences: "settings-preferences", notifications: "settings-notifications-section" };
const nodes = (list: any): any[] => (list?.edges ?? []).map((edge: any) => edge?.node).filter(Boolean);

const ANSWERS = ["UpdateAccountPreferences", "UpdateProfilePrivacyPreferencesV2", "UpdateSubredditSettings", "UpdateNotificationPreferences", "UpdateInboxNotificationPreferences", "UpdateSensitiveAdsPreferences"];

/** One row of a settings page, brought to life. */
async function place(page: string, mark: string, signal: AbortSignal): Promise<HTMLElement> {
  const tag = TAGS[page];
  if (!tag || !/^[\w-]{2,60}$/.test(mark)) throw new Unready("missing");
  const host = await bring(`/settings/${page}`, signal, 'faceplate-loader[name^="Settings"]', tag);
  return need(() => deep<HTMLElement>(host, `[data-testid="${mark}"]`), signal);
}

/** The question a row opens. */
async function question(row: HTMLElement, signal: AbortSignal): Promise<HTMLElement> {
  const button = await need(() => row.matches("button") ? row : within<HTMLElement>(row, "button"), signal);
  const asked = fresh(cards);
  for (let pass = 0; pass < 5; pass++) {
    button.click();
    const card = await until(() => asked().at(-1), signal, 1200);
    if (card) return card;
  }
  throw new Unready("slow");
}

/** The Save button after one account is taken off the list of blocked accounts. */
export async function unblock(name: string, signal: AbortSignal): Promise<HTMLElement | null> {
  const card = await question(await place("privacy", "blocked-accounts", signal), signal);
  const wish = `unblock ${name}`.toLowerCase();
  const remove = await until(() => [...card.querySelectorAll<HTMLElement>('[data-testid="unset-button"]')].find(one => words(one).toLowerCase() === wish), signal, 1500);
  if (!remove) return null;
  remove.click();
  await wait(200);
  return need(() => card.querySelector<HTMLElement>('button[slot="primary-button"]'), signal);
}

export const settings: Area = {
  stages: {
    /**
     * One setting on a settings page, found by the mark Reddit gives its row. `value` is what it shall be: true or
     * false for a switch, the first words of a choice, or nothing when the press brings its own text.
     * With `part` the row opens a list of switches and this names the one in it.
     */
    async setting({ name, at, value, part }, signal): Promise<Ready> {
      const row = await place(String(name), String(at), signal);
      const ready = (target: HTMLElement | null, field?: HTMLElement) => ({ target, field, answers: ANSWERS, names: "" });
      const turn = (control: HTMLElement) => ({ ...ready(null), ...flip(control, "aria-checked", value === true) });
      if (typeof value === "boolean" && !part) return turn(await need(() => within(row, "faceplate-switch-input"), signal));
      const open = await question(row, signal);
      if (part && typeof value !== "boolean") throw new Unready("missing");
      if (part) return turn(await need(() => within(open, `faceplate-switch-input[aria-label="${CSS.escape(String(part))}"]`), signal));
      const save = await need(() => open.querySelector<HTMLElement>('button[slot="primary-button"]'), signal);
      if (value === undefined) return ready(save, await need(() => within(open, "input[type=text], textarea"), signal));
      const wish = String(value).toLowerCase();
      const options = () => all<HTMLElement>(open, '[role="option"]');
      const fits = await need(() => { const found = options().filter(one => words(one).toLowerCase().startsWith(wish)); return found.length ? found : null; }, signal);
      // Two answers that begin alike cannot be told apart, and one of them could let more people in.
      if (fits.length > 1) throw new Unready("missing");
      const option = fits[0]!;
      const marked = () => options().filter(one => attr(one, "aria-selected") === "true");
      const chosen = () => { const now = marked(); return now.length === 1 && now[0] === option; };
      if (marked().length > 1) throw new Unready("unclear");
      if (chosen()) return ready(null);
      // A question with Save keeps the choice until then. One with Done has saved it already.
      if (!/save/i.test(words(save))) return { ...ready(option), holds: () => option.isConnected && words(option).toLowerCase().startsWith(wish) && marked().length < 2 && !chosen() };
      option.click();
      await need(chosen, signal);
      return { ...ready(save), holds: chosen };
    },
  },

  reads: {
    /** One page of settings: what each is now and which ones Reddit has fixed. */
    async settings({ name }, signal): Promise<Result> {
      const which = String(name);
      const state = attr((await html(`/settings/${which}`, signal)).querySelector(TAGS[which] ?? "x-none"), "initialstate");
      if (!state) throw new Refused(0);
      const found = JSON.parse(state);
      const mine = found.identity ?? {};
      const values: Record<string, unknown> = {};
      for (const [key, value] of Object.entries(mine.preferences ?? {})) if (value === null || typeof value !== "object") values[key] = value;
      for (const [key, value] of Object.entries(mine.preferences?.sensitiveAdsPreferences ?? {})) values[key] = value;
      if (mine.preferences?.globalCommunityPostFeedSort) values.sort = mine.preferences.globalCommunityPostFeedSort.sort;
      // What Reddit leaves out stays out, so that it is never shown as "off" or as empty words. It writes no words as null.
      const profile = mine.redditor?.profile ?? {};
      for (const [key, text] of [["displayName", profile.title], ["about", profile.publicDescriptionText]] as const) if (text === null || typeof text === "string") values[key] = text ?? "";
      for (const key of ["isNsfw", "isTopListingAllowed"]) if (typeof profile[key] === "boolean") values[key] = profile[key];
      const fixed = Object.entries<any>(mine.preferencesState ?? {}).filter(([, one]) => one?.state === "DISABLED").map(([key]) => key);
      const rows: Row[] = [{ k: "values", id: which, values, fixed }];
      for (const one of nodes(found.identity?.blockedRedditorsInfo ?? found.blockedRedditorsInfo)) rows.push({ k: "person", id: one.id, name: String(one.displayName ?? one.name ?? "").replace(/^u\//, ""), icon: link(one.icon?.url), karma: 0 });
      for (const one of nodes(mine.mutedSubreddits)) rows.push({ k: "community", id: one.id, name: String(one.prefixedName ?? one.name ?? "").replace(/^r\//, ""), icon: link(one.styles?.icon), text: "", weekly: 0, active: 0, joined: false, muted: true });
      for (const section of found.notificationSettingsLayoutByChannel?.sections ?? []) {
        const choices = (section.rows ?? []).filter((row: any) => row.messageType);
        if (choices.length) rows.push({ k: "heading", id: `heading:${section.id}`, title: section.title });
        for (const row of choices) {
          const chosen = row.options.rows.filter((one: any) => one.isSelected === true);
          rows.push({ k: "choice", id: row.messageType, title: row.displayName, options: row.options.rows.map((one: any) => one.option), chosen: chosen.length === 1 ? chosen[0].option : "" });
        }
      }
      return { rows };
    },
  },
};
