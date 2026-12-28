import type { Area, Result, Row } from "../area.ts";
import { bring, mine, need, Unready } from "../controls.ts";
import { deep, has, link, wait } from "../dom.ts";
import { json, Refused } from "../transport.ts";
import { unblock } from "./settings.ts";
import { plain } from "./communities.ts";

export const profiles: Area = {
  stages: {
    async follow({ name, id, value }, signal) {
      // The card leaves its mark out both when nobody is followed and when it does not know, so the account itself is asked.
      const [host, about] = await Promise.all([bring(`/svc/shreddit/user-hover-card/${encodeURIComponent(String(name))}`, signal), json(`/user/${encodeURIComponent(String(name))}/about.json`, signal).catch(() => null)]);
      const control = await need(() => mine([...host.querySelectorAll<HTMLElement>("follow-button")], String(id), `u/${name}`), signal, 3000).catch(error => { throw error instanceof Unready && error.reason === "unclear" ? error : new Unready("missing"); });
      const now = about?.data?.subreddit?.user_is_subscriber;
      if (typeof now !== "boolean" || about.data.id && `t2_${about.data.id}` !== id && about.data.subreddit.name !== id) throw new Unready("unclear");
      if (now !== has(control, "is-followed")) { control.toggleAttribute("is-followed", now); await wait(150); }
      const target = await need(() => deep<HTMLElement>(control, `[slot="button-${now ? "unfollow" : "follow"}"] button`), signal);
      return { target: now === value ? null : target, holds: () => target.isConnected && has(control, "is-followed") === now, answers: ["UpdateProfileFollowState"], names: String(id) };
    },
    /** Reddit blocks at the first press here, so the applet asks before it prepares this. */
    async block({ name, id, value }, signal) {
      const answer = { answers: ["UpdateRedditorBlockState"], names: String(id) };
      // The page of a blocked account has no such button, so the way back is the list in the settings.
      if (!value) {
        const target = await unblock(String(name), signal);
        // The list can miss someone, so only Reddit's own word on this person counts as "not blocked".
        if (!target && (await json(`/user/${encodeURIComponent(String(name))}/about.json`, signal)).data?.is_blocked !== false) throw new Unready("slow");
        return { ...answer, target };
      }
      const host = await bring(`/user/${encodeURIComponent(String(name))}/`, signal, 'shreddit-async-loader[bundlename="user_blocking"]');
      const control = await need(() => mine([...host.querySelectorAll<HTMLElement>("user-blocking")], String(id), `u/${name}`), signal, 3000).catch(error => { throw error instanceof Unready && error.reason === "unclear" ? error : new Unready("missing"); });
      const target = await need(() => { const found = deep<HTMLElement>(control, "li div"); return found && customElements.get("user-blocking") ? found : null; }, signal);
      return { ...answer, target, holds: () => target.isConnected };
    },
  },

  reads: {
    /** Who is signed in, asked from Reddit and not from the page, which still shows the last person after a change elsewhere. */
    async me(_, signal): Promise<Result> {
      // Reddit refuses this address to someone who is signed out.
      const me = await json("/api/me.json", signal).then(answer => answer.data, reason => {
        if (reason instanceof Refused && (reason.status === 401 || reason.status === 403)) return null;
        throw reason;
      });
      // Any other answer without a person says nothing about who is signed in.
      if (me !== null && !me?.id) throw new Unready("unclear");
      return { rows: [{ k: "me", id: me ? `t2_${me.id}` : "nobody", icon: link(plain(me?.snoovatar_img) || plain(me?.icon_img)), karma: me?.total_karma ?? (me?.link_karma ?? 0) + (me?.comment_karma ?? 0) }] };
    },
    async person({ name }, signal): Promise<Result> {
      const base = `/user/${encodeURIComponent(String(name))}`;
      let about: any;
      try { about = (await json(`${base}/about.json`, signal)).data; }
      catch (error) {
        if (error instanceof Refused && (error.status === 403 || error.status === 404)) return { rows: [], status: "gate", extra: { code: error.status } };
        throw error;
      }
      if (about?.is_suspended === true) return { rows: [], status: "gate", extra: { reason: "suspended" } };
      if (!about?.name || !about.id) return { rows: [], status: "gate" };
      const place = about.subreddit ?? {};
      const rows: Row[] = [{
        k: "profile", id: `t2_${about.id}`, name: about.name, place: place.name ?? "", title: plain(place.title), text: plain(place.public_description), at: (about.created_utc ?? 0) * 1000,
        icon: link(plain(about.snoovatar_img) || plain(about.icon_img)), banner: link(plain(place.banner_img)), karma: about.total_karma ?? 0, posts: about.link_karma ?? 0, comments: about.comment_karma ?? 0,
        followers: place.subscribers ?? 0, followed: !!place.user_is_subscriber, blocked: !!about.is_blocked, chats: about.accept_chats !== false, follows: about.accept_followers !== false, admin: !!about.is_employee, nsfw: !!place.over_18,
      }];
      const won = await json(`${base}/trophies.json`, signal).catch(() => null);
      (won?.data?.trophies ?? []).slice(0, 60).forEach((one: any, index: number) => rows.push({ k: "trophy", id: `trophy:${index}`, name: plain(one.data?.name), icon: link(plain(one.data?.icon_70)), text: plain(one.data?.description) }));
      return { rows };
    },
    /** The communities somebody looks after. Reddit does not say it for everybody, and then there is nothing to show. */
    async moderates({ name }, signal): Promise<Result> {
      const found = await json(`/user/${encodeURIComponent(String(name))}/moderated_subreddits.json`, signal).catch(() => null);
      const rows: Row[] = [];
      for (const one of Array.isArray(found?.data) ? found.data : []) {
        const called = String(one?.sr ?? one?.display_name ?? "");
        if (/^\w{2,30}$/.test(called) && one.name) rows.push({ k: "community", id: String(one.name), name: called, icon: link(plain(one.community_icon) || plain(one.icon_img)), text: "", weekly: 0, members: Number(one.subscribers) || 0, joined: null, favorite: false, muted: false });
      }
      return { rows: rows.slice(0, 20) };
    },
  },
};
