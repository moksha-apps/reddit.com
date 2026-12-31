import test from "node:test";
import assert from "node:assert/strict";
import { writing } from "../src/page/areas/writing.ts";
import { viewer, account, sessionPhase } from "../src/page/identity.ts";
import { popularRows, POPULAR } from "../src/page/popular.ts";
import { story } from "../src/page/posts.ts";
import { guest, run } from "../src/page/read.ts";
import { areas } from "../src/page/areas/index.ts";
import { ahead, html, Refused } from "../src/page/transport.ts";

// A fixture goes through the same registry and publication path as the site readers.
const rows = Array.from({ length: 317 }, (_, index) => ({
  k: "remark", id: "comment-" + index, body: ["ह".repeat(900)],
}));
areas.push({ reads: {
  fixture: async () => ({ rows, next: "another-page" }),
  trimmed: async () => ({ rows: [{ k: "remark", id: "long", body: ["字".repeat(17_000)] }] }),
  delayed: async (_, signal, early) => {
    early({ rows: rows.slice(0, 1) });
    await Promise.resolve();
    return { rows: rows.slice(1, 2) };
  },
  refused: async () => { throw new Refused(429); },
} });

async function read(kind, at = "", current = () => "first", signal = new AbortController().signal) {
  const replies = [];
  await run(JSON.stringify({ kind, at }), signal, {
    publish(entries, { complete }) {
      assert.ok(Buffer.byteLength(JSON.stringify(entries)) < 200_000);
      assert.equal(entries[0].value.done, complete);
      replies.push(entries.map(entry => entry.value));
    },
  }, current);
  return replies;
}

test("identity distinguishes a missing page, redrawing account and confirmed sign-out", () => {
  const page = attrs => ({ querySelector: () => attrs && ({ getAttribute: key => attrs[key] ?? null }) });
  assert.equal(viewer(page(null)), undefined);
  assert.equal(account(page({})), null);
  const signedOut = attrs => ({ querySelector: () => ({
    getAttribute: key => attrs[key] ?? null, querySelector: selector => selector.includes("#login-button") ? {} : null,
  }) });
  assert.equal(account(signedOut({})), false);
  assert.equal(account(signedOut({ "logged-in-user-id": "previous" })), null);
  assert.equal(account(signedOut({ "user-logged-in": "true" })), null);
  assert.equal(account(page({ "user-logged-in": "true" })), null);
  assert.equal(account(page({ "user-logged-in": "false" })), false);
  assert.equal(account(page({ "user-logged-in": "true", "logged-in-user-id": "first" })), "first");
});

test("startup distinguishes a slow document from a mounted public shell and a site notice", () => {
  const doc = { readyState: "loading", querySelector: () => null };
  assert.equal(sessionPhase(doc), "pending");
  doc.querySelector = () => ({ getAttribute: () => null });
  assert.equal(sessionPhase(doc), "public");
  assert.equal(account(doc), null);
  doc.readyState = "interactive";
  doc.querySelector = () => null;
  assert.equal(sessionPhase(doc), "unavailable");
});

function guestFixture(t) {
  const origin = "https://www.reddit.com";
  let attrs = {};
  const shell = { getAttribute: name => attrs[name] ?? null, querySelector: () => null };
  const post = {
    localName: "shreddit-post", getAttribute: name => name === "id" ? "t3_public" : null,
    hasAttribute: () => false, querySelector: () => null, querySelectorAll: () => [],
  };
  globalThis.location = { origin };
  globalThis.document = { querySelector: name => name === "shreddit-app" && attrs ? shell : null };
  globalThis.DOMParser = class {
    parseFromString(text) {
      return { querySelector: () => null, querySelectorAll: name => name.startsWith("shreddit-post") && text === "posts" ? [post] : [] };
    }
  };
  t.after(() => { delete globalThis.document; delete globalThis.location; delete globalThis.DOMParser; });
  const requests = [];
  const page = { status: 200, body: "posts" };
  t.mock.method(globalThis, "fetch", async (path, options) => {
    requests.push({ path, options });
    return { ok: page.status === 200, status: page.status, url: origin + path, text: async () => page.body };
  });
  const load = async (at = "/svc/shreddit/community-more-posts/HOT/?name=test", kind = "posts", signal = new AbortController().signal) => {
    const replies = [];
    await guest(JSON.stringify({ kind, at }), signal, {
      publish(entries, { complete }) {
        assert.ok(complete);
        replies.push(entries.map(row => row.value));
      },
    });
    return replies;
  };
  return { load, requests, change: next => { attrs = next; }, page };
}

test("a public Reddit shell loads communities without account cookies", async t => {
  const { load, requests, change } = guestFixture(t);
  for (const at of [undefined, "/svc/shreddit/community-more-posts/NEW/?name=test"]) {
    const [[head, item]] = await load(at);
    assert.equal(head.status, "ok");
    assert.equal(item.id, "t3_public");
    const { options } = requests.at(-1);
    assert.equal(options.credentials, "omit");
    assert.equal(options.cache, "no-store");
    assert.equal(options.redirect, "error");
  }
  const pending = load();
  change({ "user-logged-in": "false" });
  assert.equal((await pending)[0][0].status, "ok");
  const delayed = load();
  change({ "user-logged-in": "true", "logged-in-user-id": "another" });
  assert.deepEqual(await delayed, []);
});

test("missing, ambiguous and private pages finish guest requests without fetching", async t => {
  const { load, requests, change } = guestFixture(t);
  for (const attrs of [null, { "logged-in-user-id": "previous" }, { "user-logged-in": "true" },
    { "user-logged-in": "true", "logged-in-user-id": "another" }]) {
    change(attrs);
    const [[head]] = await load();
    assert.equal(head.status, "unavailable");
    assert.equal(head.done, true);
  }
  change({});
  assert.equal((await load("/message/sent.json", "messages"))[0][0].status, "unavailable");
  for (const at of ["/message/sent.json", "/svc/shreddit/feeds/interest-home-feed?feed=for-you",
    "https://example.com/svc/shreddit/feeds/popular-feed?sort=BEST"]) {
    assert.equal((await load(at))[0][0].status, "error");
  }
  assert.equal(requests.length, 0);
});

test("a refused community request is reported once", async t => {
  const { load, requests, page } = guestFixture(t);
  page.status = 403;
  const [[head]] = await load();
  assert.equal(head.status, "error");
  assert.equal(head.code, 403);
  assert.equal(requests.length, 1);
});

function card(id, attributes = {}, hidden = "") {
  const values = {
    id: "t3_" + id, permalink: "/r/test/comments/" + id + "/example/", "post-title": "Post " + id,
    "comment-count": "7", score: "24", "vote-type": "upvote", ...attributes,
  };
  return {
    getAttribute: key => values[key] ?? null,
    hasAttribute: key => key in values,
    closest: selector => hidden && selector.includes(hidden) ? {} : null,
    querySelector: () => null,
    querySelectorAll: () => [],
  };
}

function popularFixture(t) {
  const fixture = guestFixture(t);
  fixture.change({ "user-logged-in": "false" });
  const cards = [];
  const main = { querySelectorAll: selector => selector === "shreddit-post" ? cards : [] };
  const shell = document.querySelector;
  document.querySelector = selector => selector === "main, [role=main]" ? main : shell(selector);
  document.readyState = "interactive";
  location.pathname = POPULAR;
  return { ...fixture, cards, popular: signal => fixture.load(POPULAR, "popular", signal) };
}

test("guest Popular reads deferred, visible cards in site order without any programmatic request", async t => {
  const { cards, requests, popular, load, change } = popularFixture(t);
  const pending = popular();
  cards.push(card("a"), card("a"), card("b", {}, "aside"), card("c", {}, "[hidden]"),
    card("d", {}, "shreddit-ad-post"), card("e", { permalink: "/r/test/comments/other/" }),
    card("f", { "user-logged-in": "true" }), card("g", { permalink: "https://www.reddit.com/r/test/comments/g/post/" }),
    card("h", { permalink: "https://example.com/r/test/comments/h/post/" }));
  const [[head, ...posts]] = await pending;
  assert.equal(head.status, "ok");
  assert.equal(head.next, "");
  assert.deepEqual(posts.map(post => post.id), ["t3_a", "t3_g"]);
  assert.equal(posts[1].path, "/r/test/comments/g/post/");
  assert.equal(posts[0].title, "Post a");
  assert.equal(posts[0].sub, "test");
  assert.equal(posts[0].score, 24);
  assert.equal(posts[0].vote, 0);
  assert.equal(posts[0].comments, 7);
  for (const attrs of [{}, { "user-logged-in": "false" }]) {
    change(attrs);
    const [[denied]] = await load("/svc/shreddit/feeds/popular-feed?sort=BEST");
    assert.equal(denied.status, "unavailable");
  }
  assert.equal(requests.length, 0);
});

test("Popular requires guest proof before reading rendered cards and stops at a bounded window", t => {
  const { cards, change } = popularFixture(t);
  change({});
  cards.push(card("a"));
  assert.deepEqual(popularRows(document), []);
  cards.push(card("b", { "user-logged-in": "false" }));
  assert.deepEqual(popularRows(document).map(row => row.id), ["t3_b"]);
  change({ "logged-in-user-id": "old" });
  assert.deepEqual(popularRows(document), []);
  change({ "user-logged-in": "false" });
  for (let index = 0; index < 50; index++) cards.push(card(String(index)));
  assert.equal(popularRows(document).length, 40);
});

test("Popular rechecks guest proof before publishing a completed read", async t => {
  const { cards, popular, change, requests } = popularFixture(t);
  cards.push(card("a"));
  const pending = popular();
  change({});
  assert.deepEqual(await pending, []);
  assert.equal(requests.length, 0);
});

test("Popular drops results after login, document replacement, navigation and cancellation", async t => {
  const { popular, requests, cards, change } = popularFixture(t);
  const original = document;
  for (const interrupt of [
    () => change({ "user-logged-in": "true", "logged-in-user-id": "new" }),
    () => { globalThis.document = { ...original }; },
    () => { location.pathname = "/login/"; },
    controller => controller.abort(),
  ]) {
    const controller = new AbortController();
    const pending = popular(controller.signal);
    interrupt(controller);
    cards.push(card("abc"));
    assert.deepEqual(await pending, []);
    cards.length = 0;
    globalThis.document = original;
    location.pathname = POPULAR;
    change({ "user-logged-in": "false" });
  }
  for (const pathname of ["/", "/r/test/", "/login/", "/r/popular/hot/"]) {
    location.pathname = pathname;
    const [[head]] = await popular();
    assert.equal(head.status, "unavailable");
  }
  assert.equal(requests.length, 0);
});

test("split Unicode rows retain order and the real continuation", async () => {
  let at = "";
  const actual = [];
  do {
    const [[head, ...items]] = await read("fixture", at);
    assert.equal(head.status, "ok");
    assert.ok(items.length > 0 && items.length <= 250);
    actual.push(...items);
    at = head.next;
  } while (at.startsWith("rest:"));
  assert.deepEqual(actual, rows);
  assert.equal(at, "another-page");
});

test("continuations refuse a different owner or reader and expire after eviction", async () => {
  const [[{ next }]] = await read("fixture");
  for (const [kind, owner] of [["fixture", "second"], ["delayed", "first"]]) {
    const [[head, ...items]] = await read(kind, next, () => owner);
    assert.equal(head.status, "stale");
    assert.equal(items.length, 0);
  }
  for (let i = 0; i < 7; i++) await read("fixture");
  assert.equal((await read("fixture", next))[0][0].status, "stale");
});

test("a cancelled or superseded read cannot publish a late answer", async () => {
  let current = "first";
  const pending = read("delayed", "", () => current);
  current = "second";
  const result = await pending;
  assert.equal(result.length, 1);
  assert.equal(result[0][0].done, false);
  const stop = new AbortController();
  const interrupted = read("delayed", "", () => "first", stop.signal);
  stop.abort();
  assert.equal((await interrupted).length, 1);
  assert.deepEqual(await read("delayed", "", () => null), []);
});

test("oversized bodies are marked incomplete and rate limits retain the status", async () => {
  const [[, comment]] = await read("trimmed");
  assert.equal(comment.cut, true);
  assert.deepEqual(comment.body, []);
  const [[head]] = await read("refused");
  assert.equal(head.status, "error");
  assert.equal(head.code, 429);
});

test("only the owner that prefetched a home feed can read it", async t => {
  const origin = "https://www.reddit.com";
  const home = "/svc/shreddit/feeds/interest-home-feed?feed=for-you";
  const signal = new AbortController().signal;
  let calls = 0;
  globalThis.location = { origin };
  globalThis.DOMParser = class { parseFromString(body) { return body; } };
  t.after(() => { delete globalThis.location; delete globalThis.DOMParser; });
  t.mock.method(globalThis, "fetch", async path => {
    const number = ++calls;
    return { ok: true, url: origin + path, text: async () => "result " + number };
  });
  let owner = "first";
  ahead(home, () => owner === "first");
  assert.equal(await html(home, signal), "result 1");
  assert.equal(calls, 1);
  ahead(home, () => owner === "first");
  const pending = html(home, signal);
  owner = "second";
  assert.equal(await pending, "result 3");
  ahead(home, () => owner === "second");
  owner = "guest";
  assert.equal(await html(home, signal), "result 5");
});

test("mail keeps the destination and folder cursor, and distinguishes failed reads from empty mail", async t => {
  const origin = "https://www.reddit.com";
  globalThis.location = { origin };
  globalThis.DOMParser = class { parseFromString() { return {}; } };
  t.after(() => { delete globalThis.location; delete globalThis.DOMParser; });
  const data = { name: "t4_test", author: "sender", dest: "recipient", subject: "One &amp; two", created_utc: 1234 };
  const replies = [
    { data: { children: [{ kind: "t4", data }], after: "t4_next" } },
    { data: { children: [] } },
    { error: "refused" },
  ];
  t.mock.method(globalThis, "fetch", async path => ({
    ok: true, url: origin + path, text: async () => JSON.stringify(replies.shift()),
  }));
  const [[head, item]] = await read("messages", "/message/sent.json");
  assert.equal(head.next, "/message/sent.json?after=t4_next");
  assert.equal(item.to, "recipient");
  assert.equal(item.title, "One & two");
  assert.equal((await read("messages", head.next))[0][0].status, "empty");
  assert.equal((await read("messages", "/message/unread.json"))[0][0].status, "error");
});

test("posting uses form limits and tags, and never assumes a missing form allows posting", async t => {
  const origin = "https://www.reddit.com";
  globalThis.location = { origin };
  const form = { getAttribute: key => key === "allowed-post-types" ? '["TEXT","GALLERY"]' : null,
    hasAttribute: key => key === "body-required" };
  const tags = { getAttribute: () => null, hasAttribute: key => key === "flairs-required",
    querySelector: selector => selector.includes("isBrandAffiliate") ? {} : null };
  let present = true;
  globalThis.DOMParser = class { parseFromString() {
    return { querySelector: selector => !present ? null : selector === "[allowed-post-types]" ? form
      : selector === "r-post-flairs-modal" ? tags : selector.includes("maxlength") ? { getAttribute: () => "180" } : null };
  } };
  t.after(() => { delete globalThis.location; delete globalThis.DOMParser; });
  t.mock.method(globalThis, "fetch", async path => ({ ok: true, url: origin + path, text: async () => "" }));
  const readForm = () => writing.reads.flairs({ name: "example" }, new AbortController().signal);
  const result = await readForm();
  assert.deepEqual(result.extra.types, ["TEXT", "GALLERY"]);
  assert.equal(result.extra.titleLimit, 180);
  assert.ok(result.extra.affiliate && result.extra.body && result.extra.required);
  present = false;
  const closed = await readForm();
  assert.equal(closed.status, "gate");
  assert.equal(closed.extra.affiliate, false);
});

test("news groups shared article URLs while retaining meaningful query parameters", () => {
  const article = "https://example.org/story?id=2";
  assert.equal(story(article + "&utm_medium=social#top"), article);
  assert.equal(story(article + "&fbclid=click"), article);
  assert.notEqual(story(article), story("https://example.org/story?id=3"));
  for (const url of ["", "https://reddit.com/a", "https://i.redd.it/a", "https://example.org/?utm_source=test", "file:///story"])
    assert.equal(story(url), "");
});

test("Popular wakes on a batch, coalesces mutations and releases observation on return or abort", async t => {
  const { popular, cards, change } = popularFixture(t);
  let listening = null;
  let subscriptions = 0;
  const previous = globalThis.MutationObserver;
  globalThis.MutationObserver = class {
    constructor(callback) { this.notify = callback; }
    observe(doc, options) {
      assert.equal(doc, document);
      assert.ok(options.subtree && options.childList);
      assert.ok(options.attributeFilter.includes("post-title"));
      subscriptions++;
      listening = this.notify;
    }
    disconnect() { listening = null; }
  };
  t.after(() => {
    if (previous === undefined) delete globalThis.MutationObserver;
    else globalThis.MutationObserver = previous;
  });
  const pending = popular();
  cards.push(card("first"));
  listening();
  assert.equal(listening, null);
  cards.push(card("second"));
  const [[head, ...rows]] = await pending;
  assert.equal(head.status, "ok");
  assert.deepEqual(rows.map(row => row.id), ["t3_first", "t3_second"]);
  assert.equal(subscriptions, 1);
  assert.equal(listening, null);
  cards.length = 0;
  const stop = new AbortController();
  const interrupted = popular(stop.signal);
  stop.abort();
  assert.equal(listening, null);
  assert.deepEqual(await interrupted, []);
  const signedIn = popular();
  change({ "user-logged-in": "true", "logged-in-user-id": "person" });
  listening();
  cards.push(card("private"));
  assert.deepEqual(await signedIn, []);
  assert.equal(listening, null);
});
