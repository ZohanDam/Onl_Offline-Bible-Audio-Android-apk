# Bible Audio / Nghe Kinh Thanh

**[DOWNLOAD THE LATEST ANDROID APP](https://github.com/ZohanDam/Onl_Offline-Bible-Audio-Android-apk/releases/latest)**

This README is the single guide for users, developers, and AI assistants.
GitHub Releases contains installers. The repository contains source code, not APKs.

## Install Or Update

1. Open the download link above. Under **Assets**, download the `.apk` file.
   Do not download `Source code` or `update.json`.
2. Open the APK on an Android phone (Android 8 or newer). Allow installation
   from that source if Android asks, then confirm installation.
3. Install over the existing app. **Do not uninstall**, because that can remove
   downloaded audio and settings.

For later updates, use **Settings > Check for updates** inside the app.
The installed version is shown in **Settings > About** (the information icon).
If an older updater says "Untrusted release URL", download the latest APK above
and install it over the existing app once. Version 2.27 and later identify the
update repository by its permanent GitHub ID, so renames do not break validation.
The original 2.14 signing key differs; updating that installation requires its
original private key. Versions 2.15 and later share the current signing identity.

## Use The App

- Read VIE1925, VIE2010, or NIV offline. Each has 66 books and 1,189 chapters.
  Tap the version label under the chapter title to switch versions or turn on
  bilingual reading (interleaved primary + secondary translation).
- Search offline by keyword (including accent-insensitive Vietnamese) or jump
  directly to a passage (for example `Giăng 3:16`, `giang 3`, or `Ps 23`) from
  the Book picker or Settings.
- Tap one or more verses to select them in place; the compact bottom bar
  temporarily replaces the audio bar with wordless highlight dots (Yellow,
  Green, Blue, Clear) and Copy / Share with smart range citations. View
  highlighted verses and save/restore a backup file (highlights, reading time,
  and playback loops) from Settings > Highlights.
- Recent chapters and inline Old / New Testament jumps appear cleanly in the
  Book picker. Zero-timer reading & listening time stats (Today, Total, and
  per-book breakdown; screen-open timestamps capped at 5 minutes when silent
  and untouched, plus screen-off audio listening time) are tucked quietly
  under Settings > About > Reading time.
- Audio is streamed or downloaded inside the app, never bundled with the APK.
  Download a chapter, a book, or the whole Bible; downloads use up to 12 workers
  and include a Wi-Fi-only toggle.
- Download storage counts load in the background. Notifications are rate-limited;
  idle download workers exit instead of repeatedly waking the CPU.
- VIE1925 audio needs about 1.16 GB; NIV audio needs about 1.08 GB.
  NIVUK (David Suchet) needs about 1.20 GB.
  VIE2010 text uses VIE1925 audio, not a VIE2010 recording.
- English audio: NIVUK (David Suchet, Anglicised) is first and the default;
  NIV (Max McLean) remains selectable. Choose the recording above the player or
  in Downloads. Changing it preserves play/pause state and starts the chapter
  from the beginning. Files, positions, download queues, and loops stay separate.
  Existing NIV files are retained. English text remains NIV, not NIVUK text.
- Use the centered arrow handle on the audio bar to collapse/expand playback
  controls (Offline/Online status sits quietly inside the audio bar). Chapter
  navigation remains available with wide touch targets. Changing chapters while
  paused does not start playback.
- Settings includes font size (up to 30 pt), VN/EN interface language, Day /
  Warm Paper (Sepia) / Night themes, search, highlights, named playback loops,
  and an optional Keep screen on toggle (off by default). Save books or chapters
  in selection order; repeat the whole selection. Selecting outside the active
  loop turns looping off, but keeps saved loops. NIV and VIE1925 loops are separate.
- Settings stays open when choosing options; font sizes can be previewed without
  reopening the chooser. Close the chooser explicitly; Back or tapping outside closes the menu.
- Playback supports background/lock-screen controls, rewind/forward 15 seconds,
  speed, and a sleep timer (fixed minutes, end of current chapter, or end of
  current book). Minute remaining time is shown in whole minutes.

## Folder Layout

```text
README.md       The only project guide
app/            Android application, bundled text, notices, and regression tests
gradle/         Gradle wrapper; keep gradlew and the root Gradle files too
tools/          Release, validation, and authorized data-maintenance tools
install/        One current local installer: NgheKinhThanh1925.apk (not in Git)
archive/        Old installers/builds/settings; recovery only (not in Git)
```

Old APKs are removed from the repository's current files; Git history and older
Releases preserve published versions. Never use an archived installer as latest.
To refresh the local installer from the official release:

```powershell
.\tools\sync_latest_release.ps1
```

This checks the release URL, version metadata, size, and SHA-256 before replacing
the local installer. A different existing installer is archived first.

## Develop And Verify

Open this project folder in Android Studio. Use JDK 21, Android SDK 35, and Git.
Android Studio supplies the SDK location in the untracked `local.properties`.
When checked out inside OneDrive, `app/build.gradle.kts` and `tools/verify.ps1`
automatically place build outputs and caches under `%LOCALAPPDATA%\NgheKinhThanh1925\`
(and reuse `%USERPROFILE%\.gradle`) so builds do not clutter OneDrive.

Run verification from the project root:

```powershell
.\tools\verify.ps1              # checks, release-tool & Python tests, unit tests, lint, release APK
.\tools\verify.ps1 -Mode Fast   # fast layout, release-tool, and Python parser checks only
.\tools\verify.ps1 -Mode Test   # fast checks + Android unit tests
```

The release APK is `$env:LOCALAPPDATA\NgheKinhThanh1925\build\outputs\apk\release\app-release.apk`.
Robolectric tests simulate Android; they do not replace testing on a real phone.
Use the existing private signing key, not a newly generated key. Its certificate
SHA-256 is `364b713d0baf12a9c45ed74b5c224b8bc8a10d24582eb61939c380456914c613`.
Back it up privately. Never commit keys, credentials, local settings, or builds.

## Publish An App Update

For an app change, increment `versionCode` and `versionName` in
`app/build.gradle.kts`, run the checks above, then commit and push to `main`.
Sign in with Git Credential Manager using an account with repository write access.

```powershell
$build = "$env:LOCALAPPDATA\NgheKinhThanh1925\build"
.\tools\publish_release.ps1 -ApkPath "$build\outputs\apk\release\app-release.apk" -SourceCommit (git rev-parse HEAD) -Notes 'Describe the app changes.'
```

The publisher checks signing/build metadata, uploads one versioned APK and
`update.json` to a draft, verifies the uploaded file, publishes, and refreshes
`install/`. The permanent download link at the top needs no version edits.
Never replace a published APK, put an APK in the source tree, or rewrite history.
Documentation-only cleanup does not require a new app version.

## Data And AI Maintenance

- **Keep the app super lightweight and simple for older/low-tech users:**
  - Do not add third-party runtime dependencies, background polling, alarms,
    persistent network listeners, unnecessary wake locks, or database bloat
    (such as FTS indexes in `bible.db`). Keep CPU, memory, battery, and APK size
    minimal; omit or simplify any feature that adds heavy compute, power cost,
    or UI complexity.
  - Keep the top toolbar, player bar, and dialogs uncluttered with large touch
    targets and plain everyday Vietnamese/English wording (no technical jargon).
    Avoid hidden gestures that conflict with vertical scrolling or system Back.
- Start with `git status`; preserve unrelated edits. Work in this checkout,
  not an older staging copy. Run `tools/verify.ps1` (or `tools/check_project.ps1`)
  before committing.
- Reader UI: `MainActivity.kt`, `ReaderPalette.kt`; playback & sleep session:
  `PlaybackSession.kt` (single owner of playback state, focus, loops,
  checkpoints, screen-off listening time, and sleep timers; `MainActivity`
  subscribes without idle polling) with `AudioPlayerService.kt` as the thin
  Android foreground/media adapter; loops: `PlaybackLoopStore.kt` and the two
  `PlaybackLoop*Dialog.kt` files; search/highlights/reading time:
  `BibleSearch.kt`, `ReaderDataStore.kt`, `BibleSearchDialog.kt`, `BookmarksDialog.kt`.
- Preserve paused state, sleep/focus handling, signing identity, and existing
  downloaded filenames. NIV and Vietnamese audio storage must remain separate.
- `app/src/main/assets/bible.db` is already complete. Do not rebuild or fetch
  Bible content during ordinary app builds. Authorized refresh tools, in order:
  `import_youversion_text.py`, `import_additional_versions.py`, `import_niv_audio.py`.
  The text importers explain required arguments through `--help`; back up the
  database first. Data tools require Python 3 and BeautifulSoup (`pip install beautifulsoup4`).
  Offline parser tests: `python -m unittest discover -s tools -p 'test_*.py'`.
- Content provenance/copyright notices are retained under `app/src/main/assets/`:
  `VIE1925_SOURCE.txt`, `TEXT_VERSIONS_SOURCE.txt`, `NIV_AUDIO_SOURCE.txt`, and `NIVUK_AUDIO_SOURCE.txt`.
  VIE1925 is public domain; VIE2010/NIV are copyrighted and require permission.
  The owner's stated authorization is not a license for third-party redistribution.
- `tools/import_nivuk_audio.py` imports only the public Suchet NIVUK recording's
  chapter links and sizes. It validates all 1,189 chapters and preserves existing
  database content; `archive/nivuk-audio-cache/` allows resuming.
  No recordings are bundled in the APK.
