# Reddit

Find a discussion on Android, search its replies and pick it up later without having to remember the post title.

<p>
  <a href="docs/screenshots/welcome.png"><img src="docs/screenshots/welcome.png" width="230" alt="Welcome screen with options to explore interests, choose a theme, browse as a guest or sign in"></a>
  <a href="docs/screenshots/popular.png"><img src="docs/screenshots/popular.png" width="230" alt="Popular feed in Card view with a windowsill garden discussion and a folding desk project"></a>
  <a href="docs/screenshots/search.png"><img src="docs/screenshots/search.png" width="230" alt="Gardening search results with sort and time filters and a post about a north-facing balcony"></a>
</p>

Android Layoutlib rendered these earlier previews with the applet's own screens, the Moksha theme and sample data. No live account appears in these images.

## Find a discussion and come back to it

1. In **Explore**, tap **Search Reddit** and try `gardening`. Choose **Posts** to narrow the results by time or **Communities** to find a group.
2. Open a post and tap **Search comments**. Try `basil` to find mentions in the replies already loaded. Close search and use **Thread options** to show only the post author's comments.
3. In **You**, open **History** and choose **This phone**. Guests can use **Opened on this phone** to revisit up to 100 recent discussions for this profile. You can pause or clear this list without changing your history on Reddit.

Choose **Browse without an account** to start as a guest. Reddit sometimes shows an app prompt or asks you to sign in. While Popular loads or if it has no posts, try **Explore interests** or **Find a community by name** and enter `r/gardening`. **Show me communities** searches Reddit for the interests you select. The separate Popular shortcuts use a fixed list. Reddit decides which posts guests can read.

## Read the article and the replies

An in-app article can keep its post below the page. Tap the comment count or pull up the post title to read and sort comments. Back collapses the discussion. Tap the tucked title to restore the post controls. The page menu shares the current article and the post button shares its Reddit discussion. **Prefer Reader view** opens the text first on supported sites.

## What stays on the phone

On first use the applet records the main browser profile. If it finds earlier data without a reliable choice, it asks which profile to open. It checks Reddit before showing private content. Switching profiles changes the drafts, history, recent searches, reading preferences and kept feeds you can see. Unmatched data stays closed.

- Search can suggest joined communities locally from the first letter. After two characters it can send what you type to Reddit for suggestions before you submit. Opening Inbox clears the local badge. Activity checks and autoplay start off.
- **Save on this phone** in a post’s menu keeps a link in **You**, under **Saved** and **This phone**. Each signed-in account can keep 100 links. Opening a post requires a connection. The separate **Save** option changes your Reddit bookmark where supported.
- History records up to 100 discussions with the counts available when opened. A sudden shutdown can lose a recent visit. A warning identifies a list the phone cannot read.
- For a one-line plain reply, tap **Post** to check the account, audience and words. Confirm to send. A matching new comment opens through **View**. If the result is unclear, **Review** opens a fresh check of that discussion. Check for duplicates before choosing to post again.
- Create, replies, edits and messages keep local drafts. **Open Reddit** saves the draft, copies the words and opens the site for you to paste and finish. Select files and tags again there. **Discard** deletes the draft, including previously saved text.
- Votes, saves and following replies use the exact live Reddit control where available. If no bookmark option could be selected for a post, **Check saved status** reads the current state. **Open this post on Reddit** lets you handle it yourself. Returning checks the same post without repeating the action. **Check again** reads the result without sending anything. Review an unresolved change before making another. In History the arrow opens the discussion. Join and Leave check current membership before using the community header. Private access requests and reports open Reddit.

## Keep a feed or save a picture

In **Settings**, open **Storage**, then **Feeds for offline reading**. Download while the applet is open on an unmetered connection. Each feed can keep 20 posts with text and still pictures. It skips restricted or unclear posts after a separate public read. Picture reads share an 8,000,000-byte budget, including failed attempts. Each picture is limited to 2 MiB. The applet checks for 64 MiB left free before each write.

A failed first-page load can show the matching dated copy. A site access gate or HTTP 4xx response does not. Popular uses Best. There is no preview in Storage, and a cold offline start cannot prove a signed-in owner. Kept cards offer **Share** and **Open on Reddit**. They never fetch a missing picture or play a video.

An update with fewer posts keeps the old copy. If the feed really shrank, **Clear** removes the old copy before a fresh Download. An equal number of posts can replace a copy with fewer pictures when size limits alone caused the loss. Visible rows can remain until reload. Clearing downloaded media keeps the text. Pictures or videos saved separately to Android stay in your library. See [how offline reading works](SPEC.md#keeping-feeds-for-offline-reading).

## Themes

The app starts with **Moksha theme**. Tap **Theme** on the welcome screen or in **Settings** to switch to **Classic Light** or **Classic Dark**. The app remembers the choice for all profiles on this phone.

## Run it

The app uses [Moksha](https://github.com/nirvanacp/moksha) to read www.reddit.com in a browser inside the applet. It displays the results in native Android screens and needs no API key.

You need JDK 17, Android SDK 37 with `ANDROID_HOME` set to its directory, and a Moksha checkout with `MOKSHA_HOME` set to its directory.

Use a Moksha checkout with `Session.observeObjects`, `Session.openLink` and `ExpandableLinkPanel.isExpanded`. Run `npm run setup` on first use in that checkout, then `npm run build:local` before building the applet.

From the applet root, check the source before building the default Dev APK.

```sh
npm run check
npm run build
```

For a device check, set `ANDROID_SERIAL` to the assigned emulator and target that serial explicitly.

```sh
adb -s "${ANDROID_SERIAL:?}" install -r build/outputs/apk/standalone/developer/applet-standalone-developer.apk
adb -s "$ANDROID_SERIAL" shell am start -n app.moksha.a90ce957778d13b453b74.dev/applet.MainActivity
```

| Command | What it does |
| --- | --- |
| `npm run check` | Checks the page module and the manifest |
| `npm run build` | Builds Standalone, which needs nothing else installed |

In the standard Moksha workspace, run `../../../node_modules/.bin/tsc -p .` in the repository root to check the types in `src/`.

## Find your way

The [page readers](src/page/) publish lists to the [Android screens](src/main/java/applet/). The main browser page checks who is signed in and reads lists. A second page starts when needed. Reddit visits can change the session, so the applet hides private content while it checks again.

[Transport](src/page/transport.ts) handles site requests. The [website map](docs/site.md) explains what the readers recognize and which actions remain on Reddit. The [verification record](docs/verification.md) separates phone, emulator and host results. See [the product guide](SPEC.md) for screen behavior.

## Contributing

Start with [the contribution guide](CONTRIBUTING.md). See [project instructions](AGENTS.md) for local conventions and [open follow-ups](TODO.md) for work that still needs verification.
