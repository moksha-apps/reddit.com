# How the Reddit website works

Problem ID: reddit-applet
Problem: Build a new Reddit applet from scratch on the Moksha platform
Spirit animal: 🦝 Raccoon

## Current integration

The page adapter can press exact post and comment controls on behalf of a verified reader. It uses the loaded Home card when possible and the item’s own page otherwise. Unsupported changes still require a deliberate visit. See [the product guide](../SPEC.md) and [verification record](verification.md).

### Identity and reading

[Identity](../src/page/identity.ts) checks the outer page's sign-in flag and account ID. An absent flag alone proves neither an owner nor sign-out. A public shell can support guest reading before the login control mounts. The applet covers private content as soon as proof lapses. It can cross-check the session through the [profile reader](../src/page/areas/profiles.ts) and waits for a complete identity reply.

Signed-in lists can use the browser session and matching prefetched results. Guest Popular reads up to 40 rows already on the public page. It can encounter an app prompt, a sign-in request or a restriction instead of posts. Other guest reads can receive HTTP 403. [Transport](../src/page/transport.ts) omits credentials and rejects redirects and cache reuse on anonymous requests. It handles HTTP 429 and Retry-After before reading a response body. A missing delay supplies no reliable wait time.

- [Posts](../src/page/posts.ts) looks for a primary post image, a preview or a responsive image, with other images in the media container as fallbacks. Link previews also look for thumbnails and `img[data-link-preview-image]`. These are reader choices. An image alone proves neither its owner nor its warning state.
- [Search](../src/page/areas/search.ts) uses title anchors and navigation links outside rich text. It excludes links in `[id*="rtjson"]` and `.md` for posts and in `[id^="search-comment-t1_"]` for comments. A comment needs its own matching link. Conflicting destinations produce an uncertain row. A later unambiguous result can replace it. Search suggestions use community results, separate from the phone's joined list and recents.
- [Discussion reading](../src/page/areas/reading.ts) accepts a More partial only for the current post under `/svc/shreddit/more-comments/`, with one nonempty cursor and a missing or POST method. It submits a form for replies. The historical samples below do not establish every current method or guest response. Without a usable continuation the reader can open Reddit.
- Missing rules mean unknown availability. A redirect that worked in a signed-in browser can fail on a public read. Related communities and bookmarks have no verified separate fields. Current activity, moderator permissions, moderated communities, total karma and full message exchanges need live confirmation.
- Membership, favorite, mute and block facts expire after ten minutes. A valid profile ID can expose a Chat link without proving that the recipient accepts chat. The Inbox count requires foreground proof and opt-in. A failed or unreadable bell response resets the time check so a later eligible read can try again.

### Offline eligibility

Feed order and content checks use different reads. A private listing can supply candidate IDs. For each one the applet requests the CommentsPage partial under `/svc/shreddit/partial-feed-post/` without credentials. A successful status alone cannot authorize storage.

[Eligibility](../src/page/eligible.ts) checks the exact post, community, completeness, gate structure, warning values, deletion markers and moderation state. Ad ancestry, crossposts, extra posts, restrictions and adult flags can exclude the item. Missing or conflicting evidence can yield an unclear result. A positive spoiler stays covered. Only ordinary link posts have established that absent warning flags on a complete post mean false. Other types, gates and removal responses still need live checks. A refusal without evidence of the cause counts as unchecked.

The reader can omit the full body to fit a 46,000-byte record. If the shortened record is still too large, the post stays out. The [copy rules](../SPEC.md#keeping-feeds-for-offline-reading) cover the payload budget, free space, replacement and offline access. In particular, a size omission alone can reduce the picture count without reducing the post count.

### Vote evidence on 29 December 2026

Four neutral cards on the loaded signed-in page each had one `rpl-action-bar` and one nested `shreddit-vote-animations` with matching post IDs. The holder had an empty `logged-in` attribute. The post lacked `vote-type`. Each direction had one enabled button with the corresponding action and `aria-pressed="false"`. There were no equivalent arrows in the light DOM.

Those observations establish the layout of neutral post controls only. A historical operation or an action shown by an older page does not establish support for another state or the current phone layout.

### Item actions

[Targets](../src/page/targets.ts) checks the signed-in page, item ID, permalink and matching control. [The command](../src/page/stage.ts) rechecks these at each input. A list result that has no live matching control can use the post’s own page in the separate action context. The applet offers the original page if it still cannot identify the control.

| Action | Control and baseline | Independent check |
| --- | --- | --- |
| Post vote | Both arrows in the post toolbar and the current vote must agree. Only the selected or requested direction is pressed. | The same post and owner on a fresh page with the expected arrows and vote attribute. |
| Comment vote | One comment, its permalink, post ID and matching action row. Both arrows must agree with the row. | The same comment and parent post with the expected vote on the action row. |
| Save or remove | One item menu with the current saved state. The named trigger must open a matching Save or Remove choice inside the menu or its uniquely referenced popover. | The corresponding saved attribute on the same item menu and owner. |
| Follow or stop following replies | The matching Follow or Unfollow choice in the item menu. | The corresponding followed attribute on that menu and owner. |
| Join or leave | One matching community header and a fresh membership flag. | The exact community and signed-in viewer in a fresh about and account read. |
| Plain comment or reply | An empty editor for the exact post and optional parent, followed by one named submit button. | A new ID in the matching successful comment response after the press. The post, parent, author and text must agree. |

The independent read bypasses prefetched HTML and the browser cache. An optimistic DOM change cannot confirm a submission. [Actions](../src/main/java/applet/Actions.kt) records each attempt before dispatch. A missing or contradictory result stays unresolved. Checking the item and marking the earlier attempt reviewed never sends the action again. See [verification](verification.md) for the directions actually exercised.

The [reply command](../src/page/replies.ts) uses the site's own editor. It never builds a form request or reads outgoing request bodies. The [target checks](../src/page/replyTarget.ts) reject an unrelated editor, changed parent or existing draft. A missing result stays unconfirmed. Review fetches the exact discussion and lists only this reader's visible replies to the same parent. An older identical comment cannot confirm the attempt.

## Historical site observations

The desktop notes below describe signed-in www.reddit.com on 24 December 2026 at 1280 × 900. The [mobile notes](#what-the-phone-website-does-differently) record later differences on that build. Historical operations and controls describe the website and earlier implementation. They do not establish current applet support or authorize sending a request.

Words used in the tables:

- **Native** means the earlier applet drew it.
- **Site** means the earlier applet opened the website's own page or dialog.
- **Drop** records a limitation of that implementation.
- **Run** means the request was sent and the reply was read. **Seen** means the shape was read from the site's code or markup and never sent.

## What the applet must respect

1. The signed-in account's identity and feed are private. Never copy a username, account id, feed row or token into a document, a log, a commit or a screenshot. Use r/test, r/programming, r/Kotlin, r/androiddev and r/AskReddit as examples.
2. The site refuses some requests on purpose. JSON post listings return 403, and so do command-line downloads of its scripts. Do not work around a refusal.
3. CAPTCHA, SMS codes, email codes and phone prompts belong to the person. The applet shows the real page for them.
4. Never repeat a write whose result is unknown. Read the state again instead.
5. Spending money stays on the site: awards, Premium, advertising and paid subscriptions.
6. Account deletion, password, email, phone, passkey and two-factor pages stay on the site.

## How a page is built

The site is server-rendered HTML with Lit web components. There is no page-wide JSON. Data sits in three places:

| Place | Example | Use |
| --- | --- | --- |
| Element attributes | `shreddit-post[score]` | Posts, comments, communities |
| Element children in named slots | `[slot="text-body"]` | Rich text, media, flair |
| JSON inside an attribute | `[initialstate]`, `[initialstatejson]` | Settings, joined communities, custom feeds |

Many blocks arrive later through `faceplate-partial[src]`. Its `loading` attribute says when: `lazy` near the viewport, `action` on a click, `programmatic` when a script asks, `preload` at once. A partial is fetched with `Accept: text/vnd.reddit.partial+html, text/html;q=0.9`. Without that header the same address returns a full page of about 360 KB.

Class names are utility classes and change often. Select by tag, attribute, slot, `id` pattern, `data-testid` or `noun`. The five-letter hashes in `/svc/shreddit/partial/<hash>/…` change with every release and those addresses are signed. Read them from the page and never store them.

### Traps

- **Most comments are inside a `<template>`.** The comment reply holds only the first few `shreddit-comment` elements in the document. The rest are in `template#deferred-comments`, which `querySelectorAll` does not enter. One thread showed 6 comments to a plain query and had 34. Read `template.content` too.
- **Comment replies are large.** 34 comments took 1.2 MB of HTML and 100 comments took 3 MB, both uncompressed. Parsing 1.2 MB took 13 ms on a desktop and will take longer on a phone. Send only the extracted fields to Kotlin.
- **A community's first page has about three posts** in 650 KB of HTML. The next ones come from the paging request.
- **Ads are `shreddit-ad-post`.** Select `shreddit-post` and skip `shreddit-ad-post`.
- **Search results do not use `shreddit-post`.** They have their own markup. See [search](#search).
- **`/r/all/` redirects to `/`.** `/best/communities/1/` redirects to `/explore/`.
- **Some addresses answer 200 with an empty page:** `/notifications/messages`, `/settings/email`, `/communities/best/1/`, `/topics/a-1/`, `/coins`, `/following`, `/watch`, and a community that does not exist. A status of 200 is not proof of content.
- **Community typeahead returns adult communities** even when they were not asked for. Each result carries `isNsfw`.
- **An unknown GraphQL operation or a wrong input answers 500** with the text `Internal Server Error`. It does not say which field was wrong.
- **Timestamps differ.** Posts and comments use `2026-12-24T10:22:49.714000+0000`. JSON endpoints use seconds since 1970.

## Reading a post

`shreddit-post` attributes:

`id` (`t3_…`), `post-title`, `permalink`, `content-href`, `author`, `author-id`, `subreddit-name`, `subreddit-prefixed-name`, `subreddit-id`, `score`, `comment-count`, `award-count`, `upvote-ratio`, `created-timestamp`, `post-type`, `domain`, `icon`, `view-context`, `post-language`, `is-crosspostable`, `is-embeddable`, `item-state`, `moderation-verdict`, `user-logged-in`.

| Part | Where |
| --- | --- |
| Body text | `[slot="text-body"]`, element `#<post id>-post-rtjson-content` |
| Flair | `shreddit-post-flair` in `[slot="post-flair"]` |
| Locked, pinned, archived | `shreddit-status-icons` |
| Archived or removed notice | `[slot="post-archived-banner"]`, `[slot="post-removed-banner"]` |
| Current vote | The `vote-type` attribute on `shreddit-post`. It was `upvote` after an upvote and absent with no vote. `downvote` is expected and was not read. A live page also has `aria-pressed` on `button[upvote]` and `button[downvote]` in the post's shadow root |
| Saved, followed | Empty attributes `is-post-saved` and `is-post-followed` on `shreddit-post-overflow-menu`. Absent means no. Both were checked in a feed and on a post page. The marker for hidden was not read |

| `post-type` | Media |
| --- | --- |
| `text` | None. The body is in `text-body` |
| `image` | `[slot="post-media-container"] img#post-image` with `srcset`, `width` and `height`. The full picture is in `zoomable-img img`, on `i.redd.it` |
| `gallery` | `gallery-carousel li[slot^="page-"]`. The first pages use `src` and `srcset`. Later pages use `data-lazy-src` and `data-lazy-srcset`. Each `img` has `width` and `height`. A caption is in `figcaption` when there is one |
| `video` | `shreddit-player` with `src` (HLS), `packaged-media-json` (MP4 files by size), `caption-url` (WebVTT) and an `img[slot="poster"]` |
| `link` | `[slot="thumbnail"] a[href]` with a preview picture. `domain` names the site |
| `poll` | `shreddit-post-poll` with the vote count, the options and each option's votes |
| `crosspost` | Not opened yet. The original post is nested in the card |

Media hosts: `i.redd.it`, `preview.redd.it`, `external-preview.redd.it`, `v.redd.it`, `styles.redditmedia.com`, `www.redditstatic.com`, `a.thumbs.redditmedia.com`, `b.thumbs.redditmedia.com`. Preview addresses are signed. Use one of the sizes in `srcset` and never build another.

## Feeds

| Screen | Address | Decision |
| --- | --- | --- |
| Home, For You | `/` | Native |
| Home, Following | `/`, second tab. The paging request has `feed=` | Native |
| Popular | `/r/popular/` | Native |
| News | `/news/` | Native |
| Community | `/r/<name>/` with `best`, `hot`, `new`, `top/?t=`, `rising` | Native |
| Custom feed | `/user/<name>/m/<feed>/` | Native |
| Explore | `/explore/` | Native |
| Answers | `/answers/` | Site |
| Profile lists | `/user/<name>/` and the pages in [profiles](#profiles) | Native |

`t` is `hour`, `day`, `week`, `month`, `year` or `all`.

`shreddit-feed[reload-url]` gives the feed's own address. The next page is in the last `faceplate-partial[src]` of each reply:

- Community: `/svc/shreddit/community-more-posts/<sort>/?after=<cursor>&t=DAY&name=<name>&adDistance=…&ad_posts_served=…&navigationSessionId=<uuid>&feedLength=…`
- Home: `/svc/shreddit/feeds/interest-home-feed?after=<cursor>&distance=…&cursor=…&feed=for-you&…`

Follow the address the reply gives. Do not assemble one. `/r/popular/` and `/news/` send no posts in the first HTML and put them in a deferred partial.

The site also has a card or compact view (`?feedViewType=cardView|compactView`, saved as `postFeedLayout`).

## Post and comments

A post page is `/r/<name>/comments/<id>/<slug>/`. One comment is `/r/<name>/comments/<id>/comment/<comment id>/`.

| Request | Result |
| --- | --- |
| `GET /svc/shreddit/comments/r/<name>/t3_<id>?render-mode=partial` with an optional `sort` | Run. The comment tree. It took 1.3 s |
| `POST` to the `src` of `#top-level-more-comments-partial` | Run. The next comments at the top level, about 10 in 290 KB |
| `POST` to the `src` of `.more-comments-partial` | Run. The replies under one comment, about 10 in 260 KB |
| `GET /svc/shreddit/comment/t1_<id>?depth=…&subredditName=…` | Run. One comment, which the site uses after an edit |

Both `POST` requests are form encoded. They send every hidden `input` in the partial, which is `cursor`, plus `csrf_token`. The `src` carries `startingDepth`, `commentParentPositions`, `commentPositionOffset` and `comments-remaining`. Without a cursor there are no more comments.

The site's code names these comment sorts: `CONFIDENCE` (shown as Best), `TOP`, `NEW`, `CONTROVERSIAL`, `OLD`, `QA` and `LIVE`. Only `sort=top` was sent.

`shreddit-comment` attributes: `thingid` (`t1_…`), `parentid`, `postid`, `author`, `avatar`, `created`, `score`, `depth`, `permalink`, `content-type`, `comment-position`, `comment-parent-positions`, `is-op`, `reload-url`.

| Part | Where |
| --- | --- |
| Body | `#<comment id>-comment-rtjson-content` |
| Vote | `shreddit-comment-action-row[vote-state]`, with `score` |
| Moderator, OP and other badges | `shreddit-comment-badges`, `shreddit-comment-author-modifier-icon` |
| Author flair | `author-flair-event-handler` and the flair next to the name |
| Continue this thread | `[slot="more-comments-permalink"] a` |
| Menu | `shreddit-overflow-menu`, with `author-id`, `permalink` and state |

Body HTML uses paragraphs, headings, bold, italic, strikethrough, superscript, links, bullet and number lists, quotes, inline code, code blocks, tables, spoilers, pictures and GIFs. A comment can also hold a picture.

## Writing

### One request for most writes

```
POST /svc/shreddit/graphql
Accept: application/json
Content-Type: application/json

{"operation":"<name>","variables":{…},"csrf_token":"<csrf_token cookie>"}
```

The earlier checks counted a response as successful when it had status 200 with an empty outer `errors` list and `data.<field>.ok` equal to `true`. `<field>` is the operation name with a small first letter. Several replies also return the new state, such as `voteState`. The page can read the `csrf_token` cookie. Only stored operation names are accepted.

| Action | Operation and input | Checked |
| --- | --- | --- |
| Vote on a post | `UpdatePostVoteState {input:{postId, voteState}}` with `UP`, `DOWN`, `NONE` | Run |
| Vote on a comment | `UpdateCommentVoteState {input:{commentId, voteState}}` | Run |
| Save a post | `UpdatePostSaveState {input:{postId, saveState}}` with `SAVED`, `NONE` | Run |
| Save a comment | `UpdateCommentSaveState {input:{commentId, saveState}}` | Run |
| Hide a post | `UpdatePostHideState {input:{postId, hideState}}` with `HIDDEN`, `NONE` | Run |
| Follow a post | `UpdatePostFollowState {input:{postId, followState}}` with `FOLLOWED`, `UNFOLLOWED` | Run |
| Follow a comment | `UpdateCommentFollowState {input:{commentId, followState}}` | Run |
| Join or leave | `UpdateSubredditSubscriptions {input:{inputs:[{subredditId, subscribeState}]}}` with `SUBSCRIBED`, `NONE` | Run |
| Favourite a community | `UpdateSubredditFavoriteState {input:{subredditId, favoriteState}}` | Run with `NONE`. The other value is `FAVORITED` |
| Community notifications | `UpdateSubredditMuteAndNotificationLevelSettings {input:{subredditId, subredditNotificationLevel}}` with `LOW`. The settings page also sends `isUpdateFromSubredditEnabled` and `isSubredditUpdatesInterestingPostEnabled` | Run |
| Mute a community | `UpdateSubredditMuteSettings {input:{subredditId}}`, undone by `DeleteSubredditMuteSettings` | Seen |
| Follow a person | `UpdateProfileFollowState {input:{accountId, state}}` with `FOLLOWED`, `NONE` | Run |
| Block a person | `UpdateRedditorBlockState {input:{redditorId, blockState}}` with `BLOCKED`, `NONE` | Seen |
| Delete a post | `DeletePost {input:{postId}}` | Run |
| Delete a comment | `DeleteComment {input:{commentId}}` | Run |
| Edit a post's body | `UpdatePost {input:{postId, content:{richText}}}` | Run |
| Edit a comment | `UpdateComment {input:{commentId, content:{richText}}}` | Run |
| Mark spoiler | `UpdatePostSpoilerState {input:{postId, spoilerState}}` with `SPOILER`, `NONE` | Run |
| Mark adult | `UpdatePostNsfwState {input:{postId, nsfwState}}` with `NSFW`, `NONE` | Run with `NONE` |
| Reply notifications on own post | `UpdatePostSendRepliesState {input:{postId, sendRepliesState}}` with `SEND`, `DO_NOT_SEND` | Run |
| Change post flair | `UpdatePostFlair`, `ClearPostFlair` | Seen |
| Show fewer from a community | `UpdateRecommendationPreferences {dislikedSubredditPreference:{action, subredditId}}` | Run |
| Make a share link | `CreateShareUrl {input:{url}}` returns `/r/<name>/s/<code>` | Run |
| Make a custom feed | `CustomFeedCreate {input:{displayName, descriptionMd, visibility, subredditIds}}` with `PRIVATE`. Returns `path` | Run |
| Add to or remove from a custom feed | `CustomFeedAddSubreddits`, `CustomFeedRemoveSubreddits {label, subredditIds}` | Seen |
| Message moderators | `SendMessageToSubreddit {body, subject, subredditId}` | Seen |
| Save, change or delete a draft | `CreateDraft`, `UpdateDraft`, `DeletePostDraft {draftId}` | Seen |

`richText` is a string holding the JSON form of Reddit's rich text:

```
{"document":[{"e":"par","c":[{"e":"text","t":"Hello"}]}]}
```

`ConvertMarkdownToRTJSON {markdown}` turns Markdown into this form, so the applet's editor can work in Markdown. It was run with bold, a link and a list. `data.convertedValue` is a JSON string that holds another JSON string, so parse it twice. `ConvertRTJSONToMarkdown` goes the other way.

### Website composer

Creating a post or a comment also sends `recaptchaToken`. The site's own code makes it. The applet must let the site's composer do this. It must not make or fake a token.

| Action | What the site sends |
| --- | --- |
| Post | `CreatePost {input:{subredditName, title, content:{richText}, isNsfw, isSpoiler, isCommercialCommunication, correlationId, recaptchaToken}}`. The reply has `createSubredditPost.post.id` and `permalink`, or `fieldErrors[]` with a message for each field |
| Comment | `POST /svc/shreddit/t3_<post id>/create-comment`, form encoded: `content` (rich text), `mode=richText`, `richTextMedia=[]`, `createCommentCujAttemptId`, `csrf_token`, `recaptchaToken` |
| Reply | The same, plus `parentId=t1_…` and `commentDepth` |

The comment reply is HTML that holds the new `shreddit-comment`. Its `thingid` proves which comment was made.

How the composer was driven in the page:

- **Comment.** Click `faceplate-textarea-input` under the post. It becomes `comment-composer-host[post-id]` with a `[contenteditable="true"]` field. Focus it, insert text with `document.execCommand('insertText')`, then click `button[slot="submit-button"]`. Setting `textContent` does not reach the editor's own state.
- **Reply.** Click the button in the comment's `[slot="comment-reply"]`. The new `comment-composer-host` has `parent-id`.
- **Post.** `/r/<name>/submit/?type=TEXT|IMAGE|LINK`, with `POLL` on the desktop only, or `/submit` with a community picker. After success the site moves to `/r/<name>/?created=t3_…`.
- **Crosspost.** `/r/<name>/submit/?source_id=<t3_id>&composer_entry=crosspost_post_action_bar`.

While a person types a post, the site sends `ValidateCreatePostInput {input:{subredditId, postType, title, content}}`. It returns `fieldErrors[]`, so rule problems can be shown before sending. It was run. The comment box does the same with `EvaluateCommentAutomationsByPostId`.

Pictures and videos: `CreateMediaUploadLease {input:{mimetype}}` returns `mediaId`, `uploadLeaseUrl` and headers. The file then goes to that address. This was only seen. Giving the file to the site's own picker is simpler because the site then does the upload.

The submit page has: community, title (required), tags (flair, NSFW, spoiler, brand affiliate), media or link, body, Save Draft and Post. Some communities do not allow tags, and some require flair.

### Menus

| Menu | Items |
| --- | --- |
| Someone's post | Follow, Save, Hide, Report, Show fewer posts like this (seen in code), Crosspost, Share |
| Own post | Edit, Delete, Save, Hide, flair, NSFW, spoiler, reply notifications |
| Someone's comment | Follow, Save, Share, Report |
| Own comment | Edit, Delete, reply notifications |
| Community | Add to favourites, add to custom feed, mute, notification level, message moderators |
| Person | Follow, start chat, block, report, message, add to custom feed |

Reporting is a dialog with several steps that follow local law and community rules. Its partial answered with an error when it was opened directly. **Decision: Site.**

## Communities

| Data | Where |
| --- | --- |
| Name, id, description, weekly numbers | `shreddit-subreddit-header` attributes |
| Joined and notification level | `shreddit-subreddit-header-buttons`, `shreddit-join-button` |
| Icon, banner, member count, rules, dates | `/r/<name>/about.json`, status 200 |
| Rules | `/r/<name>/about/rules.json`, status 200. The page redirects to `/mod/<name>/rules/` |
| Moderators | `/r/<name>/about/moderators.json`, status 200 |
| Highlights | The carousel above the posts |
| Wiki | `/r/<name>/wiki/index/`. Some communities turn it off |
| Small card | `/svc/shreddit/community-hover-card/<name>`, 3 KB |

The community page also has Create Post, Join, sort, card or compact view, highlights, rules, user flair, Message Mods and the moderator list. The applet reads community details and prepares drafts locally. For membership it requires a single header button with a matching community name, ID and unambiguous direction. A change requires the current signed-in owner. A fresh about response must identify the exact community and supply a boolean membership flag, and an independent account check must match. Old drawer data cannot replace that result for one minute. Other community changes open Reddit. The current phone layout still needs a controlled membership check.

Joined communities are in `left-nav-communities-controller[initialstatejson]` from `/svc/shreddit/left-nav-communities-section`. Each has `id`, `prefixedName`, `isFavorite`, `styles.icon64` and `styles.primaryColor`. The first page load after joining returned an empty list. A later one had all three. Custom feeds are in `left-nav-multireddits-controller[initialstatejson]` from `/svc/shreddit/left-nav-multireddits-section`, with `path`, `displayName`, `isFavorited` and `icon`.

Explore has a topic filter and rows of `community-recommendation`. Each row has a `shreddit-join-button` with `subreddit-id`, `name` and `prefixed-name`.

Private, quarantined, adult and banned communities each show a gate instead of posts. They were not opened. The adult gate changes `isNsfwEnabled`, so the person must confirm it.

## Search

`/search/?q=<words>&type=<type>` works. Add `/r/<name>` in front to search inside a community.

| Type | Result selector |
| --- | --- |
| Posts (default) | `[data-testid="search-sdui-post"][data-thingid]`, title in `a[data-testid="post-title"]`, counts in `[data-testid="search-counter-row"]`, picture in `[data-testid="search_post_thumbnail"]` |
| `communities` | `[data-testid="search-community"]`, with `shreddit-join-button` |
| `comments` | `[data-testid="search-sdui-comment-unit"]`, text in `[data-testid="search-comment-content"]` |
| `media` | `search-media-feed`, items with `zoomable-img` |
| `people` | `[data-testid="search-author"]` |

The next page is the `faceplate-partial[src]` that starts with `/svc/shreddit/search/`. Posts and media have a sort (relevance, hot, top, new, comments) and a time range. Comments have a sort. `SubredditTypeahead {query, productSurface:"web3x", filters:[]}` returns suggestions with `id`, `name`, `prefixedName` and `isNsfw`. The site keeps recent searches. The applet keeps its own recents on the phone.

## Profiles

| Page | Address | Who can open it |
| --- | --- | --- |
| Overview, Posts, Comments | `/user/<name>/`, `submitted/`, `comments/` | Anyone |
| Saved, Hidden, Upvoted, Downvoted, History | `saved/`, `hidden/`, `upvoted/`, `downvoted/`, `history/` | Owner |
| Achievements | `achievements/` | Anyone |

Posts are `shreddit-post`. Comments are `shreddit-profile-comment` with `comment-id`, `href` and an action row. `/user/<name>/about.json` has the karma, the date joined, the avatar and the banner. `/user/<name>/trophies.json` has the trophies. `/svc/shreddit/user-hover-card/<name>` is a 10 KB card with the same facts and the follow state. The owner can hide posts and comments from their profile, so an empty profile is a normal state.

## Inbox and chat

| Part | How | Decision |
| --- | --- | --- |
| Notifications | `/notifications` loads `/svc/shreddit/notifications-inbox-content/20/route` | Native |
| Messages | `/message/inbox.json`, status 200 | Native |
| Chat | `/chat`, a separate app (`rs-app`) that uses Matrix and its own socket | Site |

The test account's inbox was empty: "You don't have any activity yet". The markup of a notification is therefore unknown. Build the empty screen from this text and the row when a real notification exists.

Notification settings name every kind: mentions, comments on your posts, upvotes, replies, new followers, awards, followed posts, followed comments, keyword alerts, achievements, trending posts, announcements, cake day, mod notifications and more.

## Settings

Each settings page puts its whole state into JSON in an `initialstate` attribute.

| Page | Element | Decision |
| --- | --- | --- |
| `/settings/account` | `settings-account-section` | Site. It holds email, phone, password, passkey, birthday, gender, location, linked accounts, two-factor and Delete account |
| `/settings/profile` | `settings-profile-section`, `settings-profile-visibility-section`, `settings-profile-advanced-section` | Read available values locally. Edit on Reddit |
| `/settings/privacy` | `settings-privacy-section` | Native |
| `/settings/preferences` | `settings-preferences` | Native |
| `/settings/notifications` | `settings-notifications-section` | Native |

Writes use `UpdateAccountPreferences {input:{<one key>: value}}`. Run with `isVideoAutoplayEnabled`. The key that is written often differs from the key that is read:

| Read | Write |
| --- | --- |
| `isVideoAutoplayDisabled` | `isVideoAutoplayEnabled`, the opposite value |
| `isNsfwContentShown` | `isNsfwEnabled` |
| `isNsfwMediaBlocked` | `isNsfwMediaBlocked` |
| `isFollowersEnabled` | `enableFollowers` |
| `isShowFollowersCountEnabled` | `showFollowersCount` |
| `isOnlinePresenceShown` | `isOnlinePresenceShown` |
| `isProfileHiddenFromRobots` | `isProfileHiddenFromRobots` |
| `acceptPrivateMessagesFrom` | `acceptPrivateMessagesFrom` with `EVERYONE` or `WHITELISTED` |
| `acceptChatRequestsFrom` | `acceptChatRequestsFrom` with `ANYBODY`, `NOBODY` or `ACCOUNT_AGE_30_DAYS` |
| `acceptCommunityInviteRequestsFrom` | The same key with `ALL` or `NONE` |
| `isAdPersonalizationAllowed`, `isThirdPartyInfoAdPersonalizationAllowed` | The same keys |
| `postFeedLayout` | The same key, `CARD`, `CLASSIC` or `COMPACT` |
| `language` | The same key |
| `isHotkeysEnabled` | The same key. Drop, because it is about keyboards |

Others have their own operation:

- `UpdateSubredditSettings` with the profile's id: display name, about, `isNsfw`, `isTopListingAllowed`.
- `UpdateProfilePrivacyPreferencesV2`: which posts and comments the profile shows.
- `UpdateNotificationPreferences {input:{preferences:[{isEnabled, messageType}]}}` for push and `UpdateInboxNotificationPreferences` for the inbox.
- `UpdateSensitiveAdsPreferences`, `UpdatePreferredLanguagesPreference`, `UpdateFollowedKeywords`.

`preferencesState.<key>.state` equal to `DISABLED` means the site does not let this account change the setting. Show it as fixed. `BlockedAccounts {cursor}` and `MutedSubreddits {cursor}` list blocked people and muted communities. Both were run and were empty.

## Account

- `/api/me.json` tells whether someone is signed in, and as whom. `shreddit-app` has `user-logged-in` and `logged-in-user-id` on every page. The current reader uses page markers and can request a fresh identity check.
- `/login/` holds `auth-flow-manager`, with Google, Apple, a passkey, and email or username with a password. A password may need a one-time code. The applet shows the real page.
- Google sign-in was later observed in the applet. Keep the full login page available.
- Sign out is `POST /svc/shreddit/account/logout`. This was only seen.
- Signed out, communities and posts still load. The feeds can be read without an account.

## Other pages

| Page | Decision |
| --- | --- |
| `/drafts` | Site. The phone page draws the list with a script and offers only comment drafts |
| `/achievements` | Site |
| `/premium`, Advertise, awards | Site |
| Creating or managing a community, `/mod/…` | Site |
| Developer apps inside posts | Site |
| Help, policies | Open in the browser |

## What the phone website does differently

Checked on 24 and 25 December 2026 inside the applet, signed in, on an Android 17 emulator.

### Lists and gates

- A closed community answers `/r/<name>/about.json` with 403 or 404 and a JSON `reason`: `private`, `gold_only`, `banned`, `quarantined` or `gated`. A name that does not exist answers 403 with HTML and no reason.
- A custom feed is read from `/svc/shreddit/feeds/custom-feed?curator=<user>&feedName=<feed>&sort=HOT`. The other sorts are `NEW`, `RISING` and `TOP` with `t=DAY` and so on. An empty feed page holds `#empty-feed-content`.
- Posts on a profile carry `subreddit-prefixed-name="u_<name>"` in the server's HTML.
- A page can be an old copy for up to a minute after a write. `about.json` with `user_is_subscriber` is fresh.
- `/api/me.json` answers 403 when nobody is signed in.
- A wiki page is `/r/<name>/wiki/index/` with its text in `div.md.wiki`. Some communities, such as r/test, use `main .wiki-content` instead. The title is in `shreddit-title[title]`. A missing page answers 200 without either.

### Video

`packaged-media-json` lists MP4 files. About one video in six has only the HLS playlist. Captions are WebVTT at `https://v.redd.it/<id>/wh_ben_en.vtt`. A new video is a link post with the domain `v.redd.it` for 10 to 30 seconds, until Reddit has processed it.

One `packaged-media.redd.it` file answered Android's media client with status 200 for a byte range, which `MediaPlayer` refuses. The web page got 206 for the same file. The playlist of that video played.

### Moving between pages

Reddit can change its address with the browser's Navigation API and not with `history`. It does this after a custom feed is created. The page SDK follows both.

### Polls

The poll arrives in `shreddit-async-loader[bundlename="shreddit_post_poll"] > shreddit-post-poll[post-id]`. Its script can take more than 8 seconds the first time. Click `faceplate-radio-input[name="poll"][value=<option id>]` and then Vote. The site sends `UpdatePostPollVoteState {input:{postId, optionId}}`. A vote cannot be changed. After it, each option shows its number, and the chosen one is bold. The phone form cannot create a poll.

### Posting

- The hidden `input[name=type]` stays `TEXT` even with `?type=IMAGE`. Files go into the hidden input inside `post-composer-toolbar-button-image` or `post-composer-toolbar-button-video`. That button also sets the type.
- Reddit replaces the title with the linked page's title, also for a crosspost.
- Some communities keep Post disabled until the body has text.
- Your own profile accepts posts at `/user/<me>/submit/?type=TEXT`, and then moves to `/user/<me>/submitted/?sort=hot` without `created`.
- The phone comment box has no formatting, pictures or GIFs. One line break becomes a space. An empty line starts a new paragraph.
- The editor listens for `beforeinput`. A plain editable field needs `document.execCommand`. The comment form reads `document.activeElement` as its button, so focus the button before the click.
- A promotion sheet, `rpl-bottom-sheet[dialog-id="xpromo-bottom-sheet"]`, holds the focus on post pages.

### Menus

- `shreddit-post-overflow-menu[post-id]` sits outside `shreddit-post`. Its attributes include `is-post-saved`, `is-post-followed`, `is-receiving-post-replies`, `can-add-or-update-post-flair` and `has-post-flair`.
- `shreddit-overflow-menu` on a comment has `is-saved`, `is-followed` and `is-send-replies`.
- An open `rpl-dialog` moves out of the element that opened it. Look for its form in the document.
- A suggested post has `is-recommended-post` and `recommendation-source` on its menu in the feed. Only then does the menu offer "Show fewer posts like this". The post's own partial leaves both out.
- Changing flair opens `shreddit-update-post-flair-modal` with `faceplate-radio-input[name=flairTemplateId]`. Its Apply button is in the dialog's own shadow root. The site sends `UpdatePostFlair` or `ClearPostFlair` and reloads the page.
- The phone community page has no control for user flair.

### Custom feeds

`/svc/shreddit/custom-feed-add-modal?subredditId=<t5>` lists `custom-feed-list-item` inside a `<template>`, with `label`, `display-name`, `subreddit-count` and `added`. Reddit never sets `added` for a person. The site sends `CustomFeedAddSubreddits` or `CustomFeedRemoveSubreddits` with `{label, subredditIds}`. `/svc/shreddit/custom-feed-create-modal?subredditIds=<t5>` holds the form for `CustomFeedCreate`, which answers with `createMultireddit.multireddit.path`. Deleting sends `CustomFeedDelete {input:{label}}`.

### Inbox and messages

- A notification is `notification-item[notification-id][message-type] > rpl-inbox-row`. The row has `selected` while it is unread.
- The bell's number is in the label of `#notifications-inbox-button`, from `/svc/shreddit/header-action-item-inbox?render-mode=partial`. "Mark all as read" sends `MarkInboxAsRead`.
- `/message/compose/?to=<u/name or r/name>` holds `compose-message-form`. The subject takes 100 characters and the message 10,000. When a person does not accept messages, the field says "You are unable to send a message request to this account." and nothing is sent.
- A message to a community sends `SendMessageToSubreddit`. A message to a person sends `SendDirectChatToRedditor`. The success of the second one was not seen.

### Sign-in

The sign-in page loads its own test pictures. When the applet blocked pictures there, Reddit answered 403 and "Something went wrong (Error: C1nSPF)". Google sign-in finished in the applet's own window with `-gpu swiftshader`.
