# Changelog

All notable changes to this project are documented here. Format loosely
follows [Keep a Changelog](https://keepachangelog.com/en/1.1.0/).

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
