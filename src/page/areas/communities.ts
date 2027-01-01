import type { Area, Result, Row } from "../area.ts";
import { attr, has, link, number, unwrap, words } from "../dom.ts";
import { rich } from "../rich.ts";
import { html, json, Refused } from "../transport.ts";

/** Reddit's JSON escapes the marks of HTML once more. */
export const plain = (text: unknown): string => typeof text !== "string" ? "" : text.replace(/&lt;/g, "<").replace(/&gt;/g, ">").replace(/&quot;/g, '"').replace(/&#39;/g, "'").replace(/&amp;/g, "&");
export const page = (text: unknown) => rich(new DOMParser().parseFromString(plain(text), "text/html").body).body;
const name = (value: unknown) => encodeURIComponent(String(value));

/** Why a community does not open, in the words the website uses for it. */
const closed = (error: unknown): Result | null => error instanceof Refused && (error.status === 403 || error.status === 404)
  ? { rows: [], status: "gate", extra: { code: error.status, reason: error.reason } } : null;

/** What a moderator looks after, in words. Reddit names the parts for its own settings pages. */
const DUTIES: Record<string, string> = { all: "Everything", posts: "Posts", flair: "Flair", wiki: "Wiki", mail: "Messages", access: "Members", config: "Settings", chat_config: "Chat", chat_operator: "Chat", community_chat: "Chat" };
const duties = (parts: unknown): string => {
  const known = Array.isArray(parts) ? [...new Set(parts.map(part => DUTIES[String(part)]).filter(Boolean))] as string[] : [];
  return known.includes("Everything") ? "Everything" : known.map((part, index) => index ? part.toLowerCase() : part).join(", ");
};

/** The reader's custom feeds, as the website lists them for a community or a person. */
const FOLDERS = "/svc/shreddit/custom-feed-add-modal?subredditId=";

export const communities: Area = {
  reads: {
    /** The custom feeds of the reader, and which of them hold the community or person with this id. */
    async folders({ id }, signal): Promise<Result> {
      const root = await html(FOLDERS + name(id), signal);
      unwrap(root);
      return { rows: [...root.querySelectorAll("custom-feed-list-item")].map(one => ({
        k: "custom", id: attr(one, "label"), path: attr(one, "label"), name: attr(one, "display-name"), icon: link(attr(one, "icon-src")), count: number(attr(one, "subreddit-count")), added: has(one, "added"),
      })) };
    },

    /** The header of a community and what a person may do there. */
    async community({ name: which, fresh }, signal): Promise<Result> {
      try {
        const { data } = await json(`/r/${name(which)}/about.json`, signal, fresh === true);
        if (!data?.display_name) return { rows: [], status: "gate", extra: { code: 404 } };
        return { rows: [{
          k: "about", id: data.name, name: data.display_name, title: plain(data.title), text: plain(data.public_description), members: data.subscribers ?? 0, here: data.accounts_active ?? data.active_user_count ?? 0, at: (data.created_utc ?? 0) * 1000,
          icon: link(plain(data.community_icon) || plain(data.icon_img)), banner: link(plain(data.banner_background_image) || plain(data.mobile_banner_image) || plain(data.banner_img)), color: data.primary_color || data.key_color || "",
          type: data.subreddit_type, nsfw: !!data.over18, quarantine: !!data.quarantine, joined: data.user_is_subscriber ?? null, favorite: data.user_has_favorited ?? null, muted: data.user_is_muted ?? null,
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
      const listed = Array.isArray(rules?.rules) ? rules.rules : null;
      (listed ?? []).forEach((rule: any, index: number) => rows.push({ k: "rule", id: `rule:${index}`, title: plain(rule.short_name), body: page(rule.description_html), kind: rule.kind }));
      for (const one of team?.data?.children ?? []) rows.push({ k: "person", id: `u/${one.name}`, name: one.name, icon: "", karma: 0, role: duties(one.mod_permissions) });
      // No rules and rules that could not be read are not the same.
      return { rows, extra: { rules: !!listed } };
    },

    /** One page of a community's wiki, in parts that begin at its headings so that a long one still fits. */
    async wiki({ at }, signal): Promise<Result> {
      try {
        const root = await html(String(at), signal);
        root.querySelectorAll('main [id^="toc"]').forEach(node => node.remove());
        const parts: { box: HTMLElement; size: number }[] = [];
        for (const node of [...(root.querySelector(".md.wiki") ?? root.querySelector("main .md, main .wiki-content"))?.childNodes ?? []]) {
          const last = parts[parts.length - 1];
          const size = (node.textContent ?? "").length;
          if (!last || last.size + size > 6000 || node instanceof Element && /^h[1-6]$/.test(node.localName) && last.size > 1500) parts.push({ box: document.createElement("div"), size: 0 });
          const part = parts[parts.length - 1]!;
          part.box.append(node);
          part.size += size;
        }
        const title = attr(root.querySelector("shreddit-title"), "title").replace(/^r\/\S+ Wiki:\s*/, "");
        return { rows: parts.map(({ box }, index) => ({ k: "text", id: `part:${index}`, body: rich(box).body })).filter(row => row.body.length), extra: { title } };
      } catch (error) { const answer = closed(error); if (answer) return answer; throw error; }
    },

    /** The pages of a community's wiki: the first one, and those it links to. */
    async wikiPages({ name: which }, signal): Promise<Result> {
      const start = `/r/${name(which)}/wiki/`;
      try {
        const root = await html(`${start}index/`, signal);
        const text = root.querySelector(".md.wiki") ?? root.querySelector("main .md, main .wiki-content");
        if (!text) return { rows: [] };
        const rows: Row[] = [{ k: "leaf", id: "leaf:index", name: "Start here", page: "index" }];
        const seen = new Set(["index"]);
        for (const one of text.querySelectorAll<HTMLAnchorElement>("a[href]")) {
          const at = new URL(attr(one, "href"), location.origin).pathname;
          if (!at.toLowerCase().startsWith(start.toLowerCase())) continue;
          const page = at.slice(start.length).replace(/\/$/, "");
          if (!/^[\w/-]+$/.test(page) || /^(pages|revisions|settings|edit|discussions)(\/|$)/.test(page) || seen.has(page.toLowerCase()) || !words(one)) continue;
          seen.add(page.toLowerCase());
          rows.push({ k: "leaf", id: `leaf:${page.toLowerCase()}`, name: words(one).slice(0, 120), page });
        }
        return { rows };
      } catch (error) { const answer = closed(error); if (answer) return answer; throw error; }
    },

    /** The communities and custom feeds of the person who is signed in. */
    async mine(_, signal): Promise<Result> {
      const [joined, custom] = await Promise.all([html("/svc/shreddit/left-nav-communities-section", signal), html("/svc/shreddit/left-nav-multireddits-section", signal).catch(() => null)]);
      // Null is a list that Reddit did not give. It is not the same as an empty one.
      const list = (root: Document | null, tag: string): any[] | null => {
        const text = attr(root?.querySelector(tag), "initialstatejson");
        if (!text) return null;
        const value = JSON.parse(text);
        return Array.isArray(value) ? value : Object.values(value).find(Array.isArray) as any[] ?? null;
      };
      const places = list(joined, "left-nav-communities-controller");
      const feeds = list(custom, "left-nav-multireddits-controller");
      return { extra: { communities: !!places, custom: !!feeds }, rows: [
        ...(places ?? []).filter(one => /^r\//.test(one.prefixedName ?? "")).map(one => ({ k: "community", id: one.id, name: one.prefixedName.slice(2), icon: link(one.styles?.icon64 || one.styles?.icon), text: "", weekly: 0, active: 0, joined: true, favorite: !!one.isFavorite })),
        ...(feeds ?? []).map(one => ({ k: "custom", id: one.path, name: one.displayName, path: one.path, icon: link(one.icon), favorite: !!one.isFavorited })),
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
          rows.push({ k: "community", id, name: title, icon: link(attr(node.querySelector("img"), "src")), text: words(node.querySelector("p:not(:has(faceplate-number)), h6, [data-testid*=description]")), weekly: number(attr(node.querySelector("faceplate-number"), "number")), active: 0, joined: has(button, "subscribed") || null });
        }
      }
      return { rows };
    },
  },
};
