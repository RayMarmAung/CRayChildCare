# Changelog / Fix Log

All notable features and fixes for **CRayChildCare** (`CRayAdmin` & `CRayChild`).

## [v1.1.1] - 2026-12-16
### Fixed
- **Accurate Offline Child-Device Time Counting**: Persisted each child tablet's daily active 5-second time slots to disk (`SharedPreferences`) so usage time is never lost when Mom/Dad's phone is screen-off/asleep or when a service restarts.
- **Honor / Xiaomi Background Battery-Throttle Gap Recovery**: Removed the 30-second per-tick cap in `ScreenTimeMonitorService`, switched screen-state checks to live `PowerManager.isInteractive`, and added `UsageStatsManager` (`SCREEN_INTERACTIVE` / `SCREEN_NON_INTERACTIVE`) gap recovery so full screen-on minutes are counted even when OEM battery savers throttle background coroutines.
- **Simultaneous Multi-Device Deduplication (Counts as 1 Device)**: Added 5-second daily slot bitsets (`DailyTimeSlots`) with bitwise-OR union in `CRayAdmin` so using 2 tablets at the exact same time counts as **1x wall-clock time** instead of double-counting, while non-overlapping time across tablets adds together accurately.
- **Daily Shared Limit Range**: Increased the `CRayAdmin` Daily Shared Limit slider from `15–240 min` to **`15–360 min` (6 hours)** with hours/minutes formatting.

## [v1.1.0] - 2026-12-16
### Added
- **Multi-Admin Wi-Fi Sync (Mom & Dad Simultaneously)**: Child tablets now auto-discover and report to all active `CRayAdmin` phones on home Wi-Fi; `CRayAdmin` phones sync rules, locks, usage totals, and voice replies peer-to-peer (`CRayAdmin` ↔ `CRayAdmin`).
- **Two-Way Walkie-Talkie Talk Back**: Added a `🎤 Talk Back` button right on the child's floating call banner so children can record and send a real voice reply straight back to both parents' `CRayAdmin` phones (auto-plays with **🔊 Replay** and **🎤 Reply** buttons).
- **Top-Bar 🔄 Refresh Button** in `CRayAdmin` for instant LAN discovery, peer-admin sync, and Cloud Sync refresh.
- **Real-Time 5-Second Usage Reporting & Live Seconds Display** (`12m 35s`) in `CRayAdmin`.

## [v1.0.0] - 2026-12-16
### Added
- Initial public open-source release (MIT License).
- Multi-child on-device Face Recognition (`ML Kit` + 192-D HOG/Landmark + optional TFLite) and per-device Face ID ON/OFF toggle.
- 9 animated mocking faces (including Como Chick, Larva Red/Yellow, Cheeky Bunny, Silly Frog) with synthesized funny cartoon sounds and 10 animated wallpapers (default: Pink Chicks).
- Healthy Short Breaks, Automatic Bedtime Unlock (`21:00 → 07:00`), Live Multi-App / Split-Screen / PiP Monitoring, Free/Study Excluded Apps (Teams, WPS Office, Zoom), Time's Up Rewards (Math Quiz + PDF Class Review Sheet with smart offline answer matching & 8-second answer review).
- Full Unicode & Myanmar Unicode support (bundled Noto Sans Myanmar font + UTF-8 sync) and custom **R** app icon/logo.
