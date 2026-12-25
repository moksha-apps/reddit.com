# How the Reddit applet works today

Problem ID: reddit-applet

Problem: Build a new Reddit applet from scratch on the Moksha platform

Spirit animal: 🦝 Raccoon

This file describes the code as it is. The [website map](website-map.md) describes Reddit. The [implementation plan](implementation-plan.md) records what was planned first. Where the plan and this file differ, this file is right. The [acceptance record](acceptance.md) lists what was checked and what is missing.

## The two pages

The applet keeps two Reddit pages behind its own screens.

- `main` loads `/` once and stays there. It proves who is signed in, answers every read and presses the controls that can be built from a partial. It also shows `/login/`.
- `action` starts when it is first needed. It loads the real address of a post, a form or a menu. It also holds every page that the reader sees through "Open on Reddit".

They share cookies. When the reader closes a page opened on `action`, the applet covers its own screens, asks Reddit who is signed in and reloads `main` if that has changed. The cover stays, with a retry button, while Reddit cannot be reached. `/api/me.json` answers 403 when nobody is signed in, so the applet treats a refusal as "nobody".

Private lists stay closed until Reddit has proved the account. The page starts the request for the first Home list as soon as its document begins, and hands the reply over after the proof.

## Reading

A reader asks for a list by a JSON key such as `{"kind":"posts","at":"/r/androiddev/hot/","nonce":"…"}`. `src/page/read.ts` fetches the page or partial inside Reddit's own document, turns it into rows and publishes them. The first row is a header with `status`, which is `ok`, `empty`, `gate`, `error` or `stale`, and with the address of the next page.

- `src/page/transport.ts` lists the addresses that may be fetched. Add a new address there.
- One reply is limited to 200,000 bytes of UTF-8 and one row to 48,000. The page module measures the real bytes, stops earlier and gives the rest the handle `rest:<n>`.
- A long reply reaches Kotlin in several parts. Wait for `state.complete`.
- A list that failed is read once more by itself, and once more when the reader returns to the app.

## Writing

Each action prepares one of Reddit's own controls, and the applet then presses it.

1. Kotlin opens a `stage` feed on `main` or a `desk` feed on `action` with the action and its target.
2. The page module finds or loads the control, puts it on the page and reports `ready`, `already` or `failed` with a reason.
3. Kotlin records the attempt in its journal and performs `press`.
4. The page module watches the site's own reply. It accepts only the reply that names the same operation and target, and reports `answered`.

The button shows the wanted state at once. The last tap wins. An attempt without an answer is never sent again by itself. The applet reads the state instead, and shows "Not confirmed" when that does not settle it.

An action belongs to the account that was proved when the reader tapped. It is dropped when that account signs out or changes before the press.

A comment, a message, a post and a new custom feed can be sent twice by mistake. When their answer is lost, the form keeps the text, turns off its button and asks the reader to look on Reddit first. The reader can then choose to send again.

A comment counts as published only when Reddit's reply holds a comment under the same post and parent. An action whose control is missing or still shows the old state has failed or is unproven. It is never reported as done.

Reddit's own composer makes the reCAPTCHA token for posts and comments. The applet never creates or reads one.

## Decisions

| Subject | Decision and reason |
| --- | --- |
| Post form | Give the files to the toolbar's picture or video button. The address `?type=IMAGE` alone does not change the hidden post type |
| Choosing files | Load the form on `action` and wait for its new page mark before the picker opens. A page change cancels the file grants |
| Pictures on Reddit's pages | The page module holds them back while the applet covers the page. It lets them load on the upload form, and it leaves `/login/`, `/register/` and `/account` untouched, because Reddit refused the sign-in when its pictures were blocked |
| Post confirmation | Accept the reply to `CreatePost`, or the address `/r/<name>/?created=t3_…` when the page moves before the reply arrives |
| Title of a link post | Reddit replaces the title with the linked page's title. The module sets the reader's title again just before the press |
| Video | Android's `MediaPlayer` plays Reddit's MP4 files. It plays the playlist when there is no MP4 or when the MP4 fails. No other player is included |
| Long text | The host takes 32,768 bytes for one command. The applet refuses anything over 31,500 before it sends, and says so |
| Clearing a write | The page moves after a post, so the host may not clear the write for a few seconds. The journal keeps `known` for a write that Reddit answered. The next write for the same target clears it without asking the reader |
| Unread badge | Reddit's bell number minus the items the reader has seen in this process |
| Long posts | A post that is too long to show whole cannot be edited in the applet, because saving would delete its ending. The form offers "Edit on Reddit" |
| Recent searches | Kept on the phone for each account. A guest's searches are not carried into an account. Drafts are kept in memory |
| Swipes on posts | Off at first. The reader can turn them on in Settings |
| Phone turns | The activity handles configuration changes itself, so open pages stay open |
| Back at Home | The app moves to the background and keeps its pages. On Android 12 and later the system draws its own preview of the launcher |
| Back elsewhere | The page follows the finger and shows the previous one. An open sheet leans. A form stays still, because it may ask to keep a draft |
| Top right corner | The Debug button of the SDK covers 48 dp in every build. Every top bar leaves 60 dp free |
| Icons | Drawn for this applet. The Reddit logo is not used |

## What opens Reddit

The applet opens Reddit's own page for chat, reports, Answers, Reddit's saved drafts, achievements, Premium, awards, moderation, creating a community, avatar and banner, social links, the blocked list and account security.

The phone website has no control for these, so the applet has none either: creating a poll, putting pictures or GIFs in a comment, and changing your own flair in a community.

## Files

| Path | Contents |
| --- | --- |
| `android/moksha.json` | The feeds, fields and commands |
| `src/page/areas/` | Reads and actions for each part of Reddit |
| `src/page/stage.ts`, `controls.ts`, `rich.ts` | Preparing and pressing Reddit's controls |
| `src/page/read.ts`, `transport.ts` | Fetching and publishing lists |
| `android/src/main/java/applet/App.kt`, `Routes.kt`, `Chrome.kt` | Pages, tabs, addresses and bars |
| `android/src/main/java/applet/Actions.kt`, `Journal.kt`, `Marks.kt` | Actions, attempts and the state that every copy of a post shares |
| `android/src/main/java/applet/Theme.kt`, `Kit.kt` | The three themes and the shared controls |

## Measuring speed

A debuggable build starts 10 to 20 times slower. Set `isDebuggable = false` on the `developer` build type for the measurement only, install, and run `adb shell cmd package compile -m speed -f <application id>`. Do not commit that edit. Use host graphics for speed and `-gpu swiftshader` for the Google button, which crashes with host graphics on the emulator.
