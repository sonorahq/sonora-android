# Sonora for Android

A Jetpack Compose interface over the Rust crates every Sonora app shares, and the Kotlin twin of the
[iOS app](https://github.com/sonorahq/sonora-ios). The crates live in
[sonora-core](https://github.com/sonorahq/sonora-core), whose `mobile` wraps them in one object that
UniFFI turns into Kotlin. There is no Rust here: `scripts/core` fetches the built library with its
bindings. One Gradle module (`app`), package `org.sonorahq.sonora`, minSdk 26, compileSdk 35, JDK 17.

## Layout

```
core.lock                the commit of sonora-core whose build the app links, with its sha256
scripts/core             fetches that build, or compiles a checkout of sonora-core
tools/icons.py           turns the desktop's SVG icons into drawables
tools/fluent.py          reads the translations and takes missing ones from the desktop or the iOS app
tools/strings.py         turns the translations into resources, which Gradle runs before every build
i18n/<locale>.ftl        the translations, with the last synced commit of the desktop in desktop.lock
app/src/main/java/org/sonorahq/sonora/
  core/                  the generated bindings, which scripts/core puts there
  model/                 what the core reports as Compose state, the media session, Android Auto, hidden web views
  shell/                 the bar, the player's stage and the cards pages open as
  look/                  type, colours, icons and small elements
  views/                 the screens: pages/, parts/, player/, playlists/, sessions/, settings/, signin/
  widgets/               the widgets of the home screen, drawn as RemoteViews from the board in model/
app/src/main/res/        fonts and drawables
```

`model/`, `shell/`, `look/` and `views/` answer to `Model/`, `Shell/`, `Look/` and `Views/` of the iOS
app, and most files and types carry the same names. Before you build a screen or change how one
behaves, read its Swift file. Both apps do the same things, and each looks like it belongs on its own
phone, so take what a screen does from there and not how it is laid out.

## Rules

- **The core decides, Kotlin shows.** Queue order, what plays next, sign-in flows and lyrics ranking
  live in the Sonora crates. When the phone needs a rule the desktop already has, call the crate. Do
  not write it again in Kotlin.
- **Rust changes land in sonora-core.** Its `mobile` is the same for both phones, with what only Android
  needs in `android.rs` and the Kotlin half of `uniffi.toml`. A rule the desktop follows too belongs in
  the crates under it.
- **Never edit the generated bindings.** They come with the library, have to match it and are not
  committed.
- **Kotlin names a track by provider slug and id** when it asks to play it, and never sends a track back.
- **The core calls Kotlin from its own threads.** A listener hops to the main thread before it touches
  anything a view reads.
- **The first screen waits for no account.** Every kept one is listed at the start as opening.
- **Never drive the media session's player from a screen.** Go through `model/Player`.
- **Never call the Spotify Web API.** No request to `api.spotify.com`, no client secret.
- **No Widevine.** There is none in the core and none is to be added.
- **Reuse before you build.** Check `look/Elements.kt` and `views/parts/` first, and give an existing
  element a parameter rather than writing a sibling. Menus for songs, albums, playlists and artists
  all come from `views/parts/Menus.kt`.
- **A list whose rows can be moved uses `Reorder`** with its `Grip`, both in `views/parts/Reorder.kt`.
- **Everything but the player is Material's.** App bars, buttons, switches, fields, chips, dialogs, sheets,
  snackbars and ripples are the components of material3, in the app's colours by `Colours.roles`. The
  player, its bar and the page that grows out of its cover are Sonora's own.
- **Settings are pages, not sheets.** A `SettingsRoom` opens through `Route.Settings` and is built from a
  `SettingsPage` with `Panel`s. A value stands under the name of its row, and one of several is picked in a
  dialog with `PickRow`. A list has no chevrons.
- **The playback the devices of a Sonora account share is called Sonora Remote** in every text, though its sheet is titled
  Devices. `OwnAccount.remote` is false without an account and while the listener has it off. When no device is left to
  show either (`AppModel.hasRemote`), the menu of the full player stands beside the heart under the large cover too.
- **The Sonora account is offered once**, by `AccountStep` after the very first service. Whoever has been on Home before
  never sees it, which the setting `onboarded` keeps.
- **Many actions go into a sheet, a few into a menu.** Songs, albums, playlists and artists open an
  `ActionSheet`, and a handful of entries an `ActionMenu`.
- **Whatever goes back shows it first.** Pages, tabs, the player, sheets and dialogs follow the system's
  gesture through `PredictiveBackHandler` or `BackWay`. A step back on a page itself is a `PageBack`, which
  stays quiet while the page is out of sight.
- **Sheets and dialogs are Material's, and the gesture on them too.** A sheet yields by the numbers of material3's
  `ModalBottomSheet`. The pages of a sheet are `Steps`, which moves them as the app moves its own pages, and a web sign-in is
  one page of that kind in a window of its own. Android shows nothing for a dialog under the gesture, so `BackWay` makes it smaller.
- **Back in the player leads from the lyrics, the queue or the comments to the cover, and from the cover to the bar.**
  `Shell.dip`, `sink`, `sunk` and `risen` follow the gesture, `StageNumber.Dip` and `Lean` say how far it is.
- **Pages move as Android's own do.** `Passage` holds the numbers of the system's animations between two activities
  and of its back gesture. Pages without a cover, the page under any other one and a tab over Home go that way, and only
  a card flies out of its cover and back by a spring of its own. Every move begins where the page is drawn.
- **A page draws ghosts from its first frame.** They take the size and place of what replaces them, and a list built
  with `load` fades from one to the other. Inside an item use `Filling`, and `Ghosted` for a line of text. Rows and the
  breathing of the ghosts wait for `card.rests()`.
- **A closed page is kept whole.** `CardStack.kept` holds the last eight of all tabs for up to an hour. `card.shut` is
  true meanwhile, which is when a page reads nothing, and `card.visits` goes up as it is opened again. `Keeps` and
  `OnReturn` leave out a page that did not load. What a page shows before it has read anything comes from the core
  (`keptBrowse`) or from `LastShown`.
- **One account is in use at a time.** Going to another one closes every open page (`AppModel.settle`).
- **The widgets only show a `WidgetBoard`.** `WidgetDesk` decides what is on it, `WidgetFeed` fetches its covers and hands it
  to the system, and a press goes through `SystemMedia.press`. A colour for a picture in a widget has to be opaque. The song
  and the quick picks are drawn apart, since a list that is drawn for every song costs the listener their place in it.
- **No screen picks a text size or a colour.** A `Text` takes a style from `Type` and a colour from
  `Theme`, both in `look/`. `Type` is Material's scale in the phone's own typeface, and Inter is for lyrics
  alone. `Theme` answers from the light or the dark set of `Colours`, and the player
  keeps the dark one for itself. The accent comes from the page's cover or the playing one, by
  `Palette.on`, and `playingPalette` is the playing one for the page around a view. `Appearance` holds what
  the listener chose. By its `ColourSource` the pages take their colours from the playing song, from the phone's
  wallpaper (`Wallpaper`, Material You) or from nothing, and `Appearance.worn` turns a cover's palette into the right
  one. The player wears its cover's colours, `Player.sleeve`, in any case.
- **Icons are the desktop app's Lucide set**, generated into `res/drawable` by `tools/icons.py` from
  `assets/icons` of the desktop repository, or from Lucide itself where the desktop has no such icon. No
  Material icon and nothing drawn by hand.
- **Every user-facing string is a Fluent message in `i18n/<locale>.ftl`.** `tools/strings.py` turns them into Android
  resources before every build, with underscores for the hyphens of a key, so `common-show-all` is
  `R.string.common_show_all`. Take a text from the desktop where it has one:
  `tools/fluent.py sync CHECKOUT common-show-all` copies the message in every language from a checkout of sonora on main,
  or of sonora-ios. Without keys it fills in what a locale lacks, where the English text is the same in both apps.
  Messages from the desktop follow its later changes until they are edited here. A text only the phone has is written
  into `en-US.ftl`, and the English wording of a desktop message may be changed there too. Other locales may lag and
  show English. `res/values/strings.xml` holds the name of the app and nothing else. Log messages and exception
  text stay in English.
- **The core names its texts by Fluent key**, such as the title of a shelf, a heading of a list or a role in the
  credits. Show them through `translated`, which leaves a title a service wrote as it is. A new key of the core has to be
  synced here.
- **The layout runs from left to right in every language**, Persian too (`supportsRtl` in the manifest), since the bar and
  the player are placed by hand from the left.
- **Icon-only buttons have a content description** from a string resource. Decorative icons pass `null`.
- **Read moving values late.** What changes with a drag or a spring is read inside `graphicsLayer`,
  `drawBehind` or `offset { }`, so a frame of it recomposes nothing.
- **Test on a device without touching real accounts.** Do not like, follow, create, rename or delete
  anything in an account that is not a throwaway, and clean up what a test made.
- **Do not add tests unless asked.** Offering is fine.
- **Build output is never committed.** `build/`, `local.properties` and what `scripts/core` puts in place
  stay ignored.

## Building and checks

```sh
scripts/core                 # the core for every ABI, and its Kotlin bindings, once per core.lock
./gradlew assembleDebug
./gradlew lintDebug
./gradlew testDebugUnitTest  # the few rules that live in Kotlin
./gradlew assembleRelease    # R8 and the debug key, installs over a debug build
adb install -r app/build/outputs/apk/release/app-arm64-v8a-release.apk
```

A tag `v*` publishes its apks signed with the release key, which `android-apk.yml` takes from the secrets
`ANDROID_KEYSTORE_BASE64`, `ANDROID_KEYSTORE_PASSWORD`, `ANDROID_KEY_ALIAS` and `ANDROID_KEY_PASSWORD`, and
fails without them. Gradle reads the same from `SONORA_KEYSTORE`, a path, `SONORA_KEYSTORE_PASSWORD`,
`SONORA_KEY_ALIAS` and `SONORA_KEY_PASSWORD`.

To move to a newer core, run the workflow `mobile` of sonora-core
(`gh workflow run mobile.yml -R sonorahq/sonora-core`), wait for it and run `scripts/core --pin <commit>` with
the full commit it built, which rewrites `core.lock`. Move the iOS app along.

To try a change to the core before it has a build, set `SONORA_CORE` to a checkout of sonora-core. Then
`scripts/core` compiles that, which needs Rust, `cargo install cargo-ndk`, NDK 27.2.12479018 in
`ANDROID_NDK_HOME` and libclang for bindgen (`LIBCLANG_PATH` when it is not on the path). A first build takes several minutes.
Building the app from source alone works the same way with a checkout of the commit in `core.lock`.

The core is built for `arm64-v8a`, `armeabi-v7a`, `x86_64` and `x86`, each in an apk of its own. Some phones with a
64-bit chip, such as the Galaxy A13, run a 32-bit Android and take only the second. The x86_64 emulator image of
Android 11 translates ARM of both widths, so `adb install --abi armeabi-v7a` tries that one there.

The core writes its log to `cache/sonora/core.log` inside the app's folder. Read it on a debug build
with `adb shell run-as org.sonorahq.sonora cat cache/sonora/core.log`.

Gradle refuses a dependency whose hash is not in `gradle/verification-metadata.xml`. After a version changed, run
`./gradlew --write-verification-metadata sha256 lintDebug assembleDebug assembleRelease` with `GRADLE_USER_HOME` set to an
empty folder and commit what it adds. Files already in the cache can stay out of the list, and CI then fails. It records
`aapt2` for the system it runs on alone, so add the hashes of the `linux`, `osx` and `windows` jars when the Android plugin moves.

On Windows, run Gradle from PowerShell or a shell without `MSYS_NO_PATHCONV` set, or it can finish
without building anything. A clean `lintDebug` is expected before a commit.

## Code style

- Every type and every function whose behaviour is not obvious from its name carries a KDoc comment
  saying what it is for and what a caller has to know. One or two plain sentences.
- Four spaces, trailing commas in multi-line lists, explicit imports with no wildcards.
- File order: imports, constants, types, private helpers at the bottom.
- Prefer `when` with all branches over `if` chains for sealed types. Return early.
- Failures reach the screen through `Load`, not as a thrown exception. Call the core inside `loading`,
  `attempt` or `trying` from `model/Load.kt`, which let a `CancellationException` through.

## Commits

Conventional Commits: `type(scope): description`, imperative, lowercase, no trailing period, no
body. Scopes in use: `core`, `model`, `shell`, `ui`, `auth`, `lyrics`, `playback`, `build`.

## Pull requests

One heading, one list and, for a visual change, screenshots. Nothing else:

```markdown
## Summary

- add the lyrics pill to the player
- keep the artist shelf off the top of home
```

Bullets are lowercase, imperative, one line each, and describe behaviour rather than files.

A pull request that noticeably changes what the user sees gets screenshots of the result, taken on a
phone or an emulator. When the change alters something that already exists, show it before and
after. The images go below the list with no heading.
