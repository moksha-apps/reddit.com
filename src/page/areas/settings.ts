import type { Area, Result, Row } from "../area.ts";
import { attr, link } from "../dom.ts";
import { html, Refused } from "../transport.ts";

const TAGS: Record<string, string> = { profile: "settings-profile-section", privacy: "settings-privacy-section", preferences: "settings-preferences", notifications: "settings-notifications-section" };
const nodes = (list: any): any[] => (list?.edges ?? []).map((edge: any) => edge?.node).filter(Boolean);

export const settings: Area = {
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
      for (const one of nodes(mine.mutedSubreddits)) rows.push({ k: "community", id: one.id, name: String(one.prefixedName ?? one.name ?? "").replace(/^r\//, ""), icon: link(one.styles?.icon), text: "", weekly: 0, active: 0, joined: null, muted: true });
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
