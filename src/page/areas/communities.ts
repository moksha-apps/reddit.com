import type { Area, Ask, Result, Row } from "../area.ts";
import { bring, choose, confirm, mine, names, need, question, toggle, told, Unready } from "../controls.ts";
import { attr, all, deep, has, inside, link, number, wait, unwrap, words } from "../dom.ts";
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

/** The buttons at the top of a community, which also hold its menus. */
const header = (ask: Ask, signal: AbortSignal) => bring(`/r/${name(ask.name)}/`, signal,
  ...["SubredditFeedPage", "SubredditHeader_", "CommunityJoinActions", "CustomFeedAddModal"].map(part => `faceplate-loader[name^="${part}"]`), "shreddit-subreddit-header-buttons");
/** The reader's custom feeds, as the website lists them when a community or a person is to be put into one. */
const FOLDERS = "/svc/shreddit/custom-feed-add-modal?subredditId=";
const folder = (path: unknown) => { if (!/^\/user\/[\w-]+\/m\/\w+\/$/.test(String(path))) throw new Unready("missing"); return String(path); };
/** Both names of a community. Its header can carry either. */
const both = (ask: Ask) => [String(ask.id), `r/${name(ask.name)}`];
/** The button of the menu with this [tag] in a community's header. */
const button = (host: HTMLElement, tag: string) => () => deep<HTMLElement>(deep(host, tag)?.shadowRoot ?? document.createElement("i"), "button");
const LEVELS: Record<string, RegExp> = { FREQUENT: /^all new posts/i, LOW: /^popular posts/i, OFF: /^off/i };

export const communities: Area = {
  stages: {
    async join(ask, signal) {
      // The page can be an old copy for a while after a change, and its button would then do the opposite.
      const [host, about] = await Promise.all([header(ask, signal), json(`/r/${name(ask.name)}/about.json`, signal).catch(() => null)]);
      const control = await need(() => { const found = mine(all<HTMLElement>(host, "shreddit-join-button"), ...both(ask)); return found?.shadowRoot?.querySelector("button") ? found : null; }, signal);
      const joined = about?.data?.user_is_subscriber;
      if (typeof joined !== "boolean") throw new Unready("unclear");
      if (joined !== has(control, "subscribed")) { control.toggleAttribute("subscribed", joined); await wait(150); }
      return { holds: () => has(control, "subscribed") === joined && mine([control], ...both(ask)) === control, target: joined === ask.value ? null : control.shadowRoot!.querySelector<HTMLElement>("button"), answers: ["UpdateSubredditSubscriptions"], names: String(ask.id) };
    },
    async favorite(ask, signal) {
      const host = await header(ask, signal);
      const found = await choose(button(host, "shreddit-subreddit-overflow-control"), /favorite/i, both(ask), signal);
      return { ...toggle(found, ask.value), answers: ["UpdateSubredditFavoriteState"], names: String(ask.id) };
    },
    async mute(ask, signal) {
      const answers = ["UpdateSubredditMuteSettings", "DeleteSubredditMuteSettings"];
      if (ask.value) {
        const modal = { subredditId: ask.id, prefixedName: `r/${ask.name}` };
        // The question says which community it is about, in its words or in its own fields.
        const shows = (open: HTMLElement, card: HTMLElement) => { const said = words(card).match(/\br\/[\w-]+/gi) ?? []; return said.length ? said.every(one => one.toLowerCase() === modal.prefixedName.toLowerCase()) : names(open, ...both(ask)); };
        const ready = await confirm("/svc/shreddit/subreddit-mute-modal", "shreddit-subreddit-mute-modal", open => open.openModal(modal), shows, all => all.find(button => /^yes/i.test(words(button))), signal);
        return { ...ready, answers, names: String(ask.id) };
      }
      const host = await header(ask, signal);
      const found = await choose(button(host, "shreddit-subreddit-overflow-control"), /mute/i, both(ask), signal);
      return { ...toggle(found, false), answers, names: String(ask.id) };
    },
    async level(ask, signal) {
      const host = await header(ask, signal);
      const { item, holds } = await choose(button(host, "shreddit-notification-frequency-control"), LEVELS[String(ask.value)] ?? /^$/, both(ask), signal);
      const said = words(item);
      return { target: item, holds: () => holds() && words(item) === said, answers: ["UpdateSubredditMuteAndNotificationLevelSettings"], names: String(ask.id) };
    },
    /** Puts a community or a person into a custom feed, or takes them out. */
    async folder(ask, signal) {
      const path = folder(ask.at);
      const host = await bring(FOLDERS + name(ask.id), signal);
      const row = await need(() => [...host.querySelectorAll("custom-feed-list-item")].find(one => attr(one, "label") === path), signal);
      // Reddit's list never marks a person who is in a feed, and it can be a minute behind for a community. Without the
      // mark nothing proves there is something to take out.
      if (!ask.value && !has(row, "added")) throw new Unready("unclear");
      const target = await need(() => deep(row.shadowRoot ?? row, "custom-feed-add-button")?.shadowRoot?.querySelector<HTMLElement>("button"), signal, 12_000);
      return { target: has(row, "added") === ask.value ? null : target, holds: () => row.isConnected && has(row, "added") !== ask.value, answers: [ask.value ? "CustomFeedAddSubreddits" : "CustomFeedRemoveSubreddits"], names: String(ask.id) };
    },
    /** A new custom feed. A `value` of true keeps it from everybody else. */
    async makeFolder(ask, signal) {
      const host = await bring(`/svc/shreddit/custom-feed-create-modal?subredditIds=${name(ask.with ?? "")}`, signal);
      // Reddit moves the open question to the end of the page, out of the part that brought it.
      const made = host.querySelector("custom-feed-details-form");
      const only = () => { const found = document.querySelectorAll("custom-feed-details-form"); return found.length === 1 ? found[0] : null; };
      const form = await need(() => (made?.isConnected ? made : only())?.shadowRoot, signal, 12_000);
      const field = await need(() => deep<HTMLElement>(form, 'input[name="displayName"]'), signal);
      const secret = await need(() => deep<HTMLElement>(form, '[data-testid="private-toggle"]'), signal);
      if (told(secret, "aria-checked") !== !!ask.value) { secret.click(); await wait(200); }
      const target = await need(() => all<HTMLElement>(form, "button").find(one => /^(submit|create)/i.test(words(one))), signal);
      return {
        field, target, answers: ["CustomFeedCreate"], names: "",
        holds: () => secret.isConnected && attr(secret, "aria-checked") === String(!!ask.value),
        result: reply => {
          const path = JSON.parse(reply)?.data?.createMultireddit?.multireddit?.path;
          return typeof path === "string" && /^\/user\/[\w-]+\/m\/\w+\/?$/.test(path) ? path.replace(/\/?$/, "/") : "";
        },
      };
    },
    /** Reddit asks before it deletes. The applet has asked by then. */
    async deleteFolder(ask, signal) {
      const path = folder(ask.id);
      const host = await bring(path, signal, 'faceplate-loader[name^="CustomFeed"]', "custom-feed-header");
      const opener = await need(() => deep<HTMLElement>(host, 'button[aria-haspopup="true"]'), signal);
      const { item } = await choose(() => opener, /^delete/i, [path], signal);
      const { card, holds } = await question(item, () => item.click(), signal);
      const target = await need(() => all<HTMLElement>(card, "button").find(one => /^(yes, )?delete/i.test(words(one))), signal);
      return { target, holds: () => holds() && inside(target, card) && opener.isConnected && names(opener, path), answers: ["CustomFeedDelete"], names: path };
    },
  },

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
    async community({ name: which }, signal): Promise<Result> {
      try {
        const { data } = await json(`/r/${name(which)}/about.json`, signal);
        if (!data?.display_name) return { rows: [], status: "gate", extra: { code: 404 } };
        return { rows: [{
          k: "about", id: data.name, name: data.display_name, title: plain(data.title), text: plain(data.public_description), members: data.subscribers ?? 0, here: data.accounts_active ?? data.active_user_count ?? 0, at: (data.created_utc ?? 0) * 1000,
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
      for (const one of team?.data?.children ?? []) rows.push({ k: "person", id: `u/${one.name}`, name: one.name, icon: "", karma: 0, role: duties(one.mod_permissions) });
      return { rows };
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
          rows.push({ k: "community", id, name: title, icon: link(attr(node.querySelector("img"), "src")), text: words(node.querySelector("p:not(:has(faceplate-number)), h6, [data-testid*=description]")), weekly: number(attr(node.querySelector("faceplate-number"), "number")), active: 0, joined: has(button, "subscribed") || null });
        }
      }
      return { rows };
    },
  },
};
