# Reddit

Find a discussion on Android, search its replies and pick it up later without having to remember the post title.

<p>
  <a href="docs/screenshots/welcome.png"><img src="docs/screenshots/welcome.png" width="230" alt="Welcome screen with options to explore interests, choose a theme, browse as a guest or sign in"></a>
  <a href="docs/screenshots/popular.png"><img src="docs/screenshots/popular.png" width="230" alt="Popular feed in Card view with a windowsill garden discussion and a folding desk project"></a>
  <a href="docs/screenshots/search.png"><img src="docs/screenshots/search.png" width="230" alt="Gardening search results with sort and time filters and a post about a north-facing balcony"></a>
</p>

Android Layoutlib rendered these previews with the applet's own screens, the Moksha theme and sample data. No live account appears in these images.

## Find a discussion and come back to it

1. In **Explore**, tap **Search Reddit** and try `gardening`. Choose **Posts** to narrow the results by time or **Communities** to find a group.
2. Open a post and tap **Search comments**. Try `basil` to find mentions in the replies already loaded. Clear the search and choose **Post author only** under **Discussion options** to see the gardener's replies.
3. In **You**, open **Opened on this phone** to revisit up to 100 recent discussions for this profile. You can pause or clear this list without changing your history on Reddit.

Choose **Browse without an account** to start as a guest. Reddit sometimes shows an app prompt or asks you to sign in. While Popular loads or if it has no posts, try **Explore interests** or **Find a community by name** and enter `r/gardening`. Reddit decides which posts guests can read.

## Themes

The app starts with **Moksha theme**. Tap **Theme** on the welcome screen or in **You** to switch to **Classic Light** or **Classic Dark**. The app remembers the choice for all profiles on this phone.

## Run it

The app uses [Moksha](https://github.com/nirvanacp/moksha) to read www.reddit.com in a hidden page and press Reddit's own controls. It displays the results in native Android screens and needs no API key.

You need JDK 17, Android SDK 37 with `ANDROID_HOME` set to its directory, and a Moksha checkout with `MOKSHA_HOME` set to its directory.

Use a Moksha checkout that includes `Session.observeObjects` from commit `3d0645c3`. Run `npm run setup` on first use in that checkout, then `npm run build:local` before building the applet.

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

The TypeScript [page readers](src/page/) publish keyed lists to the [Kotlin screens](src/main/java/applet/). The main context proves the account and reads lists. The lazy action context loads forms, full posts and visible pages. Both share cookies. On return, cover private content until Reddit proves the owner again.

Keep request addresses in `src/page/transport.ts`. Measure replies in UTF-8 bytes and wait for the complete result before using a split list. Bind each staged action to the owner at tap time. Journal the attempt before pressing a control. Require the same operation and target in the reply. Preserve uncertain text and require explicit review before resending.

The [website map](docs/site.md) describes routes and mobile limits. The [verification record](docs/verification.md) covers the emulator checks. See [SPEC.md](SPEC.md) for product requirements.

## Contributing

Start with [the contribution guide](CONTRIBUTING.md). See [project instructions](AGENTS.md) for local conventions and [open follow-ups](TODO.md) for work that still needs verification.
