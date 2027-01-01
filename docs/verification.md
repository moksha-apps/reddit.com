# What was checked in the Reddit applet

Problem ID: reddit-applet

Problem: Build a new Reddit applet from scratch on the Moksha platform

Spirit animal: 🦝 Raccoon

## January 1, 2027

The default Dev APK at `b2d5626` passed the applet check, TypeScript, lint and all 18 existing reader tests. The Kotlin quiet-hours and incoming-route check also passed. Guest Popular now skips mismatched destinations. The account-loss and cancellation cases use fixtures. The signed-in phone session remained in place.

On a Samsung SM-M307F, open Home, tap the first post's comment count, then press Back. On `bb46d84`, the count opened the beginning of the post and the gold jump button could cover Thread options. On `b2d5626`, the count opened at the sort bar and Back restored the same Home card. In a separate pass Thread options opened at the first tap. The gold button occupied its own space beside the composer.

| Default Dev build | Open discussion | Back | Round trip |
| --- | --- | --- | --- |
| `bb46d84` | 59 of 60 | 29 of 38 | 88 of 98 |
| `b2d5626` | 49 of 72 | 26 of 30 | 75 of 102 |

The table gives changes in Android gfxinfo janky frame counters divided by total frame changes. Each build had one pass through a changing live feed. No reset separated the snapshots. These samples cover drawing during navigation. They do not measure first live content, isolate a single cause or establish a sustained frame rate. Both runs still had frequent late frames. The native Reddit app was unavailable for comparison.

On the same phone, a single Save tap on a public post at `de4d387` showed a pending bookmark. The button returned to Save. The item did not appear among the visible entries in Saved, including after a refresh. No second change was sent. The result does not establish a successful save or explain which check refused it. The follow-up build adds a persistent result and a separate read-only check.

At `567fe9a` the same post's **Check saved status** returned an unsaved item and an unavailable menu. The check issued no write. Saved returned a connection message on this run, including after retry and returning from a discussion. Earlier builds showed the list. At `25eb1a8` the first Saved read passed the four-second slow notice, then showed entries after a tab switch. It retained the selection and rows after a read-only item check. The original post had left Home. A different unsaved post had a visible menu control the adapter could not identify. This run established list recovery and a readable state only. Neither bookmark direction has a confirmed live result.

At `bf0949f`, two public Home posts each returned an unsaved state and an unfamiliar menu label. These read-only checks did not open the menu or press Save. The same label issue remained at `19ba649`. On a settled post in the original page, the ellipsis beside Join was named “Open user actions”. It revealed Follow post, Save, Hide and Report. No menu item was pressed. The reader now accepts that label only on a unique button inside the matched post’s overflow component. At `f8df94d` a public Home post returned an unsaved state without the menu warning. This read-only check verified the trigger and left the bookmark unchanged. A separate Save attempt reported failure. A subsequent status check still showed the post as unsaved, and its original menu still offered Save. The applet now prepares bookmarks on the same verified post page used for the status check and distinguishes an unavailable menu from a missing choice or a refused action.

At `b9fa7b1` a fresh post showed an unsaved state and a matching opener. One Save tap reached the menu step. No matching choice appeared. A separate check showed the post was still unsaved.

At `163bf0f` the applet waits for the registered post menu and sends one touch gesture to the verified opener. The choice still needs an exact match and separate confirmation. A known refusal now offers the original post and an independent read on return. Neither bookmark direction has a confirmed live result on this build.

At `19ba649` the same Home, comment count and Back sequence opened a 21-comment discussion. Replies and Next top comment were visible. Back restored the same card. Android counted 64 late frames out of 79 for this pass. The reported median was 24 ms and the 95th percentile was 150 ms. The post and sample size differed from the earlier runs, so the frame counts do not establish a speed improvement.

The Samsung also showed a moving tap target in You. With the account already verified, the Saved tab was visible before profile details arrived. A tap at that position opened Achievements when the row appeared. The revised owner header reserves the same space for the name, statistics and Achievements before and after loading. Recheck an early Saved tap, an early Achievements tap and larger text.

### Feed menu lookups

A local Node measurement compared `91f6c22` with the single-scan reader. Each median covers 15 samples of 100 synchronous reads after 100 warm-ups. Synthetic cards had one menu per card and alternating bookmarks. Both readers returned the same row and bookmark counts. The fixture used an in-memory selector. These numbers exclude the browser, network, Android drawing and user input.

| Cards | Scans before | Scans after | Median before | Median after |
| --- | --- | --- | --- | --- |
| 1 | 1 | 1 | 0.0042 ms | 0.0025 ms |
| 20 | 20 | 1 | 0.0752 ms | 0.0310 ms |
| 40 | 40 | 1 | 0.2346 ms | 0.0476 ms |

Only the feed read shares these lookups. A live change still checks the current page and rejects duplicate menus.

## Earlier checks

At `bcc622c`, 17 of 18 reader tests passed. The guest Popular case was the failure.

A host run passed 51 page samples. A separate set covering History, navigation, Post to and suggestions passed 49 checks and failed three. Each failure reproduced the same roughly 64 dp field movement with a different number of retained pages. These checks do not establish touch behavior, rendering or storage safety on Android.

The final source review found the reported offline eligibility, incomplete-list, rate-limit, picture-budget, decoding and History cases addressed. Final pictures fit within 8,192 pixels per side and eight million pixels. An intermediate decode can reach 16 million pixels. Files above 65,535 pixels on a side or 100 million pixels exceed the input limits. A simulated cancellation time does not measure Android cancellation. Picture writes have no guarantee against sudden power loss.

On 30 December 2026 the phone received an in-place Dev upgrade to `bcc622c`. First display took 2,641 ms. Signed-in Home opened and scrolled silently without a crash. Scrolling down had 165 late frames of 379. Scrolling up had 104 of 315. First display does not measure the time to live posts. This walk did not cover Search or Download.

No attended Download with reason counts or current website write is established by these results. A successful video or photo export on an earlier build does not cover this revision. See [the remaining checks](../TODO.md#remaining-verification) and [the offline rules](../SPEC.md#keeping-feeds-for-offline-reading).

## Earlier phone evidence

The following observations come from individual Dev builds. They cover only the named steps.

| Build | Observation |
| --- | --- |
| `ff25c7f` | Guest Popular opened in both tested engines without public posts. WebView showed an app prompt on Reddit. |
| `2005dff` | Shortcuts, manual lookup and a single interest worked while Popular had no rows. A restricted community and search opened their matching website pages. Back returned to the applet. |
| `96dd73c` | Guest search opened from recents while Popular loaded. A refusal offered the website before Retry. Back restored both choices. All 18 tests then passed. The package, bundled fonts and notices were checked on that build. |
| `8ac0b5f` | Following, Popular, News, a discussion and Back to the same position worked. The separate vote observation is in the [website map](site.md#vote-evidence-on-29-december-2026). |
| `878aace` | A full-screen layer intercepted touches. A successful launch did not mean the app was usable. |
| `37da3b8` | Touch worked on the paths tried. Back muted the video. This was a limited recovery check. |
| `0fc57c1` | The drawer opened. A disposable reply could be kept and discarded. The chooser did not appear, so the missing-choice restart case remains open. |
| `16ec591` | Pictures and videos failed to stay open full screen. |
| `fb93e0e` | Both viewers stayed open and Back restored position. A saved draft survived one forced stop and was deleted. Typing a search did not submit it. |
| `51f5acc` and `79b581c` | Navigation and typing stayed silent. A saved draft reopened on the first build. The first scroll in a large discussion stalled on the second. |
| `7389623` and `56af571` | A public video started silent, played audibly after a press and returned muted after leaving. One unexpected thread opening during scrolling on the first build did not repeat. |
| `f1fb427` | Cold display took 2,975 ms. Scrolling down had 132 late frames of 362 and up had 53 of 405. A public video became audible after a press and stayed silent on return. One picture matched the viewer after export. The success notice was not confirmed. Download was not exercised. |

Earlier guest fixtures checked delayed cards, duplicate and hidden rows, cancellation, owner changes, notices, refused requests and explicit retry. Other host checks covered Unicode splits, stale continuations, search scope, link validation, local Markdown, draft destinations and quiet hours. The current conflict-row expectation supersedes the earlier assumption that every mismatched card disappears.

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

## Historical emulator checks

Checked on 24 and 25 December 2026 in Moksha (Dev), Standalone, on an Android 17 emulator with a signed-in test account. Lite was not built or checked. This emulator run used no phone.

"Seen working" means that the screen or the action was used on the emulator and Reddit accepted it. It does not mean that the refusal, the lost reply and the account switch from the plan were also tried for that action.

### Seen working on the December emulator build

| Area | What was used |
| --- | --- |
| Lists | Home (For You and Following), Popular, News, community sorts and times, custom feeds, endless paging, the three layouts, pull to refresh |
| Posts | Text, pictures, galleries, MP4 and playlist-only video, captions, links, polls, crossposts, flair, spoiler and adult covers |
| Threads | Sorts, folding, more replies, single conversations, jumping to the next comment |
| Actions on posts | Vote, save, hide, follow, share, crosspost, delete, edit, spoiler, adult, flair, reply notifications, show fewer posts like this |
| Actions on comments | Vote, save, follow, reply, edit, delete, reply notifications |
| Posting | Text, link, pictures, one video, crosspost, flair, your own profile. A picture and a crosspost were compared with the site afterwards |
| Communities | Header, About, rules, moderators, wiki, join, favourite, mute, notification level, message to the moderators, closed communities |
| Custom feeds | Create, add and remove communities and people, delete |
| Discover and search | Topics, suggestions, recent searches, the five result types, search inside a community |
| Profiles | Overview, posts, comments, About, follow, block and unblock, the private lists of the reader |
| Inbox | Activity, the unread badge, mark all as read, messages |
| Settings | Themes, layout, video, swipes, profile, privacy, preferences and notifications |
| Account | Sign in with Google, sign out, reading without an account, sign in again |
| App | Rotation, the wide layout, offline start and recovery, interruption, text at a larger display size, screen-reader order, the Back preview |

### After the earlier code review

The December review recorded fixes for 17 findings. The following subset was exercised on the emulator. The IDs refer to that review in Git history.

| Finding | What was seen |
| --- | --- |
| H1 | The applet covers its content while the website is open. It stays covered with the connection off, and offers Retry. Coming back took 2.3 to 5.4 s on a busy computer |
| H3 | A comment, a reply, an edit and a deletion each showed the result that Reddit had |
| H4 | After a post without an answer, a second tap on Post was refused. "I looked. Send it" then posted it. Two posts in a row went out without that question |
| H5 | A post too long to read in full offers "Edit on Reddit" and no editor |
| M1 | Recent searches after signing in were the account's own |
| M8 | A full-screen video played again after leaving the applet and returning |
| M9 | A custom feed was created, opened and deleted |
| M10 | Spoilers stayed hidden in the thread, in a folded comment, in the comment list and on the post's card |

Source review and compilation covered the remaining fixes. The emulator did not reproduce the timing or replies needed to prove them. See [remaining verification](../TODO.md#remaining-verification).

### On Reddit's own page in that build

Chat, reports, Answers, saved drafts, achievements, Premium, awards, moderation, creating a community, avatar, banner, social links, blocked and muted lists, email settings and account security. The applet opened Reddit pages for posts, settings and sign-out in the checks. The chat, Premium, moderation and awards pages were not each used.

### Missing from the mobile layout at the time

Creating a poll, pictures and GIFs in comments, and your own flair in a community.

### Limits of that run

- Name and description changes required the website. All custom feed changes now use Reddit.
- A message to a person was only seen when Reddit refused it.
- Adult consent and access requests for private communities were not tried.
- A second account was not available, so nothing proves that one account's data stays hidden from another in every case. Sign-out and guest mode were checked.
- An expired session in the middle of a write was not tried.
- That build lost drafts when Android ended the app. Current editors keep drafts locally.
- Lite, consent and reconnect were not checked.

## Speed

Measured with host graphics, a non-debuggable compiled build and a busy computer with a load of 6 to 20.

| Measurement | Target | Result |
| --- | --- | --- |
| First screen | 350 ms | 270 to 330 ms. Up to 1.5 s under load |
| First posts | 3 s | 2.5 to 5.0 s, usually about 3 s. One run right after an install took 13.7 s |
| Signed-in account proved | 4 s | 2.2 to 4.5 s |
| Home scrolling, 192 frames | p95 16.7 ms, p99 34 ms, none over 100 ms | p50 17 ms, p95 34 ms, p99 69 ms, worst 85 ms |
| Thread scrolling, 288 frames | The same | p50 17 ms, p95 32 ms, p99 65 ms, worst 89 ms |
| Memory after 8 more threads | Within 15 MiB | It went down from between 188 and 211 MB to 186 MB |

The p95 and p99 targets were missed. No frame took more than 100 ms. Later phone walks used different builds and journeys. They cannot isolate emulator overhead.
