# Changelog

## 1.4 — 2026-12-03

- **Zero data retention.** Translations are held in memory only while Peek is on and wiped when
  you pause it, close it or lock the phone. Nothing is written to storage, and the translations
  older versions saved are deleted on first run.
- **No usage statistics.** ML Kit's anonymous usage reporting is switched off; the only internet
  use left is the one-time language pack download.
- **Version in Settings.** Settings → Help now shows the installed version; tap it to check
  GitHub for a newer one.

## 1.3 — 2026-12-02

- **Text sized like Lens.** The English now always stays inside the box the Chinese used. Each
  label gets the biggest font that fits: on one line it's limited by the box's height or width,
  whichever runs out first, and longer text wraps inside the box when that allows a bigger
  size. No more labels spilling over the page.
- **Less flashing.** Pop-ups, timers and other window changes now remove only the labels whose
  text actually changed. Labels that are found again keep their place and colours. A line the
  picture reader misses once stays up for one more scan instead of blinking.
- **Rotation.** The tab goes back to its edge when you rotate the phone.
- **Lock screen.** A second check now watches the display turning off, alongside the
  screen-off and unlock signals.
- **Fewer security warnings.** Peek no longer asks to ignore battery optimisation. The optional
  battery step opens Peek's own settings page instead.

## 1.2 — 2026-12-01

- **No more flashing.** A sliding banner or auto-scrolling list now only hides the English
  inside it, instead of the whole screen. Pop-ups and status-bar changes no longer hide anything
  unless the app's text really moved.
- **Lock screen fixed.** Locking the phone now always pauses Peek, and it stays paused after you
  unlock. Tap the tab to resume.
- **Leave it on the edge.** A paused Peek uses no battery: Android stops sending it screen
  events. The tab comes back paused after a restart, and holding the side button now starts or
  pauses translation instead of closing it.
- **Optional setup steps.** The side button and battery steps can both be skipped.

## 1.1 — 2026-12-01

- **Floating control.** Hold the edge tab to turn it into a bubble; tap the bubble for pause,
  camera and close; dock it on either edge; drag it onto ✕ at the bottom to turn Peek off.
- **No more overlapping labels.** English shrinks to fit, may use free space beside or below the
  text, never covers another label; duplicate detections are dropped.
- **Lock screen.** Translation now always pauses while the phone is locked or the screen is off.
- **Camera.** The camera turns off while a photo is being translated.
- **Easier setup.** Setup tracks Samsung's restricted-settings lock and shows a picture of exactly
  where to tap at each step.
- **Privacy.** New Privacy section in Settings and in the intro; saved translations can be
  cleared; the language pack can be deleted; Android backup is off.
- Settings → Help links to the source code, issues and the latest release on GitHub.
- First signed release build. Package name is now `com.peek` (a fresh install; uninstall older
  builds first).

## 1.0

- First version: live screen translation, camera and gallery translation, side-button, Quick
  Settings tile and edge tab.
