# Privacy

Peek translates Chinese on your screen into English. To do that it needs to see your screen, which
is a lot of trust to ask for. This page says exactly what it sees, keeps and sends. The source code
is public so you can check every line.

## What Peek looks at

Only while translation is **on**:

- **Text on screen.** Through Android's accessibility service, Peek reads the text that apps expose
  (the same text a screen reader would read aloud).
- **A screenshot of the app you're using.** Used to find Chinese drawn inside images. Peek
  screenshots only the app window, never its own overlays.

In the **camera** screen: the photo you take, or the picture you pick from your gallery.

Peek does **not** look at:

- its own screens,
- the lock screen (it pauses whenever the phone is locked or the screen is off),
- apps that block screenshots, such as most banking apps,
- anything while translation is off or paused.

## What Peek keeps

| Data | Kept? | Where |
|---|---|---|
| Screenshots | No. Used once in memory, then discarded. | — |
| Photos you take or pick | No. Used once in memory, then discarded. Peek never writes to your gallery. | — |
| Translations (Chinese text and its English) | No. Held in memory only while Peek is on, so repeated text is instant. Wiped when you pause it, close it or lock the phone. Never written to storage. | — |
| Language pack | Yes. | Peek's private storage. **Settings → Language pack → Delete** removes it. |
| Settings (tab position, setup progress) | Yes. | Peek's private storage. |

Versions before 1.4 saved translations to Peek's storage. 1.4 deletes that file the first time it
runs.

## What Peek sends

**Nothing from your screen or your photos ever leaves the phone.** Translation and text
recognition both run on the device.

Peek's only internet use:

1. **Downloading the language pack** from Google's servers, once.
That's all. Google ML Kit normally sends Google anonymous usage statistics (which feature ran,
how long it took). Peek switches that off: it removes the part of ML Kit that uploads them, so any
queued reports are deleted instead of sent.

Peek has no account, no analytics of its own, no ads and no server.

## Permissions

| Permission | Why |
|---|---|
| Accessibility service | Read on-screen text, take screenshots of the current app, draw the English overlay. |
| Camera | The camera translation screen. Only while that screen is open; the camera turns off while a photo is shown. |
| Internet, network state | Added by Google ML Kit, for the language pack download. |

## Uninstalling

Uninstalling Peek deletes everything it stored: the language pack and settings. Peek opts out of Android's app backup, so none of it comes back if you reinstall.
