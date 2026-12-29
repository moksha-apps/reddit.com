import type { Area, Result, Row } from "../area.ts";
import { Unready } from "../controls.ts";
import { link } from "../dom.ts";
import { json, Refused } from "../transport.ts";
import { plain } from "./communities.ts";

export const profiles: Area = {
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
        followers: place.subscribers ?? 0, followed: place.user_is_subscriber ?? null, blocked: about.is_blocked ?? null, follows: about.accept_followers !== false, admin: !!about.is_employee, nsfw: !!place.over_18,
      }];
      const won = await json(`${base}/trophies.json`, signal).catch(() => null);
      const earned: any[] | null = Array.isArray(won?.data?.trophies) ? won.data.trophies : null;
      earned?.slice(0, 60).forEach((one: any, index: number) => rows.push({ k: "trophy", id: `trophy:${index}`, name: plain(one.data?.name), icon: link(plain(one.data?.icon_70)), text: plain(one.data?.description) }));
      // Without this mark, a list that did not load would look like a person who earned nothing.
      return earned ? { rows } : { rows, extra: { trophies: false } };
    },
    /** The communities somebody looks after. Reddit does not say it for everybody, and then there is nothing to show. */
    async moderates({ name }, signal): Promise<Result> {
      const found = await json(`/user/${encodeURIComponent(String(name))}/moderated_subreddits.json`, signal).catch(() => null);
      const rows: Row[] = [];
      for (const one of Array.isArray(found?.data) ? found.data : []) {
        const called = String(one?.sr ?? one?.display_name ?? "");
        if (/^\w{2,30}$/.test(called) && one.name) rows.push({ k: "community", id: String(one.name), name: called, icon: link(plain(one.community_icon) || plain(one.icon_img)), text: "", weekly: 0, members: Number(one.subscribers) || 0, joined: null });
      }
      return { rows: rows.slice(0, 20) };
    },
  },
};
