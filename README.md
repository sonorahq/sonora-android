<div align="center">

<img src="./.github/readme-icon.svg" alt="" width="60" height="60">

<h1>Sonora for Android</h1>

<p align="center">
  <a href="https://github.com/sonorahq/sonora-android/releases">Releases</a>
  ·
  <a href="https://github.com/sonorahq/sonora">Desktop</a>
  ·
  <a href="https://github.com/sonorahq/sonora-ios">iOS</a>
</p>

[![Build](https://img.shields.io/github/actions/workflow/status/sonorahq/sonora-android/ci.yml?style=flat-square&label=build)](https://github.com/sonorahq/sonora-android/actions/workflows/ci.yml)
[![License](https://img.shields.io/github/license/sonorahq/sonora-android?style=flat-square&label=license&cacheSeconds=3600)](./COPYING)
![Android 8 or later](https://img.shields.io/badge/Android-8%2B-blue?style=flat-square)
\
[![Discord](https://img.shields.io/badge/Discord-5865F2?style=for-the-badge&logo=discord&logoColor=white)](https://discord.gg/a8N8Tx23rV)
[![Matrix](https://img.shields.io/badge/Matrix-000000?style=for-the-badge&logo=matrix&logoColor=white)](https://matrix.to/#/#sonora:nolight.dev)
[![Support us](https://img.shields.io/badge/Support_us-FF5E5B?style=for-the-badge&logo=ko-fi&logoColor=white)](https://ko-fi.com/R5A72AGYNZ)

### A native, familiar music streaming client

Stream from your favorite services and your own server in one **native** app.
</div>

<div align="center">
    <table>
      <tr>
        <td width="33%">
          <img width="720" height="1600" alt="Word-by-word lyrics of The Emptiness Machine" src="./.github/screenshots/lyrics.png" />
        </td>
        <td width="33%">
          <img width="720" height="1600" alt="The single Rotoscope by Spiritbox" src="./.github/screenshots/album.png" />
        </td>
        <td width="33%">
          <img width="720" height="1600" alt="The artist page of A Day To Remember" src="./.github/screenshots/artist.png" />
        </td>
      </tr>
    </table>
</div>

> [!IMPORTANT]
> **Sonora is not a piracy tool.**
>
> Sonora is not a platform for obtaining or sharing copyrighted material. We will not implement any functions that can be used to export decrypted streams, DRM licenses, content keys, or to convert protected streams into media files.
>
> Sonora is not designed to circumvent subscriptions or other restrictions put in place by music streaming platforms. If the service demands that you have a valid subscription in order to play back their tracks, so will Sonora.
>
> Features aimed at ripping, downloading, distributing, or gaining access to protected streaming content are out of scope for the project.

## Installation

Sonora needs Android 8 or later. It runs on ARM and x86 devices, 64-bit and 32-bit.

### Obtainium

[Obtainium](https://github.com/ImranR98/Obtainium) installs Sonora from GitHub Releases and notifies you about updates.

1. Install Obtainium.
2. Open [this link](https://apps.obtainium.imranr.dev/redirect?r=obtainium://add/https://github.com/sonorahq/sonora-android)
   on your phone, or add `https://github.com/sonorahq/sonora-android` in Obtainium.
3. Tap **Add**, then **Install**.

### F-Droid

Sonora has its own [F-Droid repository](https://github.com/sonorahq/fdroid). It offers a new release within a few hours and is not
part of the main F-Droid catalog.

1. Install [F-Droid](https://f-droid.org) or another F-Droid client.
2. Open [this link](https://fdroid.link/#https://sonorahq.github.io/fdroid/repo?fingerprint=CEF762980DBB9541EA610841F27CDC6DFE6CAF626BFD518B8410DEDE5BBB1C8B)
   on your phone, or add `https://sonorahq.github.io/fdroid/repo` under **Settings > Repositories** in F-Droid.
3. Find Sonora and tap **Install**.

### APK

Download `app-arm64-v8a-release.apk` from the [latest release](https://github.com/sonorahq/sonora-android/releases/latest)
and open it. If Android says the app is not compatible with your phone, take `app-armeabi-v7a-release.apk` instead. Some
phones, such as the Samsung Galaxy A13, run a 32-bit Android and need that one. `app-x86_64-release.apk` and
`app-x86-release.apk` are for Chromebooks, Waydroid and emulators.

Sonora does not check for updates itself. To update, install the newer APK over the current one. Your accounts and
settings are kept.

### Unverified developer warning

Google is introducing [developer verification](https://developer.android.com/developer-verification) for apps installed
outside Google Play. Sonora is not registered yet. If Android blocks the installation or an update:

1. Turn on [developer options](https://developer.android.com/studio/debug/dev-options).
2. Open **Settings > System > Developer options** and turn on **Allow apps from unverified developers**.
3. Follow the instructions. Android requires a one-time wait of 24 hours.

Google describes the steps in [Android Help](https://support.google.com/android/answer/17588095). Installation with `adb`
works without them.

### Verify the APK

Releases are signed with the certificate that has this SHA-256 fingerprint:

```
CE:C7:CE:7B:6A:CB:F8:D4:23:BA:AB:91:AA:C2:A8:02:BE:D9:E2:2F:E0:1C:15:2A:49:24:58:E8:06:A3:F3:C9
```

To check it, run `apksigner verify --print-certs app-arm64-v8a-release.apk`.

## Privacy

The [privacy policy](https://github.com/sonorahq/sonora/blob/main/docs/PRIVACY.md) lists what Sonora sends, to whom and when.

## Building

You need JDK 17, the Android SDK 35 and Python 3. `nix develop` provides them.

```sh
scripts/core               # download the Rust core
./gradlew assembleDebug
```

The APK is in `app/build/outputs/apk/debug`. The core is built from [sonora-core](https://github.com/sonorahq/sonora-core),
which all Sonora apps share. [AGENTS.md](AGENTS.md) describes the code and how to build the core yourself.

## Community

Feel free to join our [Discord](https://discord.gg/a8N8Tx23rV) server and [Matrix](https://matrix.to/#/#sonora:nolight.dev) space.
Discord is the primary one, but we do have a Matrix bridge.

Report bugs in the [issue tracker](https://github.com/sonorahq/sonora-android/issues).

## Translations

Sonora for Android is available in 21 languages. The translations are [Fluent](https://projectfluent.org) files in `i18n/`, one per
language. To improve one, edit its file and open a pull request here. Untranslated messages are shown in English.

`tools/fluent.py sync` adds missing translations from the [desktop app](https://github.com/sonorahq/sonora). It does not
overwrite translations edited here.

## Credits

Sonora for Android is built with the help of these open-source projects:

- [Jetpack Compose and Media3](https://github.com/androidx/androidx) for the interface and media controls
- [Coil](https://github.com/coil-kt/coil) for images
- [Haze](https://github.com/chrisbanes/haze) for blur
- [UniFFI](https://github.com/mozilla/uniffi-rs) for the Kotlin bindings of the Rust core

## License

Copyright (C) 2026 Sonora Contributors.

Sonora is free software, released under the [GNU General Public License version
3 or later](COPYING).

Sonora is an unofficial client and is not affiliated with any of the services it supports.

The app also embeds the [Inter](https://github.com/rsms/inter) typeface (SIL Open Font License 1.1) and
[Lucide](https://lucide.dev) icons (ISC). The licenses of the Rust libraries are listed in the app under **Settings >
About**.
