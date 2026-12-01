# Contributing

Thanks for wanting to help. Peek is small and deliberately simple, so the bar for changes is
"does it make translating the screen better without making the app harder to trust?"

## Reporting a bug

Open an issue with:

- your phone model and Android version,
- what you were looking at (which app or screen), and what you expected,
- a screenshot if you can share one (crop out anything private).

## Making a change

1. Fork the repo and create a branch.
2. Build with `./gradlew assembleDebug` and try it on a real phone. The overlay, accessibility
   service and side button can't be meaningfully tested in an emulator.
3. Keep the code style: plain Android views, no extra libraries unless they earn their place.
4. Open a pull request describing what changed and how you tested it.

## Ground rules

- **Nothing from the screen or photos may leave the phone.** No network calls with user content,
  no new analytics or tracking. Pull requests that add them won't be merged.
- New permissions need a clear reason in the pull request and an entry in
  [PRIVACY.md](PRIVACY.md).
- User-facing text should be short, plain English.
