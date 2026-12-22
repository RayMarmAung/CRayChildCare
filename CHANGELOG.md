# Changelog / Fix Log

All notable features and fixes for **CRayChildCare** (`CRayAdmin` & `CRayChild`).

## [v1.5.5] - 2026-12-23
### Added
- **OS-Level Uninstall Protection via Device Owner (`setUninstallBlocked`)**: Added `DeviceOwnerProtectionHelper` and Setup status/instructions so provisioning `CRayChild` as Device Owner physically disables uninstalling `System Guard` across Home screen, Settings, Package Installer, and Safe Mode (while auto-granting Camera & Mic permissions for Video Call, and cleanly clearing Device Owner when a parent taps **Unprotect** in `CRayAdmin`).
- **Full-Screen Incoming Video Call Notification (`USE_FULL_SCREEN_INTENT`)**: Added high-priority `CATEGORY_CALL` full-screen incoming call notifications so live WebRTC video calls pop up immediately on Xiaomi HyperOS / Android 14–16 without needing to tap `System Guard`.
- **Xiaomi HyperOS / MIUI Uninstall Guard Matcher & Unit Tests**: Added `UninstallGuardMatcher` + `UninstallGuardMatcherTest` covering HyperOS/MIUI packages, launcher dialogs, Accessibility/Device Admin protection, and English/Myanmar/Chinese locales.

### Changed
- **Streamlined `CRayAdmin` & `CRayChild` UI**:
  - Removed the **Study Mode** / **Family Time** routine strip and removed the **LOCK ALL / UNLOCK ALL** bar from the **Children** tab (kept on the **Devices** tab).
  - Removed the `Study` chip/section from **Children → Apps** (now clean **Count | Block | Limit** rules) and removed the "Open Allowed" button from the child lock screen.
  - Removed static **Parent Lock Message** fields from **Edit Child** and **Lock Screen Messages**; **Parent Lock Message** is now prompted directly when clicking **Lock** or **LOCK ALL NOW**.
  - Removed the manual **Sync Mode / Wi-Fi Only Mode** toggle from both apps — both now always run **Auto Sync (Home Wi-Fi first + automatic Cloud fallback)**.

### Fixed
- **Reset Today (`0m`) Over Cloud Sync**: Fixed `FamilyRepository` not calling `applyChildUsageResetIfNeeded()` on Cloud Sync merges, cleared device usage/slot maps on Cloud in `resetChildUsageToday()`, and ignored pre-reset device heartbeats in `recalculateSharedChildTotalsFromDevices()` so resetting to `0m` stays at `0m` even with sleeping/offline tablets.
- **Screen-Locked Tablets Showing Offline**: Switched Doze heartbeat alarms to `PendingIntent.getForegroundService()` + `setExactAndAllowWhileIdle()`, extended the heartbeat wake lock to 12s (released immediately on completion), and increased `ManagedDevice.isOnline()` tolerance to 10 minutes to survive Android/HyperOS 9-minute Doze floors.
- **Accessibility Service Stability, Autostart & Settings Access**:
  - Set `android:exported="true"` on `ChildLockAccessibilityService`, wrapped `onAccessibilityEvent` against stale-node crashes, slashed launcher Binder IPC, added a 4-second post-connect grace period so enabling Accessibility never kicks itself out, and ignored Device Owner `"Managed by System Guard"` banners so normal Settings pages open freely.
  - Fixed Android 15/16 `BOOT_COMPLETED` / background `SecurityException` in `ScreenTimeMonitorService.startForegroundCompat()` by falling back to `FOREGROUND_SERVICE_TYPE_SPECIAL_USE`, plus a backup autostart hook in `ChildLockAccessibilityService.onServiceConnected()`.
  - Hardened `ChildDeviceAdminReceiver.onDisableRequested()` to immediately lock the screen (`dpm.lockNow()`) and alert `CRayAdmin` on unauthorized deactivation, and stopped lock-screen PIN unlocks from pausing uninstall protection.
- **Live WebRTC Video Call Handshake & Launch**: Moved `VideoCallActivity` signaling polling into `WebViewClient.onPageFinished()`, deduplicated `getUserMedia` camera startup via a shared promise, added a 6s launch grace window when waking from a locked screen, and always displayed Camera permission in Setup.
- **Cloud Sync & VPS Relay Reliability**: Added `gzip` compression, 8s/10s timeouts, automatic 1-time fast retry, 3-failure disconnect debounce, tightened standby Cloud fallback from 20s to 6s, and switched `vps-server/server.js` from blocking `fs.writeFileSync` to 1.5s debounced async `fs.promises` writes + gzip responses.
- **Shared Limit Counted APKs**: Preserved explicitly selected `Count` APKs in `FamilyRepository.incrementChildScreenTime()` so preinstalled apps selected by parents are always credited in both Shared Today and per-app charts.

## [v1.5.3] - 2026-12-21
### Added
- **Built-in 2-Way Live Video Call (`📹 Video`)**: Added live WebRTC audio+video calling right beside **🎙️ Call** in `CRayAdmin → Devices` using Android WebView WebRTC + existing VPS signaling (with Mute, Camera toggle, Front/Back Flip, speakerphone routing, and incoming call support even while locked).
- **Dedicated 3-Type Lock Screen Messages**: Separated **⏱️ Daily Shared Limit Message**, **🌙 Bedtime Lock Message**, and **🔒 Parent Lock Message** across `Edit Child`, `Lock Text`, and the `Lock` confirmation dialog (plus clear `"🕒 Outside Allowed Hours!"` messaging during daytime windows).
- **Persistent Saved Child APK List & `Study` App Classification**: Permanently caches all discovered child APKs on disk in `CRayAdmin` (so they never disappear on app restart or when tablets are offline) and classifies APKs cleanly as **Count | Study | Block | Limit** (`Free` renamed to `Study`).

### Fixed
- **Next-Day Auto-Reset of Extended Bonus Time (`Extend`)**: Added `bonusMinutesDate` and `normalizedForDate(today)` across Cloud usage PATCH, LAN sync, peer-tablet sync, and `ScreenTimeMonitorService` so yesterday's extended minutes always drop back to the normal daily limit on the next day.
- **Dynamic Mon–Sun Limits**: Fixed Firestore sync, Gson null-safety on legacy profiles, `EditChildDialog` today-day selection & hiding the unused Default Limit slider when Mon–Sun is ON, and `⚡ Lower Daily Limit -15m` lowering today's dynamic day limit.
- **Weekend Bedtime & Allowed Time Windows**: Fixed Gson zero/null defaults (`0:00 – 0:00`) breaking weekend bedtime lock/unlock and legacy `allowedTimeWindows` records.
- **Healthy Short Break**: Fixed Gson `0`/`false` defaults resetting continuous-use timer on brief screen-off, persisted `lastBreakTickMs` across reboots, re-enforced active breaks on the Home screen / after service restarts, and added an inline warning if `After` ≥ daily limit.
- **Children Tab Live State & Instant Unlock**: Prevented open dialogs (`Edit Child`, `Apps`, `Lock Text`, `Reset Today`) from overwriting live usage snapshots, made `Extend` / `Redeem Star` / `Reset Today` clear device `remoteForceLock` with instant UDP unlock, and stopped logging `FACE_DETECTED` in the live activity feed when Face Recognition is disabled.

## [v1.5.2] - 2026-12-18
### Added
- **Explicit Counted Apps APK Picker (`Count ✓`)**: Browse all installed APKs fetched from child devices in `CRayAdmin → Children → Apps` and tap **`Count`** on specific apps (e.g. YouTube, Roblox, games) so **only** those selected APKs (+ time-limited apps) count toward **Shared Today** screen time.
- **Remote Unlock During Bedtime / Time's Up / Break (`UNLOCK_NOW`)**: Tapping **Unlock** or **UNLOCK ALL** in `CRayAdmin` now immediately dismisses Bedtime, Time's Up, and Short Break locks over both **Home Wi-Fi and 4G/5G Cloud Sync** with a 15-minute parent override.
- **1-Tap Device Admin Setup Row**: Added **Uninstall Protection (Device Admin)** directly under `CRayChild → 2. Grant Daemon Permissions`.

### Fixed
- **Shared Today Cloud Sync & Device Merge**: Fixed Cloud polling overwriting local `usedSecondsToday` or wiping Wi-Fi-connected devices; Cloud device sync now merges cleanly and recalculates Shared Today slot bitsets.
- **Dedicated Tablet Face ID & Uninstall Protection Defaults**: Fixed Gson defaulting missing `uninstallProtected` / `faceRecognitionRequired` flags to `false` on fresh VPS device records.
- **Uninstall Protection False Positive on Other Apps**: Scoped Accessibility uninstall detection strictly to the single active foreground window (never background launcher windows) and cleared long-press state when long-pressing other apps, so only `System Guard` (`CRayChild`) is protected while all other apps uninstall normally.

## [v1.5.1] - 2026-12-18
### Added
- **Smart Auto Sync (Home Wi-Fi First + 20s Cloud Standby)**: Automatically detects when all paired devices are on the same Home Wi-Fi and uses fast Local Wi-Fi (~25ms) as primary while throttling Cloud Sync to a lightweight 20s standby check (cutting VPS traffic by ~90% while still allowing a remote parent on 4G/5G to lock, message, or call home tablets). Automatically wakes up to fast 1.5s Cloud Sync within 1 second whenever any device moves to 4G/5G or another Wi-Fi.
- **GNU GPL v3.0 License**: Switched project license to **GNU General Public License v3.0 (GPL-3.0)**.

## [v1.5.0] - 2026-12-18
### Added
- **Built-in VPS Cloud Sync + Simple Wi-Fi Only Mode Toggle**: Pre-configured both `CRayAdmin` and `CRayChild` with the dedicated VPS Cloud Sync Relay so 4G/5G Mobile Data & Wi-Fi sync works immediately out of the box with zero URL setup. Simplified Sync Mode UI to a single **Wi-Fi Only Mode** toggle in both apps.
- **Self-Hosted VPS Sync Relay (`vps-server/`)**: Added zero-dependency Node.js relay server (`vps-server/server.js`) with atomic disk persistence and `systemd` service (`vps-server/cray-sync.service`).
- **Admin Alert Notifications & Lock/Foreground Policy Helpers**: Added `AdminAlertNotifier`, `ForegroundAppResolver`, `LockPolicyHelper`, and `MathQuizGenerator` with expanded unit tests (`NewFeaturesUnitTest`) and Accessibility/Overlay lock hardening on `CRayChild`.

## [v1.3.0] - 2026-12-17
### Added
- **Child Profile Photos (Synced Across All Admin Devices)**: Tap any child's avatar on the Children tab (or inside Add/Edit Child) to pick, change, or remove a square-cropped, EXIF-oriented profile photo (`192×192` JPEG) with timestamped conflict-free sync across LAN, Cloud REST, and Firestore.
- **Compact & Foldable Admin UI Across All Tabs**:
  - **Children Tab**: Two-row action layout (`Extend`, `Face`, `Apps`, `Lock Text`, `Stars`, `Reset Today` in Row 1; `Msg All`, `Call All`, `Lock/Unlock` in Row 2) with Delete icon moved right beside Edit (pencil) with confirmation dialog.
  - **Edit Child Dialog**: Single-row `Avatar + Name + Change/Remove Photo` header and 6 foldable accordion GroupBoxes with live summaries (`Daily Shared Limit`, `Bedtime Lock`, `Allowed Time Windows`, `Lock Screen & Alerts`, `Healthy Short Break`, `Stars & Rewards`).
  - **App Rules, Extend, Lock Text, Stars, Face & Settings**: Compact wider dialogs, foldable rule categories & quick presets, single-row app rule chips, and foldable `Sync Mode` & `Parent Controls` GroupBoxes.
  - **Devices Tab**: Compact device cards with foldable `🎛️ Controls` (`Stop / Vol- / Vol+ / Mute` row, `Msg / Call / 🔔 Ring` row, `Show/Hide Icon / Face Rec` row) and dedicated bottom `Lock / Unlock` row.
- **Advanced Activity & Reports (`Daily / Weekly / Monthly / Yearly`)**:
  - 4-period usage analytics with 365-day history retention (`dailyHistoryMinutes` & `dailyAppHistoryMinutes`), **APK Usage Donut Pie Chart**, **Smart Advice Banner** (`Reduce` / `Keep` / `Increase`) with 1-tap **`⚡ Lower Daily Limit -15m`** / **`⭐ Award +1 Star`** actions, and **A4 PDF Report Export** (`📄 PDF`).
- **🙋 Child "Ask for More Time" Requests**: Lock-screen request button (`+10m` / `+15m` with quick reason) that appears as a live banner in `CRayAdmin` with 1-tap **✓ Allow** / **✕ Deny**.
- **📚 One-Tap Study Mode (45m) & 🍽️ Family / Dinner Mode (30m)**: Quick routine toggles on the Children tab — Study Mode temporarily allows only `Free / Study` apps, and Family Mode sets a friendly timed lock that auto-unlocks when finished.
- **🔔 "Find My Tablet" Loud Ring**: Rings a child's device loudly for 12 seconds (even when muted) and restores volume afterward.
- **🆕 New App Installed Alerts & Auto-Block**: Automatically detects newly installed apps/games on child devices, shows a 1-tap **Block / Allow** alert banner in `CRayAdmin`, and supports optional **Auto-Block Newly Installed Apps** per child.

### Fixed
- **Automatic Morning Unlock After Parent Lock + Bedtime**: Parent locks placed before bedtime finishes (e.g., last night or during bedtime) now **automatically unlock** once tomorrow's bedtime schedule ends, while locks placed *after* today's bedtime stay locked until unlocked or the next morning.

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
