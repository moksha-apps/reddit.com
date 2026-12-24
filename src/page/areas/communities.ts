import type { Area, Ask, Result, Row } from "../area.ts";
import { bring, choose, confirm, need, undoes } from "../controls.ts";
import { attr, deep, has, link, number, wait, words } from "../dom.ts";
import { rich } from "../rich.ts";
import { html, json, Refused } from "../transport.ts";

/** Reddit's JSON escapes the marks of HTML once more. */
export const plain = (text: unknown): string => typeof text !== "string" ? "" : text.replace(/&lt;/g, "<").replace(/&gt;/g, ">").replace(/&quot;/g, '"').replace(/&#39;/g, "'").replace(/&amp;/g, "&");
export const page = (text: unknown) => rich(new DOMParser().parseFromString(plain(text), "text/html").body).body;
const name = (value: unknown) => encodeURIComponent(String(value));

/** Why a community does not open, in the words the website uses for it. */
const closed = (error: unknown): Result | null => error instanceof Refused && (error.status === 403 || error.status === 404)
  ? { rows: [], status: "gate", extra: { code: error.status, reason: error.reason } } : null;

/** The buttons at the top of a community, which also hold its menus. */
const header = (ask: Ask, signal: AbortSignal) => bring(`/r/${name(ask.name)}/`, signal,
  ...["SubredditFeedPage", "SubredditHeader_", "CommunityJoinActions", "CustomFeedAddModal"].map(part => `faceplate-loader[name^="${part}"]`), "shreddit-subreddit-header-buttons");
const LEVELS: Record<string, RegExp> = { FREQUENT: /^all new posts/i, LOW: /^popular posts/i, OFF: /^off/i };

export const communities: Area = {
  stages: {
    async join(ask, signal) {
      // The page can be an old copy for a while after a change, and its button would then do the opposite.
      const [host, about] = await Promise.all([header(ask, signal), json(`/r/${name(ask.name)}/about.json`, signal).catch(() => null)]);
      const control = await need(() => { const found = deep(host, "shreddit-join-button"); return found?.shadowRoot?.querySelector("button") ? found : null; }, signal);
      const joined = about?.data?.user_is_subscriber;
      if (typeof joined === "boolean" && joined !== has(control, "subscribed")) { control.toggleAttribute("subscribed", joined); await wait(150); }
      return { target: has(control, "subscribed") === ask.value ? null : control.shadowRoot!.querySelector<HTMLElement>("button"), answers: ["UpdateSubredditSubscriptions"], names: String(ask.id) };
    },
    async favorite(ask, signal) {
      const host = await header(ask, signal);
      const found = await choose(() => deep(deep(host, "shreddit-subreddit-overflow-control")?.shadowRoot ?? document.createElement("i"), "button"), /favorite/i, signal);
      return { target: undoes(found) === ask.value ? null : found, answers: ["UpdateSubredditFavoriteState"], names: String(ask.id) };
    },
    async mute(ask, signal) {
      const answers = ["UpdateSubredditMuteSettings", "DeleteSubredditMuteSettings"];
      if (ask.value) {
        const modal = { subredditId: ask.id, prefixedName: `r/${ask.name}` };
        const target = await confirm("/svc/shreddit/subreddit-mute-modal", "shreddit-subreddit-mute-modal", open => open.openModal(modal), all => all.find(button => /^yes/i.test(words(button))), signal);
        return { target, answers, names: String(ask.id) };
      }
      const host = await header(ask, signal);
      const found = await choose(() => deep(deep(host, "shreddit-subreddit-overflow-control")?.shadowRoot ?? document.createElement("i"), "button"), /mute/i, signal);
      return { target: undoes(found) ? found : null, answers, names: String(ask.id) };
    },
    async level(ask, signal) {
      const host = await header(ask, signal);
      const found = await choose(() => deep(deep(host, "shreddit-notification-frequency-control")?.shadowRoot ?? document.createElement("i"), "button"), LEVELS[String(ask.value)] ?? /^$/, signal);
      return { target: found, answers: ["UpdateSubredditMuteAndNotificationLevelSettings"], names: String(ask.id) };
    },
  },

  reads: {
    /** The header of a community and what a person may do there. */
    async community({ name: which }, signal): Promise<Result> {
      try {
        const { data } = await json(`/r/${name(which)}/about.json`, signal);
        if (!data?.display_name) return { rows: [], status: "gate", extra: { code: 404 } };
        return { rows: [{
          k: "about", id: data.name, name: data.display_name, title: plain(data.title), text: plain(data.public_description), members: data.subscribers ?? 0, at: (data.created_utc ?? 0) * 1000,
          icon: link(plain(data.community_icon) || plain(data.icon_img)), banner: link(plain(data.banner_background_image) || plain(data.mobile_banner_image) || plain(data.banner_img)), color: data.primary_color || data.key_color || "",
          type: data.subreddit_type, nsfw: !!data.over18, quarantine: !!data.quarantine, joined: !!data.user_is_subscriber, favorite: !!data.user_has_favorited, muted: !!data.user_is_muted,
          level: String(data.notification_level ?? "").toUpperCase(), banned: !!data.user_is_banned, moderator: !!data.user_is_moderator, closed: !!data.restrict_posting && data.subreddit_type === "restricted" && !data.user_is_contributor,
          allows: data.submission_type ?? "any", images: !!data.allow_images, videos: !!data.allow_videos, polls: !!data.allow_polls, galleries: !!data.allow_galleries, flairs: !!data.link_flair_enabled, spoilers: !!data.spoilers_enabled,
          note: plain(data.submit_text).slice(0, 4000), wiki: data.wiki_enabled !== false,
        }] };
      } catch (error) { const answer = closed(error); if (answer) return answer; throw error; }
    },

    /** Description, rules and moderators, which the About page shows. */
    async about({ name: which }, signal): Promise<Result> {
      const part = <T>(ask: Promise<T>) => ask.catch(() => null);
      const [about, rules, team] = await Promise.all([part(json(`/r/${name(which)}/about.json`, signal)), part(json(`/r/${name(which)}/about/rules.json`, signal)), part(json(`/r/${name(which)}/about/moderators.json`, signal))]);
      if (!about && !rules) throw new Refused(0);
      const rows: Row[] = [];
      const text = page(about?.data?.description_html);
      if (text.length) rows.push({ k: "text", id: "text", body: text });
      (rules?.rules ?? []).forEach((rule: any, index: number) => rows.push({ k: "rule", id: `rule:${index}`, title: plain(rule.short_name), body: page(rule.description_html), kind: rule.kind }));
      for (const one of team?.data?.children ?? []) rows.push({ k: "person", id: `u/${one.name}`, name: one.name, icon: "", karma: 0 });
      return { rows };
    },

    /** The communities and custom feeds of the person who is signed in. */
    async mine(_, signal): Promise<Result> {
      const [joined, custom] = await Promise.all([html("/svc/shreddit/left-nav-communities-section", signal), html("/svc/shreddit/left-nav-multireddits-section", signal).catch(() => null)]);
      const list = (root: Document | null, tag: string): any[] => {
        const text = attr(root?.querySelector(tag), "initialstatejson");
        if (!text) return [];
        const value = JSON.parse(text);
        return Array.isArray(value) ? value : Object.values(value).find(Array.isArray) as any[] ?? [];
      };
      return { rows: [
        ...list(joined, "left-nav-communities-controller").filter(one => /^r\//.test(one.prefixedName ?? "")).map(one => ({ k: "community", id: one.id, name: one.prefixedName.slice(2), icon: link(one.styles?.icon64 || one.styles?.icon), text: "", weekly: 0, active: 0, joined: true, favorite: !!one.isFavorite })),
        ...list(custom, "left-nav-multireddits-controller").map(one => ({ k: "custom", id: one.path, name: one.displayName, path: one.path, icon: link(one.icon), favorite: !!one.isFavorited })),
      ] };
    },

    /** Communities to discover, under the headings the website puts them in. */
    async explore({ at }, signal): Promise<Result> {
      const root = await html(String(at), signal);
      const rows: Row[] = [];
      const seen = new Set<string>();
      for (const node of root.querySelectorAll('h3, community-recommendation, a[href^="/explore/"]')) {
        if (node.localName === "a") {
          const path = attr(node, "href");
          if (!/^\/explore\/[a-z0-9_]+(\/[a-z0-9_]+)*\/?$/.test(path) || !words(node) || seen.has(path)) continue;
          seen.add(path); rows.push({ k: "topic", id: path, name: words(node), path });
        } else if (node.localName === "h3") {
          const title = words(node);
          if (title && !node.closest("community-recommendation") && !seen.has(title)) { seen.add(title); rows.push({ k: "heading", id: `heading:${title}`, title }); }
        } else {
          const button = node.querySelector("shreddit-join-button");
          const id = attr(button, "subreddit-id") || (/t5_[a-z0-9]+/.exec(node.outerHTML)?.[0] ?? "");
          const title = (attr(button, "name") || words(node.querySelector("h4"))).replace(/^r\//, "");
          if (!id || !title || seen.has(id)) continue;
          seen.add(id);
          rows.push({ k: "community", id, name: title, icon: link(attr(node.querySelector("img"), "src")), text: words(node.querySelector("p:not(:has(faceplate-number)), h6, [data-testid*=description]")), weekly: number(attr(node.querySelector("faceplate-number"), "number")), active: 0, joined: has(button, "subscribed") });
        }
      }
      return { rows };
    },
  },
};
