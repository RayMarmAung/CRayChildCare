# Changelog / Fix Log

All notable features and fixes for **CRayChildCare** (`CRayAdmin` & `CRayChild`).

## [v1.2.0] - 2026-12-17
### Added
- **Instant (~25ms) Closed-Loop Lock / Unlock & Global Lock/Unlock**: Added direct UDP action push (`CRAY_ACT`) + instant 25-byte UDP confirmation ACK (`CRAY_ACK`) from Child → Admin so `Lock Now` / `Unlock` / `LOCK ALL NOW` / `UNLOCK ALL` flip only once the child tablet confirms, with zero bounce.
- **Remote Device Controls**: Added **`⏹️ Stop`** (with confirmation dialog & `Stopping...` ACK), **`💬 Msg`** (instant floating Unicode message), **`🎙️ Call`** (scoped to target device on Devices tab, plus **`💬 Msg All`** & **`🎙️ Call All`** on Children tab), and **`🔉 Vol-` / `🔊 Vol+` / `🔇 Mute`** with live media volume %.
- **Dynamic Daily Limits (Mon–Sun) & Allowed Time Windows**: Customize daily shared screen-time limits per day of the week (e.g., extra weekend time) and define allowed play windows (e.g., `7 AM–10 AM`, `12 PM–5 PM`).
- **Weekend vs. School-Night Bedtime**, **⭐ Star / Chore Rewards**, **`🔄 Reset Today (0m)`**, **🔋 Low Battery Alerts (≤15%)**, and **Optional Biometric / Face / PIN / Password App Lock** on `CRayAdmin`.
- **Direct Tablet-to-Tablet Wi-Fi Slot Sync (`UDP 48293`)**: Syncs shared daily screen-time slots directly between a child's tablets even while all Admin phones are locked or offline.
- **17 Funny Cartoon Sounds with Shuffle Rotation**: Added 8 new funny sounds (Rubber Chicken Chaos, Banana-Peel Slip & BONK!, Whoopee Cushion Toot, Kazoo Party Fanfare, Alien Bloop-Bleep, Playful Puppy Yip, Pinball Boing & DING!, Giggly Duck Parade) with automatic non-repeating shuffle.

### Fixed
- **Pause Counter on Home / System Apps & Clean Activity Reports**: Added unified `SystemAppFilter` so screen-time counting pauses when no user app is open (Home/Launcher, Gestures, Keyboards, System UI, Settings, Recents) and system apps are excluded from `Activity → Top Apps Today`.
- **Zero Lock/Unlock Oscillation**: Admin now updates state before firing UDP, and the child tablet applies local state immediately with a 4.5s anti-bounce guard against stale in-flight `/sync` responses.
- **Reliable Remote Stop / Msg / Volume Commands**: Removed clock-skew command dropping, removed background `AudioManager.FLAG_SHOW_UI` for Honor/Xiaomi compatibility, and routed all remote commands over instant UDP with command-ID deduplication.
- **Screen-Off Wi-Fi Heartbeat**: Added `WifiLock` + 60-second Doze alarm heartbeat + Battery Unrestricted setup checklist so sleeping tablets stay online in `CRayAdmin`.

## [v1.1.1] - 2026-12-16
### Fixed
- **Accurate Offline Child-Device Time Counting**: Persisted each child tablet's daily active 5-second time slots to disk (`SharedPreferences`) so usage time is never lost when Mom/Dad's phone is screen-off/asleep or when a service restarts.
- **Honor / Xiaomi Background Battery-Throttle Gap Recovery**: Removed the 30-second per-tick cap in `ScreenTimeMonitorService`, switched screen-state checks to live `PowerManager.isInteractive`, and added `UsageStatsManager` (`SCREEN_INTERACTIVE` / `SCREEN_NON_INTERACTIVE`) gap recovery so full screen-on minutes are counted even when OEM battery savers throttle background coroutines.
- **Simultaneous Multi-Device Deduplication (Counts as 1 Device)**: Added 5-second daily slot bitsets (`DailyTimeSlots`) with bitwise-OR union in `CRayAdmin` so using 2 tablets at the exact same time counts as **1x wall-clock time** instead of double-counting, while non-overlapping time across tablets adds together accurately.
- **Daily Shared Limit Range**: Increased the `CRayAdmin` Daily Shared Limit slider from `15–240 min` to **`15–360 min` (6 hours)** with hours/minutes formatting.
- **Alphabetical Stable Device List**: Devices in `CRayAdmin` are now permanently sorted alphabetically (by name + ID) instead of jumping around on every heartbeat.
- **Bulletproof Offline New-Day Time's Up Lock**: Explicitly updates `lastUpdatedDate` and checks disk-persisted daily seconds locally in `ScreenTimeMonitorService` so child tablets always lock when their daily limit is reached even if all Admin phones have been locked since yesterday.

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
