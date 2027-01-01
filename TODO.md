# Reddit delivery checklist

The [product guide](SPEC.md) describes what a reader can do. The tables below compare it with all 258 screens and 94 flows in the design. A screen counts once even if several flows visit it. A flow can work with different artwork or wording. For example, the reader can open achievements even though the illustrations differ.

| Scope | Done | Partial | Website | Blocked | Total |
| --- | ---: | ---: | ---: | ---: | ---: |
| Screens | 78 | 95 | 47 | 38 | 258 |
| Flows | 26 | 27 | 28 | 13 | 94 |

- **Done** means the code covers the interaction, including any deliberate differences noted below. It does not certify a phone run or a pixel match.
- **Partial** identifies the missing behavior or evidence. Check it against the completion criteria below before changing the status.
- **Website** means Reddit handles the change. Some rows describe the proposed result of a write. Those states cannot be reached in the applet today. Count a shared action once under its own screen, even when it appears on many cards.
- **Blocked** means there is no native equivalent. Reasons include missing site data, a deliberate website boundary and a missing SDK capability. Opening the website can still work.

## Completed in source

- [x] Guest Popular ignores conflicting and off-site permalinks. The [existing fixture](test/reader.test.mjs#L171) passes without changes.
- [x] A superseded refresh can no longer clear the current list’s loading state. A failed network refresh preserves readable Popular cards.
- [x] ✅ The applet checks offline eligibility in one reader, recognizes rate limits before reading the body and protects older copies when the list is incomplete or has fewer posts.
- [x] ✅ Picture reads count failed attempts. Decoding limits the final image to eight million pixels. History opens the discussion from its arrow.
- [x] ✅ Post to opens over the draft. Joined communities appear while typing. Both have follow-ups below.
- [x] ✅ The first two visual passes revised the drawer, sheets, navigation, buttons, Explore, search, profile figures, Reply and Storage. The third pass and phone checks remain open.

## Work in priority order

Kotlin file names below are relative to [the Android source](src/main/java/applet/). TypeScript paths start at the repository root. The [website map](docs/site.md) separates historical observations from the current readers.

### 1. Protect accounts and kept work

- [ ] **Check Download with someone attending on a phone.** In Settings, Storage, Feeds for offline reading, use an unmetered connection and a Popular slot with no valued copy. Compare the final totals with the anonymous checks for marked, removed, text, picture, gallery and video posts. Record aggregate reason counts only. Separate skipped, unclear and unanswered posts from missing pictures. Stop on a rate limit, lost proof or a changed owner. See `Offline.kt`, `src/page/areas/reading.ts` and `src/page/eligible.ts`.
- [ ] **Verify missing warning flags on non-link posts.** Only ordinary links established that absent marks can mean false on a complete post. Check the other kinds, gated pages, conflicting marks and removal banners. Finish when restricted and unclear posts stay out and positive spoilers stay covered. Check that ordinary text mentioning restrictions survives.
- [ ] **Exercise the replacement rule.** A failed listing, an incomplete list with an existing copy, a rate limit or fewer kept posts preserves that copy. Fewer pictures also preserve it if a post could not be checked or a picture failed. Size omissions alone allow replacement at equal post count with fewer pictures. If a feed really got shorter, Clear deletes the old copy before a new Download can accept it. In `Offline.kt` and `Images.kt`, verify each case plus a full disk, process death, cancellation, competing Clear, a metered network and an owner change. Check that no interrupted files become visible.
- [ ] **Check the actual fallback.** With the same owner still proven, verify a first-page network failure on Popular Best shows dated local cards. Check that a refusal, rate limit, later page and other sorts do not substitute those cards. Verify missing pictures stay local, Share and Open on Reddit are deliberate exits, and Clear removes the files even if visible rows persist until reload. See `Lists.kt` and `KeptCard.kt`.
- [ ] **Check isolation and recovery.** In `Profiles.kt`, `Accounts.kt`, `Account.kt`, `Incoming.kt` and `LocalData.kt`, check a fresh start, missing choice, interrupted addition, cancel, reorder, switch, Undo, expiry, sign-out and restart. With two authorized profiles, verify that links, feeds, drafts, searches, copies, alerts and settings never cross owners. Check damaged files and unmatched data stay closed. With separate removal approval, verify only the active eligible secondary profile can be removed and interrupted cleanup resumes without harming another profile.
- [ ] **Check plain replies.** In `Reply.kt`, `Comments.kt`, `Actions.kt` and `src/page/replies.ts`, verify one approved submission on a controlled post and one under a comment. Check cancellation, a changed parent, draft edits, a duplicate tap, an interrupted result, review after restart and an account switch. Only a new matching ID can clear the submitted draft. A missing control or a changed owner must never open a second composer automatically.
- [ ] **Recover writing safely.** In `Writing.kt`, `Drafts.kt`, `Compose.kt`, `Reply.kt` and `Message.kt`, check the first character during restore, a proof check mid-edit, Back, process death, rejected handoff, damaged text and old reply links. Confirm copied text matches the draft, files need reselection, and slow bulk deletion skips changed drafts. Verify Discard removes only the chosen work. Check old uncertain attempts in `Journal.kt` without repeating them.

### 2. Fix visible defects and finish comparisons

- [ ] **Check Post to with the keyboard open.** The list in `ComposeParts.kt` now reserves the available space before results arrive. Verify the field stays still through empty, short and long results with one, two and three pages behind the composer. Type two queries and then the first again. Only the last reply should supply a destination.
- [ ] **Finish the third visual comparison wave.** Render and compare the thread, message, photo viewer and every remaining unpaired screen and state below. Include loading, failure, empty, covered, keyboard and sheet states. Recheck the revised drawer, navigation bar, sheets, Explore, suggestions, profile figures, Reply, Storage and buttons in context. Record each difference by screen number and fix it or document why it stays. Start in `Thread.kt`, `Mail.kt`, `Message.kt`, `Viewer.kt`, `Chrome.kt` and `Kit.kt`.
- [ ] **Check layout and gestures.** At 360 dp, on short and wide displays, at 200% text and with animations off, check all three themes including manual Dark. Verify Welcome artwork and footer, keyboard access, long names, vote and badge contrast, sheet dismissal, rapid Back, interrupted swipes, gallery paging and a theme change under a sheet. With TalkBack, check actions, focus on return and that covered pages are silent. See `Shell.kt`, `Motion.kt`, `Swipes.kt` and `Appearance.kt`.
- [ ] **Measure the same journeys on a phone.** Separate cold display, account proof and first live posts. Record frame times for Home, drawer, tabs, typing, opening a long thread, its first and later scrolls, viewer and Back. Recheck Home, the first comment count and Back after retaining the covered page display list. Compare like builds and the [scroll targets](docs/verification.md#speed). Confirm a scroll does not open a post. See `App.kt`, `Lists.kt` and `Thread.kt`.

### 3. Complete the partial screens

- [ ] **Follow links and return.** Check links to one comment from Saved, Inbox and Search. Verify the exact reply and All comments, filters on a linked search or community, Back to the source and a signed-out Inbox. Only a supported view should replace the website.
- [ ] **Feeds and search.** In `Home.kt`, `Rows.kt`, `Discover.kt` and `src/page/areas/search.ts`, verify position per sort, News grouping across pages, Latest's boundary, all five result types, author and flair searches, removal of scope and suggestions without submission. Confirm exact support before adding Following sorts, custom Best, News topics, regional lists, trending, spelling or missing result fields. Verify stale results never replace a newer query.
- [ ] **Threads and media.** In `Thread.kt`, `PostCard.kt`, `Viewer.kt`, `Playback.kt` and `Exports.kt`, check warning covers, crossposts, missing parents, folds, search, More, Live pause and oversized discussions. Check captions, quality, buffering, separate audio tracks, focus loss, muted return and the sound startup deadline on Android 11. Verify rapid gallery changes, cancellation, overlapping saves and a failed export never save the wrong item. Check success and failure notices separately.
- [ ] **Communities and profiles.** Check 05.11 against a live About response. Only split bookmarks and related communities if Reddit distinguishes them. Verify rules, wiki dates, controls after joining, all access notices, moderator roles, restrictions and custom feed privacy. Check hidden activity versus empty profiles, unavailable profiles, karma, trophies versus achievements and stale history. Finish when absent fields stay unknown and each supported case displays the site's own meaning. See `CommunityAbout.kt`, `Community.kt`, `Profile.kt` and `History.kt`.
- [ ] **Inbox and settings.** In `Inbox.kt`, `Mail.kt`, `Alerts.kt`, `Prefs.kt` and `Settings.kt`, verify complete exchanges, permission denial and revocation, quiet hours across midnight and all day, badge clearing and stale notification taps. Compare readable values to Reddit. Check the destination of each website row without performing an account change or purchase.
- [ ] **Guest and browser recovery.** In `Guest.kt`, `Connecting.kt`, `Routes.kt` and `src/page/popular.ts`, distinguish a real empty list, an app prompt, offline, a refusal, a changed document and a timed rate limit. Measure time to first native guest card separately from refusal. Check recovery choices after a silent start, name lookup and Search on Reddit. Back must preserve the query without retrying a refusal. Explicit Retry must request the intended page. Check outside-link cancellation, browser failure, original page and return to discussion.

## Decisions for the developer

- [ ] Allow **Open kept posts** after an offline start without current proof? Recommended yes, after an explicit tap and only for independently checked public material. Decide how to avoid disclosing account identity, feed membership or reading history first. There is no such button today.
- [ ] Decide what may stay on screen during a sign-in re-check. Private content disappears immediately. Keep it hidden whenever proof is missing. Any alternative needs a clear boundary for public content and controls.
- [ ] Decide whether to add the 09.09 app language picker and which translations to support. The applet is in English. Reddit's language preferences do not translate the applet.

## Website and SDK boundaries

Sign-in, human checks, account security, billing, deletion, consent, purchases, moderation and community creation stay on the website by design. So do Chat, Answers, report and support forms, profile artwork and social links. A link to the right place does not establish eligibility or guarantee that a control appears there.

- [ ] **Verify item controls separately.** In `targets.ts`, `stage.ts` and `Actions.kt`, check one action and direction at a time. Confirm the owner, unique item, live control and result on a fresh server page. Check duplicate taps, refusal, missing controls, interruption, account change and restart. A failed lookup must keep the attempt available for review. A lost result must never send another press.
- [ ] For 03.32 through 03.37, verify the post panel in `ArticlePanel.kt` on narrow screens, with large text, Reader view, a failed article and after backgrounding. Check that the post remains the target after following another link and that a replacement account sees no old controls.
- [ ] Keep unavailable fields and forms blocked until Reddit supplies them for the relevant account and mobile layout. Check poll creation, comment attachments, user flair, chat eligibility, report options, moderation approval and insights individually. Lock-screen actions also need safe background delivery and fresh proof of the account and conversation.

## Remaining verification

- [x] ✅ On the phone at `bcc622c`, signed-in Home opened and scrolled silently without a crash. See [dated evidence](docs/verification.md) for frame counts and earlier runs.
- [ ] Repeat Search and the attended Download on this build. Neither was part of the Home walk. The checklist above also tracks unverified account, media, accessibility and failure cases. Live item actions need separate verification.
- [ ] Check the default Dev app's launcher icon, browser selection, reconnect, Moksha Settings, offline font notices and dependency licenses. Verify diagnostic recording, timer, Stop, preview and deletion using disposable data. Check first visit and recovery with the second page deferred.
- [ ] At distribution verification only, repeat guest, recovery, accessibility and diagnostics checks with the shared renderer, including consent and reconnect. Earlier renderer observations do not verify this build.

## Screen and flow inventory

Each area lists its screens first, then its flows. The file names identify where to start. The priority list above gives the checks for closing the gaps.

### 1. Start and accounts

`Shell.kt`, `Account.kt`, `Accounts.kt`, `Profiles.kt`, `Incoming.kt`, `Connecting.kt`, `Interests.kt`, `Guest.kt`

| Screen | Design | Status | Scope or gap |
| --- | --- | --- | --- |
| 01.01 | Welcome | Partial | The footer holds Sign in. The page adds guest, website, interests, theme and account choices. |
| 01.02 | Reddit sign-in | Done | The reader signs in on the website. |
| 01.03 | Security check | Blocked | Reddit draws its own human check. The applet only shows that page. |
| 01.04 | First load | Done | The account picture stays grey until the account is proven. |
| 01.05 | Reading signed out | Done | Popular skips ambiguous links and signed-in cards. Both Popular and News depend on site access. |
| 01.06 | Sign in to vote | Done | The sign-in prompt does not retry a vote. |
| 01.07 | Pick interests | Partial | Chosen topics become a community search. They do not change For you. |
| 01.08 | Suggested communities | Partial | Verify the membership control and resulting state on a phone. The count is weekly visitors, as Reddit sends it. |
| 01.09 | Switch account | Partial | New-activity mark only for the open account. |
| 01.10 | Switching | Done | Home shows placeholder rows. Undo appears after verification. |
| 01.11 | Add an account | Partial | The site panel has a header and Close. Cancel is outside the panel. |
| 01.12 | Manage accounts | Partial | No switch for notifications from every account, because only the open account is read. |
| 01.13 | Account options | Partial | Browser profile removal needs a device check. |
| 01.14 | Remove account | Partial | Removal requires the active, verified secondary profile and safety checks. |
| 01.15 | Offline | Done | Signed-in copies require current proof. An offline cold start cannot show them. |
| 01.16 | Couldn't load | Done | Retry, reconnect or open the site as appropriate. |
| 01.17 | Session ended | Partial | Welcome replaces Home immediately to protect private content. |
| 01.18 | Slow down | Partial | The wait depends on Reddit's response. Live timing remains unverified. |
| 01.19 | Applet needs an update | Partial | The applet cannot check for an update itself. |
| 01.20 | Original page | Partial | The panel has a title, Close and reload. The proposed footer is unverified. |

| Flow | Design | Status | Scope or gap |
| --- | --- | --- | --- |
| 1.1 | Sign in for the first time | Done |  |
| 1.2 | Look around without an account | Done |  |
| 1.3 | Pick interests and first communities | Partial | Picks do not shape feeds. Verify the membership control and resulting state on a phone. |
| 1.4 | Switch account | Done |  |
| 1.5 | Add another account | Done |  |
| 1.6 | Manage or remove an account | Partial | Reorder and removal recovery exist. Actual browser removal needs a phone check. |
| 1.7 | Sign in again after Reddit signs you out | Done |  |

### 2. Home and feeds

`Home.kt`, `Lists.kt`, `Rows.kt`, `PostCard.kt`, `Marks.kt`, `Share.kt`, `Swipes.kt`

| Screen | Design | Status | Scope or gap |
| --- | --- | --- | --- |
| 02.01 | For you | Done | Uses the order supplied by Reddit. |
| 02.02 | Following | Partial | No sort button, because the sort request for Following is not recorded. |
| 02.03 | Popular | Partial | The country is chosen on Reddit. |
| 02.04 | News | Partial | No topic tabs. |
| 02.05 | Latest | Done | Newest first, with a boundary for older items. |
| 02.06 | Sort feed | Partial | No sort on Following, because its sort request is not recorded. Custom feeds offer Hot, New, Rising and Top, and Best is not recorded for them. |
| 02.07 | Top, time range | Done | Choose an hour, day, week, month, year or all time. |
| 02.08 | Popular in | Blocked | The request for a region is not recorded. The chip opens Reddit. |
| 02.09 | Following, empty | Done | Find communities opens Explore. |
| 02.10 | Caught up | Partial | Latest only. Following is not known to be in time order, so it cannot claim that everything new was seen. |
| 02.11 | Choose a view | Done | Card, Classic or Compact. |
| 02.12 | Classic | Partial | Changing density does not add a Best sort to a feed without one. |
| 02.13 | Compact | Partial | Changing density does not add a Best sort to a feed without one. |
| 02.14 | Text, link, poll | Done |  |
| 02.15 | Gallery and crosspost | Done | Swipe pictures or follow the original discussion. |
| 02.16 | 18+, spoiler, locked | Done | Warnings cover previews. Locked posts close replies. |
| 02.17 | Ad, removed, archived | Partial | Ad explanations and reports open Reddit. The removed-post note is built but was never seen live. |
| 02.18 | Upvoted | Partial | A live post and matching arrows are required. Phone voting is unverified. |
| 02.19 | Downvoted | Partial | Only an unambiguous down arrow and a matching vote state can be used. |
| 02.20 | Voted in a poll | Website |  |
| 02.21 | Saved | Partial | Check saved status reads the current bookmark. A refused post menu offers the exact post and a check on return. Verify saving and removal on a live post. |
| 02.22 | Post menu | Partial | Copy, share and temporary hiding are local. Save and Follow need matching controls. Other changes open Reddit. |
| 02.23 | Following a post | Partial | A matching Follow or Unfollow menu item is required. Live results are unverified. |
| 02.24 | Show fewer | Website | Opens the post on Reddit. |
| 02.25 | Hidden | Partial | A local hide keeps a Show post control. Account-wide hiding opens Reddit. |
| 02.26 | Ad menu | Partial | Ad explanations and reports open Reddit. |
| 02.27 | Share | Partial | No row of people and no Send in Chat. |
| 02.28 | Send in Chat | Blocked | No chat reader or sender. Open Chat through Inbox. |
| 02.29 | Sent | Blocked | Chat has no reader or writer. The share sheet has no Send in Chat row, and Inbox opens Chat separately. |
| 02.30 | Copied | Partial | Android 13 and later show the system's copy notice instead of ours. |
| 02.31 | Action refused | Partial | Built, but no live refusal has been seen. |
| 02.32 | Swipe a post | Partial | Both directions are configurable. The same guarded controls handle swipes and taps. |
| 02.33 | Report, reason | Blocked | Report opens the post on Reddit. The form remains unverified. |
| 02.34 | Report, details | Blocked | Report opens the post on Reddit. The form remains unverified. |
| 02.35 | Report sent | Blocked | Report opens the post on Reddit. The form remains unverified. |
| 02.36 | Someone may need help | Partial | The form is on Reddit. |

| Flow | Design | Status | Scope or gap |
| --- | --- | --- | --- |
| 2.1 | Change how a feed is sorted | Partial | No sort on Following. Best is not recorded for custom feeds. |
| 2.2 | See what's popular in one country | Blocked | No verified region request. |
| 2.3 | Change the view | Done |  |
| 2.4 | Vote on a post | Partial | Applies only to a verified current vote, control and post. Vote directions need a live check. |
| 2.5 | Vote in a poll | Website |  |
| 2.6 | Save a post | Partial | Confirm the item appears in Saved, remove it and verify the previous state. Also check a refusal and return from the original post. |
| 2.7 | Follow a post | Partial | Follow and Unfollow need the exact post menu. Live results are unverified. |
| 2.8 | Hide a post or see fewer like it | Partial | Temporary hiding and Undo work in this feed. Changing Reddit recommendations opens Reddit. |
| 2.9 | Share a post | Partial | Not to Reddit chat. |
| 2.10 | Copy a link or text | Done |  |
| 2.11 | Open a covered post | Done |  |
| 2.12 | Deal with an ad | Partial | Ad explanations and reports open Reddit. |
| 2.13 | Report something | Blocked | Choosing a reason happens on Reddit. |
| 2.14 | Get help for someone | Partial | Finished on Reddit. |
| 2.15 | Mute a community from a post | Website |  |

### 3. Posts, comments and media

`Thread.kt`, `RichText.kt`, `Viewer.kt`, `Playback.kt`, `Routes.kt`, `Exports.kt`

| Screen | Design | Status | Scope or gap |
| --- | --- | --- | --- |
| 03.01 | Post | Done |  |
| 03.02 | Text post with formatting | Done |  |
| 03.03 | Comments loading | Done | The post can appear before the replies. |
| 03.04 | No comments yet | Done | An empty discussion is separate from a failed read. |
| 03.05 | Folded thread | Done | The excerpt can take two lines. |
| 03.06 | Continue this thread | Done | Open one conversation or return to all comments. |
| 03.07 | Deleted and removed comments | Partial | No verified marker distinguishes comments by blocked authors. |
| 03.08 | Post deleted | Done | The notice leaves the cause open. Removal, deletion and restricted access can look alike. |
| 03.09 | Locked post | Done | The applet hides Reply because the post is locked. |
| 03.10 | Jump between comments | Done | Tap beside the comment field for the next root. Hold for the previous one. At the end, tap to return to the sort bar. |
| 03.11 | Sort comments | Done | Keeps earlier comments through a sort or refresh. Retry repeats the failed request. Only the last request applies. See 03.12 for Live. |
| 03.12 | Live comments | Partial | Checks every 30 seconds near the top of a visible full thread. No audience count. |
| 03.13 | Search comments | Done | Search loaded authors and text. Closing search restores the previous comment where possible. |
| 03.14 | Thread options | Partial | Follow requires live post controls. Other thread options stay local. |
| 03.15 | Comment upvoted | Partial | Requires a matching comment, post and enabled arrow. Live results are unverified. |
| 03.16 | Comment downvoted | Partial | The down arrow needs the same checks. Live results are unverified. |
| 03.17 | Comment menu | Partial | Vote, Save and Follow check a live comment control. Report and other changes open Reddit. |
| 03.18 | Your comment's menu | Partial | Save checks a live control. Edit and Delete finish on Reddit. |
| 03.19 | Delete comment | Website |  |
| 03.20 | Comment | Partial | A matching editor accepts a one-line plain draft. Verify both post and comment parents. |
| 03.21 | Comment, written | Partial | Post previews the account and words. Formatting and line breaks still open Reddit. |
| 03.22 | Comment posted | Partial | Require a matching new ID. Check View and draft removal on a controlled submission. |
| 03.23 | Comment not sent | Partial | Unknown results keep the draft and lock sending. Verify restart and review. |
| 03.24 | Leave comment | Done | Keep, discard or continue editing. |
| 03.25 | Edit comment | Website |  |
| 03.26 | Picture | Done | Tap for controls, double-tap or pinch to zoom. |
| 03.27 | Gallery | Done | Swipe or choose a thumbnail. |
| 03.28 | Picture options | Done | Open the original, copy a link, share or save. |
| 03.29 | Saved to phone | Partial | Not offered for videos that only stream. |
| 03.30 | Video | Done | Sound requires a separate press on a stationary video that may have audio. Movement cancels sound. |
| 03.31 | Video settings | Done | Speed, loop, captions and available qualities. |
| 03.32 | Link with the post | Done | A supported article keeps the original post below the page. |
| 03.33 | Comments pulled up | Partial | Read, sort and fold in the panel. Search and writing move to the full applet. |
| 03.34 | Tucked while reading | Done | The title restores the post controls after a scroll. |
| 03.35 | Page options | Done | The page menu handles the current address. The post controls target its discussion. |
| 03.36 | Page won't open | Partial | The original post remains available. A retry can fall back to the return header. |
| 03.37 | Upvoted from the page | Partial | The panel uses the same guarded vote. The live outcome is unverified. |

| Flow | Design | Status | Scope or gap |
| --- | --- | --- | --- |
| 3.1 | Read a thread | Done | The comment count opens the discussion. The card opens the post. |
| 3.2 | Sort or follow comments live | Partial | Follow checks the post menu. Live refresh runs near the top every 30 seconds. |
| 3.3 | Search inside the comments | Partial | Votes and plain replies require verified controls. Check the exact parent after filtering. |
| 3.4 | Narrow or tidy a thread | Done |  |
| 3.5 | Vote on a comment | Partial | A live matching arrow is required. Verify each direction and withdrawal. |
| 3.6 | Write a comment or reply | Partial | Check one confirmed reply per parent type and a lost response. Formatted replies open Reddit. |
| 3.7 | Edit your comment | Website |  |
| 3.8 | Delete your comment | Website |  |
| 3.9 | Look at a picture and save it | Done |  |
| 3.10 | Look through a gallery | Done |  |
| 3.11 | Watch a video | Done |  |
| 3.12 | Read a linked page alongside its comments | Partial | An isolated article can show the post and comments. Search and replying close the article before text entry. |

### 4. Explore and search

`Discover.kt`, `Site.kt`, `Rows.kt`

| Screen | Design | Status | Scope or gap |
| --- | --- | --- | --- |
| 04.01 | Explore communities | Partial | Answers opens Reddit. Verify Join against an authorized community. Reddit supplies the group headings. No separate recommendation reasons. |
| 04.02 | One topic | Partial | Verify the membership control and resulting state on a phone. |
| 04.03 | Joined | Partial | A fresh membership response updates the header and drawer. Verify the signed-in control. |
| 04.04 | Couldn't load | Done | Offline and failed reads have separate messages. |
| 04.05 | Ask | Blocked | Reddit Answers has no reader. Explore opens its page. |
| 04.06 | Working on it | Blocked | Reddit Answers has no reader. Explore opens its page. |
| 04.07 | An answer | Blocked | Reddit Answers has no reader. Explore opens its page. |
| 04.08 | Past questions | Blocked | Reddit Answers has no reader. Explore opens its page. |
| 04.09 | Search | Partial | No verified source for trending terms. |
| 04.10 | Suggestions | Partial | Joined communities appear from the first letter. No spelling or phrase suggestions. |
| 04.11 | Clear recents | Done | Remove a term or confirm clearing the list. |
| 04.12 | No recents | Done |  |
| 04.13 | Posts | Done |  |
| 04.14 | Communities | Partial | Verify the membership control and resulting state on a phone. |
| 04.15 | Comments | Done | A verified comment link opens the conversation. |
| 04.16 | Media | Partial | Search rows lack duration. Post cards use it when available. |
| 04.17 | People | Partial | No follow button or account age. |
| 04.18 | Sort results | Done |  |
| 04.19 | Time range | Done |  |
| 04.20 | No results | Partial | No corrected-spelling button. |
| 04.21 | Search in a community | Done | Remove the community chip to widen the query. |

| Flow | Design | Status | Scope or gap |
| --- | --- | --- | --- |
| 4.1 | Find and join a community | Partial | Check a matching Join button, duplicate tap, refreshed drawer and failed confirmation. |
| 4.2 | Ask Answers a question | Blocked | No Answers reader or editor. |
| 4.3 | Reopen or clear past questions | Blocked | No Answers history reader. |
| 4.4 | Search Reddit | Partial | No trending or spelling suggestions. |
| 4.5 | Clear recent searches | Done |  |
| 4.6 | Search inside a community | Done |  |

### 5. Communities and custom feeds

`Community.kt`, `CommunityAbout.kt`, `Mine.kt`, `Drawer.kt`, `Feeds.kt`

| Screen | Design | Status | Scope or gap |
| --- | --- | --- | --- |
| 05.01 | Community | Partial | Verify the Joined button on a phone. People here now only when Reddit sends it. |
| 05.02 | Not joined | Partial | Join stays in the applet for a matching control. Verify it on a phone. |
| 05.03 | Highlights | Done | Shows pinned posts. |
| 05.04 | Wiki | Done |  |
| 05.05 | Wiki page | Partial | No last-changed date. No recorded answer contains it. |
| 05.06 | Media | Done | Shows media in the loaded posts. |
| 05.07 | Sort posts | Done |  |
| 05.08 | Filter by flair | Partial | Filters loaded posts. "Search all posts" searches the whole community, not seen live. |
| 05.09 | Filtered | Partial | Filters loaded posts. "Search all posts" searches the whole community, not seen live. |
| 05.10 | No posts | Done | The empty state offers a first post. Closed communities have separate notices. |
| 05.11 | About | Partial | Flair opens Reddit. No evidence yet for distinct bookmarks and related communities. |
| 05.12 | Rules | Done | A failed rules read offers the website. |
| 05.13 | Moderators | Partial | Only the roles and duties Reddit supplies can appear. |
| 05.14 | Message mods | Website | The draft warns that all moderators can read it. Send on Reddit. |
| 05.15 | Message sent | Website | Reddit handles the outcome. |
| 05.16 | Your flair | Blocked | The phone layout of the site has no user flair control. |
| 05.17 | Related | Blocked | The site pages read here do not list related communities. |
| 05.18 | Community menu | Partial | Leave, search and copy link stay in the applet. Favorites, mute and moderation open Reddit. |
| 05.19 | Notifications | Website |  |
| 05.20 | Favourite | Website |  |
| 05.21 | Leave | Partial | Leave asks for confirmation. Verify both dismissal and the resulting state. |
| 05.22 | Muted | Website |  |
| 05.23 | Private | Partial | Asking and confirming happen on Reddit. |
| 05.24 | Ask to join | Website |  |
| 05.25 | Request sent | Website | Reddit handles the outcome. |
| 05.26 | Adult content | Partial | Asking and confirming happen on Reddit. |
| 05.27 | Quarantined | Partial | Asking and confirming happen on Reddit. |
| 05.28 | Banned | Done |  |
| 05.29 | Doesn't exist | Done |  |
| 05.30 | You can't post here | Partial | The restriction is known. Its end date is unknown. |
| 05.31 | Communities menu | Partial | The star and Create a community open Reddit. |
| 05.32 | All joined | Partial | Verify Leave, cancel and the refreshed drawer. |
| 05.33 | Custom feeds | Partial | Privacy is not shown. The recorded lists don't contain it. |
| 05.34 | A custom feed | Partial | Editing opens Reddit. |
| 05.35 | New feed | Website |  |
| 05.36 | Edit feed | Blocked | No native editing form. Open the feed on Reddit. |
| 05.37 | Feed options | Website | Share is native. Changes open Reddit. |
| 05.38 | Delete feed | Website |  |
| 05.39 | Add to a feed | Website |  |
| 05.40 | No feeds | Done |  |
| 05.41 | Create a community | Blocked | Website only. No native form or dedicated reader. |

| Flow | Design | Status | Scope or gap |
| --- | --- | --- | --- |
| 5.1 | Browse a community | Partial | Verify the membership control and resulting state on a phone. |
| 5.2 | Show only one flair | Partial | Filters loaded posts. Searching the whole community was not seen live. |
| 5.3 | Leave a community | Partial | Check cancellation, one Leave press, drawer membership and Undo on an authorized account. |
| 5.4 | Choose how much a community notifies you | Website |  |
| 5.5 | Favourite a community | Website |  |
| 5.6 | Set your flair | Blocked | No mobile flair control observed. |
| 5.7 | Message the moderators | Website |  |
| 5.8 | Make a custom feed | Website |  |
| 5.9 | Change, copy, share or delete a custom feed | Website | Sharing is native. |
| 5.10 | Add a community to a custom feed | Website |  |
| 5.11 | Ask to join a private community | Website |  |
| 5.12 | Open an adult or quarantined community | Partial | The reader gives consent on Reddit. |
| 5.13 | Recover from a community that can't be opened | Partial | Asking to join happens on Reddit. |
| 5.14 | Find one of your communities | Partial | Leaving from the full list opens Reddit. |
| 5.15 | Create a community | Blocked | Website only. No native form or dedicated reader. |

### 6. Writing and drafts

`Compose.kt`, `ComposeParts.kt`, `Shots.kt`, `Drafts.kt`, `Writing.kt`, `Reply.kt`

| Screen | Design | Status | Scope or gap |
| --- | --- | --- | --- |
| 06.01 | New post | Website | Choose a destination and prepare the draft locally. |
| 06.02 | Choose community | Partial | Post to opens above the draft. Restrictions appear after selection. The sheet reserves room for results. Keyboard checks are pending. |
| 06.03 | Text post | Website | Copy the words and finish on Reddit. |
| 06.04 | Pictures | Website | Pictures are picked and captioned here and chosen again on Reddit. |
| 06.05 | Pick pictures | Partial | Uses Android's own picker. |
| 06.06 | Picture caption | Website | Kept with the draft. |
| 06.07 | Video | Website | Chosen again on Reddit. |
| 06.08 | Link | Website | Check the address before handoff. |
| 06.09 | Poll | Blocked | The mobile form has no poll. It is kept as a draft or copied. |
| 06.10 | Poll length | Blocked | Duration is local to a poll draft. No mobile publishing form. |
| 06.11 | Markdown | Partial | Post opens Reddit with the words copied. |
| 06.12 | Add a link | Done |  |
| 06.13 | Flair and tags | Website | Chosen again on Reddit. |
| 06.14 | Something's missing | Partial | The minimum title length is unknown before Reddit's page. |
| 06.15 | Rules reminder | Partial | The button opens Reddit instead of posting. |
| 06.16 | Posting | Website | Reddit handles the outcome. |
| 06.17 | Uploading a video | Website | Reddit handles the outcome. |
| 06.18 | Posted | Website | Reddit handles the outcome. |
| 06.19 | Waiting for approval | Blocked | Reddit gives no known sign that a post waits for approval. |
| 06.20 | Not posted | Website | Reddit handles the outcome. |
| 06.21 | Leave composer | Done | Keep writing, save or discard. |
| 06.22 | Draft saved | Done |  |
| 06.23 | Drafts | Done | Open Drafts from Create. |
| 06.24 | Delete draft | Done | Confirm deletion of one or several selected drafts. |
| 06.25 | No drafts | Done |  |
| 06.26 | Crosspost | Website |  |
| 06.27 | Your post | Partial | Insights opens the ordinary post on Reddit. |
| 06.28 | Your post's menu | Website |  |
| 06.29 | Edit post | Website |  |
| 06.30 | Delete post | Website |  |
| 06.31 | Post deleted | Website | Reddit handles the outcome. |
| 06.32 | Insights | Blocked | Website only. No native form or dedicated reader. |

| Flow | Design | Status | Scope or gap |
| --- | --- | --- | --- |
| 6.1 | Write a text post | Website |  |
| 6.2 | Add a link inside the text | Done |  |
| 6.3 | Post pictures | Website |  |
| 6.4 | Post a video | Website |  |
| 6.5 | Post a link or a poll | Website | A poll can only be kept or copied. |
| 6.6 | Set flair and tags | Website |  |
| 6.7 | Send a post | Website |  |
| 6.8 | Leave the composer | Done |  |
| 6.9 | Continue or delete a draft | Done |  |
| 6.10 | Crosspost | Website |  |
| 6.11 | Edit or mark your post | Website |  |
| 6.12 | Delete your post | Website |  |
| 6.13 | See how your post is doing | Blocked | Website only. No native form or dedicated reader. |

### 7. Inbox and chat

`Inbox.kt`, `Mail.kt`, `Message.kt`, `Alerts.kt`, `Mine.kt`

| Screen | Design | Status | Scope or gap |
| --- | --- | --- | --- |
| 07.01 | Notifications | Partial | Mark all as read opens Reddit. |
| 07.02 | All read | Website |  |
| 07.03 | Notification options | Partial | No Mark as read for one alert. Hiding is on this phone only. |
| 07.04 | No activity | Done | Explore is available. Opening Inbox clears the local count. |
| 07.05 | Inbox options | Partial | Mark all as read opens Reddit. |
| 07.06 | On the lock screen | Blocked | Android gets a generic private alert. No safe background reply or mark-read operation. |
| 07.07 | Messages | Done | One preview line and a date per message. |
| 07.08 | A message | Partial | Reply opens Reddit. |
| 07.09 | Message options | Partial | Delete, unread, report and block open Reddit. |
| 07.10 | New message | Website | Compose locally. Send on Reddit. |
| 07.11 | Chats | Blocked | Chat runs on Reddit. No native conversation reader or sender. |
| 07.12 | No chats | Blocked | Chat runs on Reddit. No native conversation reader or sender. |
| 07.13 | Chat request | Blocked | Chat runs on Reddit. No native conversation reader or sender. |
| 07.14 | New chat | Blocked | Chat runs on Reddit. No native conversation reader or sender. |
| 07.15 | Conversation | Blocked | Chat runs on Reddit. No native conversation reader or sender. |
| 07.16 | Writing | Blocked | Chat runs on Reddit. No native conversation reader or sender. |
| 07.17 | Group chat | Blocked | Chat runs on Reddit. No native conversation reader or sender. |
| 07.18 | Message not sent | Blocked | Chat runs on Reddit. No native conversation reader or sender. |
| 07.19 | Message menu | Blocked | Chat runs on Reddit. No native conversation reader or sender. |
| 07.20 | Add to message | Blocked | Chat runs on Reddit. No native conversation reader or sender. |
| 07.21 | Not in chat | Blocked | Chat runs on Reddit. No native conversation reader or sender. |
| 07.22 | Chat details | Blocked | Chat runs on Reddit. No native conversation reader or sender. |

| Flow | Design | Status | Scope or gap |
| --- | --- | --- | --- |
| 7.1 | Go through notifications | Partial | Mark all read opens Reddit. |
| 7.2 | Quiet one kind of notification | Website |  |
| 7.3 | Answer from the lock screen | Blocked | No safe background writer. |
| 7.4 | Send a private message | Website |  |
| 7.5 | Read and manage a message | Partial | Delete, unread and report open Reddit. |
| 7.6 | Start a chat | Blocked | Chat runs on Reddit. |
| 7.7 | Answer a chat request | Blocked | Chat runs on Reddit. |
| 7.8 | Send chat messages | Blocked | Chat runs on Reddit. |
| 7.9 | React to, copy or delete a message | Blocked | Chat runs on Reddit. |
| 7.10 | Mute, hide or block a chat | Blocked | Chat runs on Reddit. |

### 8. Profiles and history

`You.kt`, `Profile.kt`, `ProfileAbout.kt`, `EditProfile.kt`, `History.kt`, `LocalData.kt`

| Screen | Design | Status | Scope or gap |
| --- | --- | --- | --- |
| 08.01 | Overview | Done | The owner’s header reserves space for details and Achievements while loading. Tap the name for the full bio. |
| 08.02 | Posts | Done |  |
| 08.03 | Comments | Done |  |
| 08.04 | Saved | Done | Filter Reddit items by posts or comments. This phone shows links saved explicitly for the verified account. |
| 08.05 | History | Done | The up arrow opens the post and never votes. |
| 08.06 | Clear history | Done | Clears the local list only. |
| 08.07 | Hidden | Partial | Unhide opens Reddit. |
| 08.08 | Upvoted | Partial | Vote withdrawal requires the post’s current arrow and a fresh result. |
| 08.09 | Downvoted, empty | Done |  |
| 08.10 | Achievements | Partial | Local artwork accompanies trophy titles. No verified achievement total. |
| 08.11 | Edit profile | Website |  |
| 08.12 | Change picture | Blocked | Website only. No native form or dedicated reader. |
| 08.13 | Social links | Blocked | Website only. No native form or dedicated reader. |
| 08.14 | Profile | Partial | Follow and Chat open Reddit. |
| 08.15 | Posts | Partial | Follow and Chat open Reddit. |
| 08.16 | Comments | Partial | Follow and Chat open Reddit. |
| 08.17 | About | Partial | Activity is counted on this phone. Verify the membership control and resulting state on a phone. |
| 08.18 | Following | Website |  |
| 08.19 | Person menu | Website |  |
| 08.20 | Block | Website |  |
| 08.21 | Blocked person | Website |  |
| 08.22 | Hidden activity | Partial | Cannot be told from an empty profile. |
| 08.23 | Suspended | Done | A suspension has its own notice. |
| 08.24 | No such person | Done |  |

| Flow | Design | Status | Scope or gap |
| --- | --- | --- | --- |
| 8.1 | Edit your profile | Website |  |
| 8.2 | Return to something saved or voted on | Partial | Verify Reddit list recovery and reversals. In This phone, check add, open, Back, confirmed removal, profile isolation and a damaged list. |
| 8.3 | Clear your history | Done |  |
| 8.4 | Unhide a post | Website |  |
| 8.5 | See your achievements | Done |  |
| 8.6 | Follow someone | Website |  |
| 8.7 | Block or unblock someone | Website |  |
| 8.8 | Open a profile that isn't available | Done |  |

### 9. Settings and storage

`Settings.kt`, `SettingsLists.kt`, `Prefs.kt`, `Appearance.kt`, `Offline.kt`, `Images.kt`, `KeptCard.kt`

| Screen | Design | Status | Scope or gap |
| --- | --- | --- | --- |
| 09.01 | Settings | Done |  |
| 09.02 | Account | Partial | No current values. Rows open Reddit. |
| 09.03 | Gender | Blocked | Website only. No native form or dedicated reader. |
| 09.04 | Location | Blocked | Website only. No native form or dedicated reader. |
| 09.05 | Profile | Website | Readable values and website links. Activity and follower visibility share a link. Permission to follow is separate. |
| 09.06 | Privacy | Website | Readable privacy values open Reddit. No separate activity-based ads switch. Clear history is local. |
| 09.07 | Ad topics | Website |  |
| 09.08 | Preferences | Website | Values are shown. Changes open Reddit. |
| 09.09 | App language | Blocked | English only. The website row changes Reddit preferences. |
| 09.10 | Content languages | Blocked | No verified language list. The row opens Reddit. |
| 09.11 | Comment sort | Done | Kept on this phone. Adds Reddit's own choice, which is the default. |
| 09.12 | Hidden words | Done | Add or remove words and phrases locally. |
| 09.13 | Notifications | Website |  |
| 09.14 | By community | Website |  |
| 09.15 | Quiet hours | Done | Local time, including overnight and all-day intervals. |
| 09.16 | Android permission | Done | Android controls delivery permission. |
| 09.17 | Chat and messages | Website | Values are shown. Changes open Reddit. |
| 09.18 | Blocked and muted | Done |  |
| 09.19 | Blocked people | Website |  |
| 09.20 | Muted communities | Website |  |
| 09.21 | Nobody blocked | Done |  |
| 09.22 | Feeds on this phone | Done | Autoplay is off by default, unlike the design. |
| 09.23 | Storage | Done | Text and stills only. See the replacement rule and account checks above. |
| 09.24 | Help and about | Partial | The applet cannot check for an update itself. |
| 09.25 | Sign out | Partial | Finished on Reddit. |

| Flow | Design | Status | Scope or gap |
| --- | --- | --- | --- |
| 9.1 | Change a setting | Website | Phone-only settings change here. |
| 9.2 | Turn on phone notifications | Done |  |
| 9.3 | Set quiet hours | Done |  |
| 9.4 | Set the usual comment order | Done |  |
| 9.5 | Hide posts containing a word | Done |  |
| 9.6 | Manage blocked people and muted communities | Website |  |
| 9.7 | Free up space | Done | Rows already on screen can stay until the next load. |
| 9.8 | Sign out | Partial | Finished on Reddit. |
