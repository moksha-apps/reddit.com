# Reddit tasks

Use the matching sections of the [product specification](SPEC.md) for scope. Unchecked tasks include implementation gaps and device checks that remain open for this build. The [earlier device results](docs/verification.md) describe a different build.

## 1. Accounts and onboarding

- [ ] Sign in for the first time.
- [x] ✅ At `79f17d7`, WebView showed public Popular posts while the separate listing request returned HTTP 403.
- [x] ✅ On the phone at `ff25c7f`, Welcome opened guest Popular on WebView and shared GeckoView. Neither showed public posts. Open Reddit in WebView showed a prompt to join communities in the Reddit app.
- [x] ✅ Synthetic checks read delayed Popular cards in site order without requesting the restricted listing. They reject duplicates, hidden cards, mismatched links, stale documents and changes in account proof.
- [x] ✅ In a synthetic test, a page change woke the guest reader and it returned two cards together. The reader stopped observing after delivery or cancellation and returned no cards if the guest signed in during the wait.
- [x] ✅ Synthetic pages distinguished visible app, sign-in and access notices from hidden or unknown text. A standalone app prompt left the account unverified.
- [x] ✅ Synthetic guest community and search reads omitted cookies, dropped replies after navigation, document replacement or sign-in, and made one request each for HTTP 401, 403, 429 and 503.
- [ ] ⚠️ On both phone browsers, check the new choices while Popular loads and when Reddit shows a prompt. Try interests, popular communities, lookup by name, search and sign-in. Confirm that shortcuts never appear as live posts.
- [ ] Compare any live Popular cards with the website. Check that Back can show late cards from the same page. Verify that an unrelated site visit does not retry a refused list and that a sign-in or redirect discards pending guest results.
- [ ] On a phone, scroll Welcome while the account check runs. Check that "Browse without an account" and "Sign in on reddit.com" stay visible once available. Try both paths separately.
- [ ] Open Explore interests, Theme and Moksha Settings while waiting. Check that recovery controls remain reachable above the footer at the largest text size.
- [ ] Pick interests and open a matching shortcut. Verify that joining requires a separate sign-in and tap.
- [ ] Switch between two signed-in profiles and verify that each restores only its own drafts and searches.
- [ ] Reorder profiles and reopen. Remove a temporary named profile and verify browser data removal across restart.
- [ ] Add another account.
- [x] ✅ Host tests accept community, discussion and profile links and reject unsupported hosts, writes and settings routes.
- [ ] Open a Reddit post, community or profile link through Android, choose an account and cancel a second link without leaving the current screen.
- [ ] Manage or remove an account.
- [ ] Sign in again after Reddit signs you out.

## 2. Feed controls and posts

- [x] ✅ Synthetic checks match article links after removing common tracking fields and keep different article identifiers distinct.
- [ ] Check News groups across pages, promoted and affiliate labels when supplied, and sensitive titles in the discussion picker.
- [ ] Change how a feed is sorted.
- [ ] ⚠️ The guest Popular reader takes up to 40 posts from the public page. Check Sort and region on Reddit, Continue on Reddit, pull to refresh and Back. Confirm the website’s supported sort and country choices before adding native guest controls.
- [ ] Change the view.
- [ ] Vote on a post.
- [ ] Vote in a poll.
- [ ] Save a post.
- [ ] Follow a post.
- [ ] Hide a post or see fewer like it.
- [ ] Share a post.
- [ ] Copy a link or text.
- [ ] Open a covered post.
- [ ] ⚠️ Dedicated ad containers are omitted. Check which labels and ad controls Reddit supplies for promoted posts and which require opening the site.
- [ ] Report something.
- [ ] Get help for someone.
- [ ] Mute a community from a post.

## 3. Post detail and discussion

- [ ] Read a thread.
- [ ] Confirm Reddit accepts Live order. Check that refresh stops away from the top or while the app is hidden.
- [ ] Search loaded comments by author or text. Clear the search and verify that spoilers stay covered.
- [ ] Show only comments by the post author, fold or expand all roots, and collapse a branch from its guide.
- [ ] Vote on a comment.
- [ ] Write a comment or reply.
- [ ] Edit your comment.
- [ ] Delete your comment.
- [ ] Look at a picture and save it.
- [ ] Look through a gallery.
- [ ] Watch a video.
- [ ] Open the viewer’s discussion panel, scroll comments and collapse with Back. Check video position and gallery selection.
- [ ] Open a supported article in WebView and try Reader. Scroll down and back up to check the compact and full return header. With the discussion preference enabled, verify that returning opens the linked post’s discussion.
- [ ] Cancel an outside link and verify the original feed position. Check that GeckoView offers a route to Moksha Settings for outside links.
- [ ] ⚠️ A simultaneous article and discussion panel still requires support from the isolated link view.

## 4. Explore and search

- [ ] Find and join a community.
- [ ] ⚠️ Explore opens Answers on Reddit. Check a question, follow-up, progress, history and clearing options on that page.
- [ ] Search as a guest on both engines. Check suggestions, results, an empty query result and the website handoff. Verify that Back restores Popular.
- [ ] When signed in, check search results for posts, communities, comments, media and people. Check time filters and sorting.
- [ ] Clear recent searches.
- [ ] Search inside a community.

## 5. Community membership

- [x] ✅ Host checks accepted plain names and r/name, and rejected special feeds, combined feeds, URLs and extra path segments.
- [ ] Open a community while Popular is unavailable on each engine. Check public posts against Reddit, try the website handoff when access fails and return to Popular.
- [ ] Show only one flair.
- [ ] Leave a community.
- [ ] Choose how much a community notifies you.
- [ ] Favourite a community.
- [ ] ⚠️ Verify user flair on Reddit. The mobile community page previously offered no control for it.
- [ ] Message the moderators.
- [ ] Make a custom feed.
- [ ] Share, copy the link and delete a test feed. Check editing on Reddit and whether a feed can be duplicated.
- [ ] Add a community to a custom feed.
- [ ] Ask to join a private community.
- [ ] Open an adult or quarantined community.
- [ ] Recover from a community that can't be opened.
- [ ] Find one of your communities.
- [ ] Create a community.

## 6. Publishing and drafts

- [ ] Write a text post.
- [ ] Add a link inside the text.
- [ ] Post pictures.
- [ ] Post a video.
- [ ] Post a link or a poll.
- [ ] Set flair and tags.
- [ ] Send a post.
- [ ] Leave the composer.
- [ ] After process death, continue and delete local drafts from You. Check that rejected submissions keep their text and that files require another selection.
- [ ] Crosspost.
- [ ] Edit or mark your post.
- [ ] Delete your post.
- [ ] See how your post is doing.

## 7. Inbox

- [x] ✅ Synthetic mail checks distinguish rejected and empty replies and retain the Sent destination and cursor.
- [ ] Go through notifications.
- [ ] Quiet one kind of notification.
- [ ] Send a private message.
- [ ] Verify Received, Unread and Sent separately, open a message and check reply and management options on Reddit.
- [ ] ⚠️ Chat opens on Reddit. Verify requests, attachments, moderation and draft recovery before treating these as supported on mobile.
- [ ] Answer a chat request.
- [ ] Send chat messages.
- [ ] React to, copy or delete a message.
- [ ] Mute, hide or block a chat.

## 8. Profiles and history

- [ ] Edit your profile.
- [ ] Return to something saved or voted on.
- [ ] Pause and clear the local list of opened discussions. Confirm that it omits covered titles and stays separate from history on Reddit.
- [ ] Unhide a post.
- [ ] See your achievements.
- [ ] Follow someone.
- [ ] Block or unblock someone.
- [ ] Open a profile that isn't available.

## 9. Account and app settings

- [ ] Change a setting.
- [ ] Check allow, deny and revoke for Android notification permission. Verify the right profile opens after tapping an alert.
- [x] ✅ Host checks cover every minute of the day for same-day, overnight and all-day quiet hours.
- [ ] Check quiet hours on Android. Verify no alert shows message content.
- [ ] ⚠️ Alerts check Reddit while the app is open. Background delivery and lock-screen replies need separate account proof and review.
- [ ] Set the usual comment order.
- [ ] Hide posts containing a word.
- [ ] Manage blocked people and muted communities.
- [ ] Check picture cache size and cleanup separately from offline feeds. Confirm that saved pictures remain intact.
- [ ] Sign out.

## Interaction details

- [ ] Preserve each feed's view choice and provide alternatives to swipe voting and saving.
- [ ] Show the selected choice in sheets.
- [ ] Offer Undo on reversible feed and membership changes.
- [ ] Keep recent queries on this phone.
- [ ] Check removing community scope, flair filters, author search and opening the parent of a comment result.
- [ ] Show trending terms when Reddit supplies them.
- [ ] Verify that moving pictures earlier or later changes the order offered to Reddit.
- [ ] Check dragging and arrow ordering, then reopen a draft and recover unassigned notes.
- [ ] ⚠️ Captions, descriptions and links appear as numbered text in the post body. Confirm native gallery metadata support before offering it.
- [ ] ⚠️ The app offers 16 pictures in one file transfer. Verify a second transfer and Reddit’s actual limit before offering 20.
- [x] ✅ Synthetic forms check the supplied title limit, available tags, required flair and a missing form.
- [ ] Verify the title limit and required flair against each form. Confirm that the brand affiliate switch appears when available and stays set after submission.
- [ ] ⚠️ Check three days by default and one to seven days in a local poll draft. The phone form did not offer poll creation. Check copy and restore separately.
- [ ] Show upload and Answers progress.
- [ ] Handle missing, banned, restricted and quarantined communities separately.
- [ ] Explain how to continue from empty feeds, drafts, chats and searches.

## Preference coverage

- [ ] Check help, content policy, version, app info and data requests. Verify a supported update path.
- [ ] Check that people can read the font licenses in the app and add any missing dependency notices.
- [ ] Set gender, feed location, profile maturity, activity visibility by community, follower visibility, discoverability and ad personalization or topic exclusions.
- [ ] Choose app and content languages, translation, mature content and blur, recommendations, hidden words, blocked people and muted communities.
- [ ] Set comment defaults, automatic moderator folding, link handling and the attached post panel.
- [ ] Reopen after changing the opening feed, density, autoplay, tap-to-load previews, jump button and text size. Check layout at the largest setting.
- [ ] Use both right-swipe choices and the left-swipe vote. Check locked discussions, horizontal galleries and the same actions by tap.
- [ ] Set alert categories, per-community levels and quiet hours.
- [ ] Control chat and message eligibility, online presence and Android notification permission.
- [ ] Report media and offline feed space separately and allow downloaded media cleanup.

## Recovery and decisions

- [ ] Distinguish loading, empty collections, offline, failed requests, expired sessions, rate limits and changed pages.
- [ ] Preserve rejected posts, replies and chat drafts. Revert refused votes and reconcile uncertain sends.
- [ ] Validate site labels, limits, report choices, sort options and archival rules before relying on them. The original exploration could not verify Reddit live.
- [ ] Resolve conflicts between feed and post swipes, archived voting, achievement totals, stale Join and deleted rows, signed-out badges and the destination after one account signs out.
- [ ] Define draft selection actions and the ownership of reading preferences. Specify entry points for interests, crisis help, challenges, rules, quarantine, captions, Android permission and Top time ranges.

## Remaining verification

- [x] ✅ All 18 existing Node tests, Kotlin reading rules, strict TypeScript, the applet check and the default Dev build passed. Android lint reported 22 warnings and no errors.
- [x] ✅ The Dev APK signature verified. Its browser trust policy, page module, Reader script, four font files and both font license notices matched their inputs byte for byte.
- [x] ✅ Code review through `5f883dd` found no open issues in the feed layout or guest reader timing change.

### Guest reader timing

On a Mac, a Node fixture timed guest Popular reads of 20 synthetic cards. Each median covers 15 samples per revision and excludes browser work, network time and drawing.

| When the cards appeared | `9e38a6f` median | `5f883dd` median |
| --- | ---: | ---: |
| Already present | Under 1 ms | Under 1 ms |
| After 15 ms | 152 ms | 43 ms |
| After 175 ms | 304 ms | 203 ms |

With a synthetic app prompt and no cards, the median reader time was 6,502 ms before notice detection and under 1 ms with it. Each run used three samples. Both medians for 20 cards already present stayed under 1 ms over 15 samples each.

- [ ] On a phone, time the interval between choosing "Browse without an account" and seeing the first live native Popular card in each engine. Record access failures separately.

### Layout and navigation

- [x] ✅ Welcome, guest Popular and Search passed visual inspection in Android Studio Layoutlib previews with sample data before the new fallback.
- [ ] Check the guest choices and lookup keyboard in all three themes at large text sizes. Confirm the active field and submit button stay reachable.
- [ ] On short and tall phone screens, check that the waves stay inside the banner and clear of the Welcome heading. Use TalkBack to check the heading, status updates and footer buttons.
- [x] ✅ An earlier Dev upgrade showed the Moksha palette during startup and recovery.
- [ ] Check the default Moksha theme on Welcome, Popular and Search. Look for cream bars and sheets, a white reading area, Zen Maru Gothic text and IBM Plex Mono counts and times.
- [ ] Choose Classic Light, Classic Dark and then Moksha theme from Welcome or You. After each restart, check the selected theme in the picker and on Popular and Search. Check the picker during recovery too.
- [ ] In each theme, check the outlined plus and Create label, the selected tab line on the bottom bar and side rail, rounded-square community pictures and round profile pictures.
- [ ] Check vote colors and unread count contrast in each theme. At the largest text size, check that badges, counts and navigation labels stay legible.

### Browser access and accessibility

- [x] ✅ On an earlier Dev upgrade, Moksha Settings opened during recovery with Android System WebView selected. Back returned to recovery.
- [ ] ⚠️ GeckoView sometimes reported an unreadable page on the phone. Check Reconnect, Open Reddit and Moksha Settings after a browser failure, then check the guest feed’s reload and website actions. Verify a silent startup or guest read offers recovery within eight seconds on both engines.
- [ ] Use TalkBack during a network failure and a website visit. Verify that only the foreground controls can receive focus and that the hidden action page adds no duplicate retry button.
- [ ] Confirm the first signed-in website visit, receipt recovery, sign-out and expiry still work with the second browser page deferred.
- [ ] Open You, Settings, then Moksha Settings with TalkBack enabled. Check the spoken labels, focus order and focus after closing the dialog.
- [ ] With test data, start a diagnostic recording. Confirm the timer and Stop control stay visible across navigation, then stop and preview the report.
- [ ] Delete the test report and reopen the menu. Confirm the report actions disappear.
- [ ] Inspect the app icon in the Android launcher and confirm the artwork is centered and recognizable.

### Distribution

- [ ] When verifying Lite for distribution, repeat the menu and recording checks with the shared renderer.

### Mobile site and recovery

- [ ] Verify two-account isolation and expiry between staging a write and pressing the control. Check guest searches and drafts after sign-out and process death.
- [ ] Check a successful direct message with a controlled recipient, private-community gates and consent exits. Earlier checks covered refusal only for direct messages.
- [ ] Recheck site handoffs for custom feed edits and verify current phone support before promising poll creation, comment attachments or user flair.
- [ ] Use controlled replies to check stale reversals, missing Unblock controls, closed polls, hidden scores, profile discussion links and late replies after sorting.
- [x] ✅ Exercise split Unicode rows, stale continuations, changed owners, aborted reads and rate-limit status in synthetic reader tests.
- [x] ✅ Reject a prefetched home feed after an account change before or during retrieval in a synthetic test.
- [ ] Repeat oversized discussion checks on the emulator and confirm that errors reveal no private information.
- [ ] Repeat the [scroll measurements](docs/verification.md#speed) on an approved phone. The emulator exceeded both percentile targets.
- [ ] During distribution checks, verify Lite consent and reconnect.
