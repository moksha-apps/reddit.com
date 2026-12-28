# Reddit

An Android app for Reddit with native screens, built with [Moksha](https://github.com/nirvanacp/moksha). It reads www.reddit.com in a hidden page and presses Reddit's own controls, so it needs no API key.

## Run it

You need JDK 17, Android SDK 37 with `ANDROID_HOME` set to its directory, and a Moksha checkout with `MOKSHA_HOME` set to its directory.

Use a Moksha checkout that includes `Session.observeObjects` from commit `3d0645c3`. Run `npm run build:local` in that checkout before building the applet.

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

## Themes

Settings offers Follow system, `light`, `dark` and `moksha-light-theme`.

## Contributing

Start with [the contribution guide](CONTRIBUTING.md). See [project instructions](AGENTS.md) for local conventions and [open follow-ups](TODO.md) for work that still needs verification.
