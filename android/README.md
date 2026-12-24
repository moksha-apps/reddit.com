# Reddit

An Android app for Reddit with native screens, built with [Moksha](https://github.com/nirvanacp/moksha). It reads www.reddit.com in a hidden page and presses Reddit's own controls, so it needs no API key.

## Run it

You need JDK 17, Android SDK 37 with `ANDROID_HOME` set to its directory, and a Moksha checkout with `MOKSHA_HOME` set to its directory.

This applet uses the `load` callback for keyed feeds in `@moksha/page`, added in Moksha commit `b02d2397`. Run `npm run build:local` in the Moksha checkout after that commit.

Name the emulator or phone, then build, install and open the app:

```sh
export ANDROID_SERIAL=<serial>
npm start
```

| Command | What it does |
| --- | --- |
| `npm run check` | Checks the page module and the manifest |
| `npm run build` | Builds Standalone, which needs nothing else installed |
| `npm run build:lite` | Builds Lite, which uses the Moksha app on the same phone. Set `MOKSHA_RUNTIME_APK` first |

Run `../../../node_modules/.bin/tsc -p .` in the repository root to check the types in `src/`.

## Find your way

The page module is in `../src/page/` and the screens are in `src/main/java/applet/`. [How the applet works](../.specs/current.md) explains both and lists the decisions. The [website map](../.specs/website-map.md) lists Reddit's addresses, elements and requests. The [acceptance record](../.specs/acceptance.md) lists what was checked.

## Themes

Settings offers Follow system, `light`, `dark` and `moksha-light-theme`.
