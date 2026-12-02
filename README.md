<p align="center">
  <img src="app/src/main/res/drawable-nodpi/logo.png" width="96" alt="Peek logo">
</p>

<h1 align="center">Peek</h1>

<p align="center">
  <b>Chinese → English, right on your screen.</b><br>
  An Android app that paints English over the Chinese in any app, in pictures and in photos,
  entirely on the phone.
</p>

<p align="center">
  <a href="https://github.com/fawzanalim/peek/releases/latest"><img src="https://img.shields.io/github/v/release/fawzanalim/peek?label=latest%20version" alt="Latest version"></a>
  <a href="CHANGELOG.md"><img src="https://img.shields.io/badge/changelog-what's%20new-blue" alt="Changelog"></a>
</p>

<p align="center">
  <img src="docs/demo.gif" width="380" alt="Peek's intro animation: hold the side button, English appears over a Chinese shopping app, hides while scrolling, and the edge tab turns it off">
</p>

<p align="center">
  <img src="docs/before-after.png" width="640" alt="A Chinese shopping app before and with Peek">
</p>

<sub>The animation is Peek's own in-app intro, rendered from its drawing code (`tools/render_demo.py`).</sub>

---

## What it does

Hold the side button and the Chinese on screen is replaced with English, in the same place and the
same colours, like Google Lens but live and in every app.

- **Works in any app.** Reads the text apps expose to Android, and also reads Chinese inside images
  and screenshots, so banners, posters and buttons drawn as pictures are translated too.
- **Looks like the app itself.** Like Lens, each English label stays inside the box the Chinese
  used, at the biggest font that fits, in the text's own colours.
- **Stays out of your way.** Scroll or tap as usual: the English hides while the screen moves and
  comes back when it settles. Busy apps with videos, timers and sliding banners only update the
  labels that actually changed, so the rest doesn't flash.
- **Camera and photos.** Point the camera at a menu or sign, or pick a picture from the gallery.
  Hold **Original** to compare.
- **Three ways to turn it on:** hold the side button (Peek can be the digital assistant app), the
  Quick Settings tile, or the **Start** button in the app.
- **A control that moves with you.** A tab on the screen edge pauses it, opens the camera or closes
  it. You can leave it there all day: a paused Peek uses no battery, and the tab comes back after a
  restart. Hold the tab to turn it into a floating bubble; tap the bubble for the same three options;
  drop it on either edge to dock it there, or drag it onto the ✕ at the bottom to turn Peek off.
- **Private and offline.** Translation runs on the phone with Google ML Kit. Nothing on your screen
  or in your photos is sent anywhere. Locking the phone pauses Peek; tap the tab to resume.

## Requirements

| | |
|---|---|
| Android | 14 or newer (API 34+) |
| CPU | 64-bit ARM (`arm64-v8a`), which is every recent phone |
| Tested on | Samsung Galaxy S26 Ultra. Other phones should work; the setup wording follows Samsung's menus. |
| One-time download | Google's Chinese → English language pack, about 30 MB. Google is blocked in mainland China, so this one download needs a VPN there. |

## Install

Download **`Peek-<version>.apk`** from the
[latest release](https://github.com/fawzanalim/peek/releases/latest) and open it on your phone.
There is no store listing.

**Easiest: install over USB.** Android puts a "restricted settings" lock on accessibility access
for apps installed from a file or a browser. Installing with `adb` avoids that lock:

```sh
adb install -r Peek-1.4.apk      # use the file name of the version you downloaded
```

If you open the APK on the phone instead, Peek's setup screen walks you through lifting the lock
(tap the greyed-out switch once, then *App info → ⋮ → Allow restricted settings*), with a picture of
exactly where to tap.

**Check it's genuine.** Release APKs are signed with Peek's release key. Its certificate SHA-256 is

```
c3:32:93:97:42:25:4f:bf:03:fc:4b:93:0c:f6:17:f7:2b:df:6a:ad:60:40:32:88:38:94:b4:7f:7f:59:19:90
```

which you can compare with `apksigner verify --print-certs Peek-1.4.apk`. Each release also lists
the APK's own SHA-256.

Updates install over the top and keep your settings. To see which version you have, open
**Settings** in Peek; the version is at the bottom. A build you made yourself is signed with a
different key, so uninstall it before installing a release (and vice versa).

## First run

Peek's setup screen takes about three minutes. Steps 1 and 2 are required; 3 and 4 can be skipped:

1. **Google language pack.** Download the offline Chinese → English pack (VPN on in China).
2. **Screen access.** Turn on Peek's accessibility service so it can read the screen and draw on it.
3. **Side button** (optional). Make Peek the digital assistant app so holding the side button
   toggles it. This replaces Gemini on that button; Circle to Search is unaffected.
4. **Battery** (optional). Set Peek's battery use to Unrestricted, only if Samsung ever switches
   it off by itself. A paused Peek uses no battery.

## Build

You need JDK 17 and the Android SDK (platform 35). Android Studio provides both.

```sh
git clone https://github.com/fawzanalim/peek.git
cd peek
./gradlew assembleDebug          # Windows: gradlew.bat assembleDebug
```

The APK is written to `app/build/outputs/apk/debug/Peek-debug.apk`. Release builds
(`./gradlew assembleRelease`) are signed only if a `keystore.properties` file with your own key
is present at the repo root; it is git-ignored.

## Privacy

Short version: **everything happens on your phone.**

- Peek looks at the screen only while it's on, and only to translate it. It skips its own
  screens, pauses on the lock screen, and can't see apps that block screenshots (such as banking
  apps).
- Screenshots and photos are used once, in memory, and never saved.
- **Zero data retention.** Translations are held in memory only while Peek is on and wiped when
  you pause it, close it or lock the phone. Nothing is written to storage.
- Nothing from your screen or photos leaves the phone. The only internet use is downloading the
  language pack. ML Kit's anonymous usage statistics are switched off, so Peek sends nothing else.
- Uninstalling deletes everything. Peek opts out of Android backup, so nothing returns on reinstall.

Full details: [PRIVACY.md](PRIVACY.md).

## How it works

```
side button / tile / Start
        │
TranslateService (accessibility service)
  1. collect   text nodes from every visible window (instant)
  2. shoot     screenshot of the app window only, never Peek's own layers
  3. read      ML Kit Chinese text recognition on the screenshot (text inside images)
  4. colour    sample each box's background and text colour from the screenshot
  5. translate ML Kit on-device translation, cached in memory only
  6. draw      OverlayView paints English over each box; touching or scrolling hides it
```

| File | Role |
|---|---|
| `TranslateService.kt` | The accessibility service: scanning, screenshots, OCR, translation, lock-screen pause |
| `OverlayView.kt` | Label layout and drawing (fit, spill into free space, de-duplicate), colour sampling |
| `Floater.kt`, `BubbleView.kt` | The edge tab, floating bubble, its menu and the drag-to-close target |
| `CameraActivity.kt` | Camera and gallery translation |
| `MainActivity.kt`, `HintView.kt`, `DemoView.kt` | Intro, guided setup, home and settings screens |
| `Cache.kt` | Translations held in memory while Peek is on (never saved) |
| `AssistActivity.kt`, `ToggleTile.kt` | Side-button and Quick Settings entry points |

## Limitations

- Chinese → English only.
- Translation quality is that of Google's offline model: good for menus, shops and UI, weaker on
  long or literary text.
- Apps that block screenshots can't have text inside their images translated.
- Accessibility access is powerful. Read [PRIVACY.md](PRIVACY.md) and the source before granting it,
  as you should for any app that asks.

## Contributing

Issues and pull requests are welcome. See [CONTRIBUTING.md](CONTRIBUTING.md). To report a security
problem privately, see [SECURITY.md](SECURITY.md).

## Credits

- [Google ML Kit](https://developers.google.com/ml-kit): on-device translation and Chinese text
  recognition. ML Kit is provided by Google under its own
  [terms](https://developers.google.com/ml-kit/terms), not this project's license.
- [CameraX](https://developer.android.com/jetpack/androidx/releases/camera) for the camera.
- Built with help from [Claude Code](https://claude.com/claude-code).

## License

[MIT](LICENSE) © 2026 Fawzan Alim
