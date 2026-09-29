# Changelog

All notable changes to this project are documented here. Format loosely
follows [Keep a Changelog](https://keepachangelog.com/en/1.1.0/).

## [0.3.0] - 2026-09-29

### Added
- **Vocabulary** screen: Anki-style flashcards (SM-2 grading) for words KOReader's
  vocabulary-builder plugin has logged, with real definitions parsed from KOReader's on-device
  StarDict dictionaries, filterable by book and by inferred language.
- A browsable list of every filtered word on the Vocabulary page — sortable A–Z, most recently
  added, or most recently studied, with a reverse toggle — where tapping a word opens its
  definition and the sentence it came from, with Previous/Next to step through the list.
- Dictionary cycling on both the study and word-detail screens: page through every installed
  dictionary that has an entry for a word, mirroring KOReader's own dictionary popup.
- A "Refresh" action on the Vocabulary and Stats screens, matching the one Home already had.

### Fixed
- The Vocabulary page could take several minutes to load, and sometimes showed only the Study
  button with no word list — caused by resolving every logged word's dictionary definition twice
  per page load, plus opening and closing a new SQLite connection on every single word lookup
  instead of reusing one per dictionary. Both fixed, and a permanent in-memory cache now makes
  repeat visits near-instant instead of re-resolving from scratch every time.
- The Vocabulary word-context excerpt (the sentence a word was looked up in) never actually
  included the word itself, and StarDict entries with HTML entities (like `&nbsp;`) showed the
  raw entity instead of the decoded character.

## [0.2.1] - 2026-09-14

### Fixed
- Mihon - Current Manga widget occasionally falling back to the generic
  "Open KOReader Companion to set up" message even when Mihon access was
  correctly granted and working — a transient read/decode failure of the
  Mihon backup file was propagating uncaught instead of being handled the
  same way the KOReader widget already handles its own transient failures.

## [0.2.0] - 2026-09-14

### Added
- Mihon - Current Manga: a new standalone home-screen widget mirroring the
  existing KOReader-only Currently Reading widget, for when you only want
  the manga you're reading in Mihon.
- Config screen: a one-tap "Allow background refresh" action that exempts
  the app from battery optimization, so scheduled widget refreshes actually
  run on time instead of being deferred by the OS.
- Tapping a widget's stats or reading-activity heatmap area now opens
  straight to the in-app Stats screen, on every widget that shows one
  (Reading Stats, Reading Activity, Combined, All Sources).

### Changed
- Book covers now show rounded corners everywhere they appear — in-app and
  across every widget.

### Fixed
- Widgets going stale (showing yesterday's data) on devices where the OS
  defers background jobs under Doze/App Standby — the periodic refresh
  itself was already correctly scheduled at Android's 15-minute floor; the
  real fix is letting the user exempt the app from battery optimization.

## [0.1.1] - 2026-09-07

### Fixed
- Currently Reading widget's cover now scales to the actual size the
  launcher grants it, instead of leaving dead whitespace on hosts that hand
  out more than the widget's declared minimum size.
- Status bar overlap on some devices/screen configurations.
- Lowered `minSdk` from 33 to 26 — fixes an install-parsing failure on an
  older Android device.
- Release APKs are now signed automatically when a local release keystore
  is present.

## [0.1.0] - 2026-08-20

Initial public release.
