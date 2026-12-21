# Adhan & Iqama

A prayer-time and congregation reminder app for Android and macOS. Each platform reads the selected mosque's published My Masjid timetable directly; the app does not calculate substitute prayer times. The default timetable is Myftinia e Tiranës, Albania.

| Platform | Source version | Requirements |
| --- | --- | --- |
| [Android](android/README.md) | 1.5.3 | Android 8+, API 35 build tools |
| [macOS](macos/BUILD.md) | 1.0.0 | macOS 13+, Apple Silicon or Intel |

- Independent Adhan and Iqama reminders with adjustable lead times.
- English, Arabic and Albanian interfaces, mosque selection, and offline adhkar.
- Android offers optional pinned and floating countdowns. macOS keeps countdowns in the app, with menu-bar background reminders.
- No analytics. See the platform documentation for notification and location settings.

## Building
Follow the platform build instructions linked above. For macOS logic tests, run `cd macos && node --test tests/timing.test.cjs`. The checked-in macOS test timetable is synthetic and not suitable for real prayer times.

## License and assets
The original code and original bundled notification tones are MIT licensed (see [LICENSE](LICENSE)). The public project intentionally excludes private voice recordings and signing credentials. Public builds use a short synthesized tone. Third-party software, published mosque timetables, OpenStreetMap-derived map data and referenced religious texts retain their respective rights and attribution; this license does not grant rights to them. The app accesses public timetable data at runtime; My Masjid is an independent service.
