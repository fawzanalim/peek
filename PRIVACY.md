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
| Translations (Chinese text and its English) | Yes, so repeated text translates instantly. | Peek's private storage. Clear any time: **Settings → Privacy → Clear saved translations**. |
| Language pack | Yes. | Peek's private storage. **Settings → Language pack → Delete** removes it. |
| Settings (tab position, setup progress) | Yes. | Peek's private storage. |

Saved translations can include text from your chats and other apps. They never leave the phone,
but if that matters to you, clear them regularly.

## What Peek sends

**Nothing from your screen or your photos ever leaves the phone.** Translation and text
recognition both run on the device.

Peek's only internet use:

1. **Downloading the language pack** from Google's servers, once.
2. **Google ML Kit's own usage statistics.** ML Kit, the Google library Peek uses, may send Google
   anonymous diagnostic data such as which feature ran and how long it took. Google states this
   does not include the text or images being processed. See Google's
   [ML Kit terms](https://developers.google.com/ml-kit/terms).

Peek has no account, no analytics of its own, no ads and no server.

## Permissions

| Permission | Why |
|---|---|
| Accessibility service | Read on-screen text, take screenshots of the current app, draw the English overlay. |
| Camera | The camera translation screen. Only while that screen is open; the camera turns off while a photo is shown. |
| Internet, network state | Added by Google ML Kit, for the language pack download and its diagnostics. |
| Ignore battery optimisation | Keep Samsung from closing Peek in the background. |

## Uninstalling

Uninstalling Peek deletes everything it stored: the language pack, saved translations and
settings. Peek opts out of Android's app backup, so none of it comes back if you reinstall.
