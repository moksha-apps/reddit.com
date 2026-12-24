import type { Area, Result, Row } from "../area.ts";
import { attr, link, time, words } from "../dom.ts";
import { html, json } from "../transport.ts";
import { following } from "../posts.ts";
import { page, plain } from "./communities.ts";

export const inbox: Area = {
  reads: {
    /** What the bell shows. Each entry is one link with a picture, its words and a time. */
    async activity({ at }, signal): Promise<Result> {
      const root = await html(String(at), signal);
      const rows: Row[] = [];
      const seen = new Set<string>();
      for (const node of root.querySelectorAll("faceplate-timeago")) {
        const entry = node.closest("li, article, notification-item, [data-testid*=notification], a[href]");
        const target = entry?.matches("a[href]") ? entry : entry?.querySelector("a[href]");
        const address = link(attr(target, "href"));
        if (!entry || !address) continue;
        const id = attr(entry, "data-id") || attr(entry, "id") || `${new URL(address).pathname}:${attr(node, "ts")}`;
        if (seen.has(id)) continue;
        seen.add(id);
        const lines = [...entry.querySelectorAll("h2, h3, p, span")].filter(one => !one.children.length && !one.closest("faceplate-timeago")).map(words).filter((text, index, all) => text.length > 1 && all.indexOf(text) === index);
        rows.push({ k: "notice", id, path: new URL(address).pathname, icon: link(attr(entry.querySelector("img"), "src")), title: lines[0] ?? "", text: lines.slice(1).join(" ").slice(0, 400), at: time(attr(node, "ts")), fresh: /unread/i.test(entry.className) || entry.hasAttribute("unread") || !!entry.querySelector("[class*=unread]") });
      }
      return { rows, next: following(root) };
    },

    /** Messages and replies as the website's own JSON lists them. */
    async messages({ at }, signal): Promise<Result> {
      const answer = await json(String(at), signal);
      const rows: Row[] = (answer.data?.children ?? []).map(({ kind, data }: any) => ({
        k: "message", id: data.name, kind, title: plain(data.link_title || data.subject), subject: plain(data.subject), author: data.author ?? "", sub: data.subreddit ? `r/${data.subreddit}` : "", at: data.created_utc * 1000, fresh: !!data.new,
        path: String(data.context ?? "").split("?")[0], body: page(data.body_html), reply: kind === "t1",
      }));
      const after = answer.data?.after;
      const url = new URL(String(at), location.origin);
      if (after) url.searchParams.set("after", after);
      return { rows, next: after ? url.pathname + url.search : "" };
    },
  },
};
