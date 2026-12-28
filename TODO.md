# Reddit tasks

The sections follow the [product specification](SPEC.md). The descriptions cover the current source. Where the app opens a website, Reddit decides which controls appear. Checked items name the evidence. The [earlier emulator results](docs/verification.md) cover a different build.

## 1. Accounts and onboarding

Welcome offers guest browsing, interests and sign-in. Reddit handles login, challenges and sign-out. While Popular loads or has no posts, guests can try suggested communities, enter a name, search or open Reddit. The shortcuts come from a local list. Reddit supplies the rankings on its own page.

- [x] ✅ At `79f17d7`, WebView showed public Popular posts while the separate listing request returned HTTP 403.
- [x] ✅ On a Samsung phone at `ff25c7f`, Welcome opened guest Popular in WebView and shared GeckoView. Neither showed public posts. Opening Reddit in WebView showed a prompt to join communities in the Reddit app.
- [x] ✅ On Samsung at `2005dff`, Browse showed shortcuts while Popular was loading. Popular finished without posts. The Science shortcut and manual lookup for books opened the named communities. Selecting only Books in interests showed just that shortcut. It opened and the previous interests were restored.
- [x] ✅ Synthetic checks read delayed Popular cards in site order without requesting the restricted listing. They excluded duplicates, hidden cards, mismatched links and results from a stale document or changed account.
- [x] ✅ A synthetic page change delivered two cards together. Observation stopped on delivery or cancellation. Signing in during the wait returned no guest cards.
- [x] ✅ Synthetic pages distinguished visible app, sign-in and access notices from hidden or unknown text. An app prompt alone left the account unverified.
- [x] ✅ Synthetic guest community and search reads omitted cookies and discarded replies after navigation, document replacement or sign-in. Each HTTP 401, 403, 429 and 503 case made one request.
- [ ] On both engines, repeat the guest choices during loading and after a prompt. Check interest selection, shortcuts, name lookup, search and sign-in. Keep suggested shortcuts separate from live posts. Joining should require a separate tap after sign-in.
- [ ] Confirm live guest Popular cards against Reddit on both engines. Use Back to check for late cards on the same page. Check that unrelated visits do not retry a refused list and that redirects or sign-in discard pending results.
- [ ] Scroll Welcome during the account check. Try both footer buttons, Theme, interests and Moksha Settings at the largest text size.
- [ ] Sign in for the first time, reconnect after expiry and sign out of one of two accounts. Check the landing screen, unread badges and whether the other account stays signed in.

The account picker manages browser profiles. Local data uses separate keys for guests and verified accounts. Incoming Reddit links offer the current profile, a switch or cancellation.

- [x] ✅ Host checks accepted community, discussion and profile links and rejected unsupported hosts, writes and settings routes.
- [ ] Open each link type through Android. Choose a different account, then cancel another link and check that the original screen stays in place.
- [ ] Add, switch and reorder two profiles. Check that each profile shows only its own feed data, drafts, inbox, history, searches and reading settings after restart. Remove a temporary profile and check that its local and browser data stay gone.

## 2. Feed controls and posts

The navigation bar has Home, Explore, Create, Inbox and You. Create opens over the current screen. Home uses a sheet for feeds, favorites and custom feeds. For you, Following, Latest, Popular and News keep separate list positions in memory. Guests see Popular and News. News groups discussions by article link.

Signed-in Popular and community screens offer Best, Hot, New, Top with a time range and Rising. Region selection opens Reddit. Guest Popular reads up to 40 cards on the public page and sends sorting and further browsing to Reddit.

- [x] ✅ Synthetic checks grouped article links after removing common tracking fields and kept different article identifiers distinct.
- [ ] Check that the feed sheet covers the drawer's quick access to communities and custom feeds. Switch feeds, scroll, refresh and use Back to check each list's position. Check News groups across pages and covered titles in the story picker.
- [ ] Compare sorts, Top periods, country choices and continuation with Reddit on each engine. Verify that changing order while loading cannot mix lists.

The "Previously opened" badge uses this profile's last 100 discussions on the phone. At the end of a feed, the app checks every displayed post and each discussion in a grouped story before saying they have all been opened. Guest Popular keeps its link to continue on Reddit.

- [ ] Check the badge in all three layouts and search results. Reopen the app, change profiles, pause and clear history. Verify the end message with one unread story, with filters and with another page available.

Post cards handle text, links, polls, pictures, galleries, video and crossposts. Menus offer actions according to the post and owner. Reports open the post on Reddit. "Get help for the author" points to the author's Reddit profile menu.

- [ ] Check attribution, flair, locked, archived and removed states, spoiler and mature covers and affiliate and promoted labels. Dedicated ad containers are skipped. Check what disclosure and ad controls Reddit supplies.
- [ ] Verify post votes, closed and open polls, save, follow, reply notifications, hide, "Show fewer posts like this" when offered, mute and block. Check outcomes against Reddit.
- [ ] Check sharing, copying links and text, report choices and the help destination without submitting a report or request.

## 3. Post detail and discussion

Discussions have formatted text, author and moderator labels, branch folding, a button to jump to the next top-level comment and a search over loaded text and authors. Discussion options include author filtering, fold all, expand all and reload. Live checks for new comments every 30 seconds near the top of a visible full discussion.

- [ ] Verify Best, Top, New, Controversial, Old, Q&A and Live against Reddit. Check that Live pauses away from the top, in a single conversation and when the app is hidden.
- [ ] Fold by header and guide line. Check hidden counts, missing parents, more replies, the next root and automatic moderator folding. Search, filter to the post author and clear filters without uncovering spoilers.
- [ ] Check comment votes, replies, editing and deletion, reply notifications, save, follow, copy and share by ownership. Open the author's profile to block them. Check the comment report destination on Reddit.

The picture and video viewer has a collapsible discussion panel. Outside articles use an isolated WebView with Reader on supported pages. "Return to discussion" opens the linked discussion when the article closes. GeckoView offers Moksha Settings for outside links.

- [ ] Save a picture, change gallery pages and play a video with captions. Open and scroll the discussion, then collapse it with Back. Check the selected picture and playback position.
- [ ] Check outside-link confirmation, cancellation, feed position and the compact and full Reader header. Try the return preference and the GeckoView settings path.
- [ ] Support a collapsible discussion alongside an open article in the isolated link view.

## 4. Explore and search

Explore shows topics and suggested communities. Search offers suggestions and recent terms, a removable community filter, flair shortcuts and an author query from a profile. Results separate posts, communities, comments, media and people. Comment results with a post ID offer "Parent post".

- [ ] Join from a suggestion. Check all five result types, community scope, removing that scope, flair, author and parent links. Check time ranges and Relevance, Hot, Top, New and Comment count where offered.
- [x] ✅ On Samsung at `2005dff`, the native guest search for books reported restricted access. "Open Reddit" showed results for the same query. Back returned to the search, then to guest Popular.
- [x] ✅ On Samsung at `96dd73c`, a guest opened Search while Popular was still loading and selected books from recent searches. Native search reported restricted access. "Search on Reddit" appeared above "Retry search" and opened live results for the same query on Reddit's website. Back restored the original search with both buttons.
- [ ] Repeat the website visit and Back in both browser engines. Check that Reddit receives the selected community, result type, sort and time range. Confirm that Back alone does not retry the refused search.
- [ ] Tap "Retry search" and check that the app requests the same query once. Verify live native results and a confirmed empty search separately.
- [ ] Remove one recent query and clear the rest. Check after restart.
- [ ] Show trending terms when Reddit supplies them, separately from recent searches.
- [ ] Explore opens Answers on Reddit. Check question progress, follow-ups, history and clearing there. The app has no separate Answers editor or history screen.

## 5. Community membership

Community pages show the banner, membership, Posts, Highlights from pinned posts, Media and Wiki when available. Flair choices come from loaded posts. About lists rules and moderators. The menu includes moderator mail and opens Reddit's queue for moderators.

- [x] ✅ Host checks accepted plain community names and r/name. They rejected special feeds, combined feeds, URLs and extra path segments.
- [x] ✅ On Samsung at `2005dff`, the native r/books list reported restricted access. "Open Reddit" showed r/books on the website. Back returned to the community, then to guest Popular.
- [ ] On both engines, open a community while Popular is unavailable. Compare any native posts with Reddit. For a refused r/books listing, check that "Open r/books on Reddit" appears before "Retry posts". Try a long name at large text sizes. Check Back and retry separately.
- [ ] Check sorting, flair filters, highlights, media, wiki pages, rules and moderator contact. Add links to related communities when available.
- [ ] Find joined and favorite communities, join, leave, favorite and mute. Check All new posts, Popular posts and Off against the site's notification level.
- [ ] Verify setting user flair. The earlier phone layout offered no control for it.
- [ ] Check separate explanations for missing, banned, restricted, private, adult and quarantined communities. Verify that access requests and consent stay on Reddit and that cancellation returns safely.
- [ ] Open "Create a community" from You and Your communities. Check that Reddit's creation page loads for eligible accounts, handles restrictions and returns on Back. Check the moderation queue separately.

Custom feeds support creation, changes to people and communities, sharing, copying a link and deleting an owned feed. "Edit on Reddit" opens the feed page.

- [ ] Verify membership changes and sharing on a test feed. Check name and description edits on Reddit and deletion of a test feed.

"Copy custom feed" offers a visit to Reddit or a new private feed. The app lists communities from loaded posts. Each switch changes one membership after the new feed is created. Quiet communities, people and feed settings can be missing.

- [x] ✅ Host checks rejected an unchanged destination, a different owner and malformed paths. A synthetic creation form rejected a changed or detached privacy switch and ignored unrelated paths in the response.
- [ ] Verify private creation, an interrupted response, membership changes and Back with a test feed. Check that the source stays unchanged. Confirm whether Reddit offers a complete duplicate and how to include members without recent posts.

## 6. Publishing and drafts

Create offers text, pictures, video, link and a local poll draft. The composer uses Reddit's title limit when available and otherwise uses 300 characters. It shows form, file selection, upload and posting status. Picture notes become numbered body text. A transfer accepts up to 16 pictures or one video.

- [x] ✅ Synthetic forms covered a supplied title limit, available tags, required flair and a missing form.
- [ ] Switch modes while preserving title and destination. Verify the actual title and body limits, community rules, required flair, mature, spoiler and brand affiliate choices on each form.
- [x] ✅ Kotlin host checks covered Markdown insertion and a local preview for bold, italic, strikethrough, code and inline links. They included Unicode text, insertion at the cursor, parentheses in web addresses and rejection of invalid link targets.
- [ ] Try selection, the keyboard and link insertion in post bodies, replies and edits in all three themes. The app sends plain text. Check how Reddit displays the Markdown symbols. Rich text editing and preserving existing formatting in edited posts still need work.
- [ ] Drag pictures and use the move buttons. Check order, captions, links and descriptions in the resulting body. Verify gallery metadata support and a second transfer before offering 20 images.
- [ ] Keep, copy and reopen a poll draft. Check the three-day default and each duration from one to seven days. Try changing only the duration or adding an empty choice before leaving. Publishing needs a supported Reddit form. The earlier mobile form offered no poll creation.
- [ ] Check text, link, picture, video and crosspost submissions, including progress, rejection and interruption. Verify edits, marks, deletion and the post insights destination on Reddit.

Under You, "Drafts on this phone" lets you continue a post or message, copy text or delete a draft. For replies, edits and crossposts, use "Open discussion" and choose the original action to restore the text. Older comment drafts without a stored post ID still need a manual search. "Drafts on Reddit" opens the website.

- [x] ✅ Kotlin host checks covered discussion links for a post reply, comment edit and crosspost. They rejected missing or invalid parent IDs for comments. Copy checks covered a title alone, links, picture notes and poll choices with the duration.
- [ ] Reopen each discussion from a draft on a phone. Check the right comment opens, the matching action restores the text and Back returns to Drafts. Try an unreadable draft and a discussion that Reddit removed.

- [ ] Check autosave, Keep, Discard, reopening after process death and deleting only the selected draft. Verify that rejected submissions retain text, attachments need reselection and unassigned notes can be copied back.

## 7. Inbox

Activity links to alert sources and offers "Mark all as read". The Messages tab separates Received, Unread and Sent. The app can compose mail and reply to received messages. Comment replies open their discussion. Chat opens Reddit's website.

- [x] ✅ Synthetic mail checks distinguished rejected and empty replies and retained the Sent destination and cursor.
- [ ] Check unread grouping, individual read state, mark all and category controls. Confirm which mail management actions require Reddit.
- [ ] Check the three folders, direct mail, replies and moderator mail with controlled recipients. Earlier direct-message checks covered refusal only.
- [ ] On Reddit, check chat requests, sending, attachments, reactions, copy, deletion, mute, hide, block and recovery of rejected drafts. Check the empty chat state.

The app checks for activity only while open. Phone alerts use the current profile label and a generic message. Quiet hours use local time.

- [x] ✅ Host checks covered every minute of the day for same-day, overnight and all-day quiet hours.
- [ ] In Phone notifications, allow, deny and revoke Android permission. Confirm quiet hours, profile label, hidden message contents and the destination after a profile switch. Ignore an alert for a stale account.
- [ ] Design background delivery and Android replies with fresh account and conversation checks before sending. The current alert opens the inbox.

## 8. Profiles and history

Public profiles show Overview, Posts, Comments, karma and a description. Only the owner sees Saved, History on Reddit, Hidden, Upvoted and Downvoted. Settings offers display name, About and profile maturity. Avatar, banner, links and achievements open Reddit.

- [ ] Check follow, block, unblock, private activity and unavailable users.
- [x] ✅ Synthetic profile reads separated HTTP 403 and 404, explicit suspension, malformed or missing data and a valid profile.
- [x] ✅ Synthetic menus covered Hide and Unhide with and without "post" in both directions. The reader skipped an already satisfied change and declined an unrelated label. No write ran.
- [ ] On a device, check restricted, suspended and missing profiles. Return from Reddit and check that fresh profile data clears the notice.
- [ ] Open Hidden after restart. Check "Show post again" on the card and in the menu, Undo, refusal and a late page. Confirm that a hidden score alone never hides a post.
- [ ] Check profile edits, saved posts and comments and voted items. Compare achievement totals on Reddit separately from profile trophies.
- [ ] In "Opened on this phone", check the 100-discussion limit, generic titles for mature posts and spoilers, pause and clear. Verify that History on Reddit stays intact.

## 9. Account and app settings

Settings includes profile, privacy, content and notification controls. Account, privacy and connected apps, data requests, email and Premium open Reddit. Help and content policy open external pages. App info opens Android settings.

- [ ] Check website destinations for credentials, two-step sign-in, account deletion, connected apps, data requests, blocked people, muted communities, email and Premium without making account changes or purchases. Locate advertising and award controls on Reddit.
- [ ] Check original-page access, Help center, Content policy, version and App info. Verify a supported update path.
- [ ] Open Licenses in Moksha Settings offline on a phone. Read and scroll through both font licenses. Check dependency notice coverage separately.

## Interaction details

- [ ] Set Card, Classic and Compact views for different feeds and restore the default. Check the selected choice in each sheet after restart.
- [ ] Try swipe left to upvote and both right-swipe choices, save and reply. Check equivalent taps, swipes off, horizontal galleries and locked discussions.
- [ ] Check inline Undo after hiding a post and Undo after save, unsave, join and leave. Review which other reversible actions need Undo.
- [ ] Check that empty feeds, searches, drafts and inbox folders explain the next action.

## Preference coverage

Phone-wide choices include theme, default density, text size, media loading, autoplay, adult picture covers and swipes. Local profile settings include feed view overrides, opening feed, hidden words, comment order, moderator folding, jump button, outside-link confirmation and return to discussion.

- [ ] Restart and switch profiles to check which preferences follow the account. Check autoplay, tap-to-load previews, hidden words and larger text on actual lists.
- [ ] Verify profile maturity, allowing followers, search visibility, chat eligibility, partner ad personalization, seven sensitive ad topics, mature content, website blur and alert categories against Reddit.
- [ ] Locate or add controls for gender, feed location, per-community activity visibility, follower visibility, recommendations, private message eligibility and online presence.
- [ ] Check Reddit's account language options. Provide separate choices for app language, content languages and translation.
- [ ] Confirm picture cache sizes in memory and on disk. Clear previews across profiles without deleting saved pictures or drafts. Offline feeds have no stored copies. Provide separate cleanup for downloaded media.

## Recovery and decisions

- [x] ✅ In Kotlin host checks with a simulated reader, a refused guest list stayed idle on return. An explicit retry recovered the first page or the failed next page and kept earlier rows. Offline, rate-limited and empty replies stayed distinct from access refusals.
- [x] ✅ Synthetic website actions kept the submitted search, result type, sort, time range and community. They ignored stale taps after the query, foreground screen, session or account state changed.
- [ ] Exercise loading, empty, offline, refusal, rate limit, expired session and changed-page states separately. Check the action offered in each case.
- [ ] Confirm rejected votes revert and uncertain sends require review before retry. Check preservation of post, reply and mail text and the outcome after reopening.
- [ ] Compare live labels, limits, sort choices, report options and archived voting rules before relying on them. Check stale Join state and deleted rows after refresh.

## Remaining verification

- [x] ✅ At `96dd73c`, all 18 existing Node tests, Kotlin reading rules, strict TypeScript, the applet check and the default Dev build passed. Android lint reported 22 warnings and no errors.
- [x] ✅ At `96dd73c`, the Samsung phone accepted an in-place Dev update with the same signer and version code 1.
- [x] ✅ The Dev APK signature verified. The generated browser trust policy, applet manifest and page module matched the APK byte for byte. So did the platform Reader at `res/raw/moksha_reader.js`, the four fonts and their two OFL notices.
- [x] ✅ The APK defines `LicenseNoticesKt` in its DEX files. Both font notices decoded as UTF-8 and fit within the viewer's length limit.
- [x] ✅ The guest recovery review closed with no outstanding findings at `5efb6ae`.

### Guest reader timing

Each Samsung measurement covers one cold start after an in-place Dev update. Both builds were debuggable and network conditions varied. Neither run established a time to the first native Popular post. At `2005dff`, Popular showed no native cards. At `96dd73c`, the guest opened Search while Popular was still loading.

| Revision | Time to first display | Janky frames in the first ten seconds |
| --- | ---: | ---: |
| `2005dff` | 2,761 ms | 23 of 47 |
| `96dd73c` | 2,100 ms | 14 of 19 |

On a Mac, a Node fixture timed guest Popular reads of 20 synthetic cards. Each median covers 15 samples per revision and excludes browser work, network time and drawing.

| When the cards appeared | `9e38a6f` median | `5f883dd` median |
| --- | ---: | ---: |
| Already present | Under 1 ms | Under 1 ms |
| After 15 ms | 152 ms | 43 ms |
| After 175 ms | 304 ms | 203 ms |

With a synthetic app prompt and no cards, the median reader time was 6,502 ms before notice detection and under 1 ms with it. Each run used three samples. Both medians for 20 cards already present stayed under 1 ms over 15 samples each.

- [ ] On a phone, time the interval between choosing "Browse without an account" and seeing the first live native Popular card in each engine. Record access failures separately.

### Layout and navigation

Welcome clips the waves to the banner. The introduction scrolls while the guest and sign-in buttons stay in the footer. Welcome and You share one theme choice on this phone. Moksha is the default. The other choices are Classic Light and Classic Dark. The app bundles Zen Maru Gothic Regular, Medium and Bold for reading and IBM Plex Mono Regular for counts, times, code and short labels.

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
- [ ] GeckoView sometimes reported an unreadable page on the phone. Check Reconnect, Open Reddit and Moksha Settings after a browser failure, then check the guest feed's reload and website actions. Verify a silent startup or guest read offers recovery within eight seconds on both engines.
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
- [ ] Check which comment attachments the mobile site accepts, including pictures and GIFs.
- [ ] Use controlled replies to check stale reversals, missing Unblock controls, closed polls, hidden scores, profile discussion links and late replies after sorting.
- [x] ✅ Synthetic reader checks covered split Unicode rows, stale continuations, changed owners, aborted reads and rate limits.
- [x] ✅ Synthetic checks rejected a prefetched home feed when the account changed before or during retrieval.
- [ ] Repeat oversized discussion checks on the emulator and confirm that errors reveal no private information.
- [ ] Repeat the [scroll measurements](docs/verification.md#speed) on an approved phone. The emulator exceeded both percentile targets.
- [ ] During distribution checks, verify Lite consent and reconnect.
