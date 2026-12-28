# What was checked in the Reddit applet

Problem ID: reddit-applet

Problem: Build a new Reddit applet from scratch on the Moksha platform

Spirit animal: 🦝 Raccoon

Checked on 24 and 25 December 2026 in Moksha (Dev), Standalone, on an Android 17 emulator with a signed-in test account. Lite was not built or checked. No check used a physical phone.

"Seen working" means that the screen or the action was used on the emulator and Reddit accepted it. It does not mean that the refusal, the lost reply and the account switch from the plan were also tried for that action.

## Seen working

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

## After the code review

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

## On Reddit's own page

Chat, reports, Answers, saved drafts, achievements, Premium, awards, moderation, creating a community, avatar, banner, social links, blocked and muted lists, email settings and account security. The applet opened Reddit pages for posts, settings and sign-out in the checks. The chat, Premium, moderation and awards pages were not each used.

## Not offered by the phone website

Creating a poll, pictures and GIFs in comments, and your own flair in a community.

## Not done or not proven

- The applet cannot rename a custom feed or change its description. "Edit on Reddit" opens the page that can.
- A message to a person was only seen when Reddit refused it.
- Adult consent and access requests for private communities were not tried.
- A second account was not available, so nothing proves that one account's data stays hidden from another in every case. Sign-out and guest mode were checked.
- An expired session in the middle of a write was not tried.
- Drafts are lost when Android ends the app.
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

The p95 and p99 targets were missed. No frame took more than 100 ms. A measurement on a phone is needed to tell how much of this comes from the emulator.
