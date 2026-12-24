# Reddit

An Android app with its own screen on top of https://www.reddit.com, built with [Moksha](https://github.com/nirvanacp/moksha).

## Run it

You need:

- JDK 17
- Android SDK 37, with `ANDROID_HOME` set to its directory

Connect a device or start an emulator, then run:

```sh
npm start
```

It builds the app, installs it with `adb` and opens it. To build without a device, run `npm run build`. The app is written to `build/outputs/apk/standalone/developer/applet-standalone-developer.apk`.

## Make it yours

| File | What it does |
| --- | --- |
| `page.ts` | Runs inside the website and turns the page into data |
| `src/main/java/applet/MainActivity.kt` | Draws the screen |
| `src/main/java/applet/Kit.kt` | Text, buttons and other controls |
| `moksha.json` | Names the website and declares each field `page.ts` returns |

### Show something from the website

`page.ts` already reads the page's title, first paragraph and first link. The screen does not show them yet.

In `MainActivity.kt`, add a value to the class and show it in `Screen` with `Label(title)`.

```kotlin
private var title by mutableStateOf("")
```

Then add this in `onCreate`, just before `client.failure.collect`.

```kotlin
launch {
    val query = computer.nirvana.moksha.contracts.Query("main", "page", emptyMap(), "memory",
        listOf("title", "body", "link", "linkLabel"), "memory")
    client.observe(query, computer.nirvana.moksha.contracts.Bounds(0, 1)) { Bindings.Row_page(it) }.use { page ->
        page.states.collect { if (it is FeedState.Rows) title = it.items.firstOrNull()?.value?.field_title.orEmpty() }
    }
}
```

To read something else, add it in `page.ts`, declare the field in `moksha.json`, then add its name next to `linkLabel` above. Run `npm run check` to check `page.ts` and `moksha.json` without a full build.

## Coding with MStack

Start with `AGENTS.md` and `mstack/START.md`. Keep your app's decisions in `.specs/current.md`.
If `.gitmodules` lists MStack, run `git submodule update --init -- mstack` after cloning this app.
For a missing local copy, see the [MStack installation guide](https://github.com/nirvanacp/mstack).
The app builds without MStack.

## Standalone and Lite

This project builds Standalone, which needs nothing else installed. `npm run build:lite` builds a smaller app that uses the Moksha app on the same device. For that, set `MOKSHA_RUNTIME_APK` to the path of a Moksha (Dev) APK.

Android treats the two as different apps, so they can be installed together and do not share data. To change which one `npm start` uses, edit `scripts` in `package.json`.
