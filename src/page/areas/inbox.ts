import type { Area, Ready, Result, Row } from "../area.ts";
import { bring, need } from "../controls.ts";
import { attr, link, time, words } from "../dom.ts";
import { html, json } from "../transport.ts";
import { following } from "../posts.ts";
import { page, plain } from "./communities.ts";

const ACTIVITY = "/svc/shreddit/notifications-inbox-content/20/route";
const UNREAD = "rpl-inbox-row[selected]";

export const inbox: Area = {
  stages: {
    /** The site's own button that marks all activity as read. */
    async readAll(_, signal): Promise<Ready> {
      const host = await bring(ACTIVITY, signal, 'faceplate-loader[name^="NotificationsInbox"]', "mark-all-messages-read", UNREAD);
      const ready = { answers: ["MarkInboxAsRead"], names: "" };
      if (!host.querySelector(UNREAD)) return { target: null, ...ready };
      const button = await need(() => customElements.get("mark-all-messages-read") && host.querySelector<HTMLElement>("mark-all-messages-read button"), signal);
      return { target: button, ...ready };
    },
  },

  reads: {
    /** The number on the bell: what came in since the activity was last opened. */
    async bell(_, signal): Promise<Result> {
      const label = attr((await html("/svc/shreddit/header-action-item-inbox?render-mode=partial", signal)).querySelector("#notifications-inbox-button"), "aria-label");
      return { rows: [{ k: "bell", id: "bell", count: Number(/\d+/.exec(label)?.[0] ?? 0) }] };
    },

    /** What the bell opens. Each entry is one link with a picture, its words and a time. */
    async activity({ at }, signal): Promise<Result> {
      const root = await html(String(at), signal);
      const rows: Row[] = [];
      const seen = new Set<string>();
      for (const node of root.querySelectorAll("faceplate-timeago")) {
        const entry = node.closest("notification-item, li, article") ?? node.closest("a[href]");
        const target = entry?.matches("a[href]") ? entry : entry?.querySelector("a[href]");
        const address = link(attr(target, "href"));
        if (!entry || !address) continue;
        const id = attr(entry, "notification-id") || attr(entry, "id") || `${new URL(address).pathname}:${attr(node, "ts")}`;
        if (seen.has(id)) continue;
        seen.add(id);
        const lines = [...entry.querySelectorAll("h2, h3, p, span")].filter(one => !one.children.length && !one.closest("faceplate-timeago")).map(words).filter((text, index, all) => text.length > 1 && all.indexOf(text) === index);
        rows.push({ k: "notice", id, path: new URL(address).pathname, icon: link(attr(entry.querySelector("img"), "src")), title: lines[0] ?? "", text: lines.slice(1).join(" ").slice(0, 400), at: time(attr(node, "ts")), fresh: !!entry.querySelector(UNREAD) });
      }
      return { rows, next: following(root) };
    },

    /** Messages and replies as the website's own JSON lists them. An exchange shows its latest message. */
    async messages({ at }, signal): Promise<Result> {
      const answer = await json(String(at), signal);
      if (!Array.isArray(answer.data?.children)) throw new Error("No mail listing");
      const rows = answer.data.children.map((one: any) => {
        const latest = said(one).at(-1);
        return { ...letter(latest), id: one.data.name, thread: one.data.first_message_name || one.data.name, title: plain(one.data.link_title || one.data.subject) };
      });
      const after = answer.data?.after;
      const url = new URL(String(at), location.origin);
      if (after) url.searchParams.set("after", after);
      return { rows, next: after ? url.pathname + url.search : "" };
    },

    /** Every message of one exchange, oldest first. */
    async exchange({ id }, signal): Promise<Result> {
      const mark = /^t4_(\w+)$/.exec(String(id))?.[1];
      if (!mark) throw new Error("No such exchange");
      const answer = await json(`/message/messages/${mark}.json`, signal);
      if (!Array.isArray(answer.data?.children)) throw new Error("No mail listing");
      return { rows: answer.data.children.flatMap(said).map(letter) };
    },
  },
};

/** A message and the answers it carries, oldest first. */
const said = (one: any): any[] => [one, ...(one.data.replies?.data?.children ?? []).filter((reply: any) => reply?.data?.name)].sort((a, b) => a.data.created_utc - b.data.created_utc);

const letter = ({ kind, data }: any): Row => ({
  k: "message", id: data.name, kind, thread: data.first_message_name || data.name, title: plain(data.link_title || data.subject), subject: plain(data.subject), author: data.author ?? "", to: data.dest ?? "", sub: data.subreddit ? `r/${data.subreddit}` : "", at: data.created_utc * 1000, fresh: !!data.new,
  path: String(data.context ?? "").split("?")[0], body: page(data.body_html), reply: kind === "t1",
});
