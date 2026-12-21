<p align="center">
  <img src="r_logo.png" alt="CRayChildCare Logo" width="96" />
</p>

<h1 align="center">CRayChildCare</h1>
<p align="center">
  <strong>Open-Source Android Parental Control, Face-Recognition Screen Time, Study Rewards &amp; Family Audio/Video Call Suite</strong>
</p>
<p align="center">
  <a href="LICENSE"><img src="https://img.shields.io/badge/License-GPLv3-blue.svg" alt="License: GPL v3" /></a>
  <img src="https://img.shields.io/badge/Platform-Android%208.0%2B-3DDC84.svg" alt="Android 8.0+" />
  <img src="https://img.shields.io/badge/Kotlin-Jetpack%20Compose-7F52FF.svg" alt="Kotlin & Jetpack Compose" />
</p>

**CRayChildCare** is a two-APK native Android parental control system built with **Kotlin**, **Jetpack Compose**, **CameraX**, **Google ML Kit**, and **TensorFlow Lite**:

1. **`CRayChild` (`child-app`, disguised as `System Guard`)** — Lightweight background daemon APK installed on your children's tablets and shared parent phones.
2. **`CRayAdmin` (`admin-app`)** — Parent control center APK installed on Mom/Dad's phone to enroll children, manage screen time & healthy breaks, set app rules, upload PDF class review sheets, make instant voice calls to tablets, customize cute animated lock screens, and monitor running apps in real time.

> Download the latest signed APKs from the **[GitHub Releases](https://github.com/RayMarmAung/CRayChildCare/releases)** page. See **[CHANGELOG.md](CHANGELOG.md)** for the full fix log.

---

## Detailed Features

### 1. Multi-Child Face Recognition & Per-Device Modes
- **Shared Tablet / Parent Phone Mode (`Face Recognition: ON`)**:
  - Uses on-device **Google ML Kit + 192-D HOG/Landmark** matching (plus optional `mobilefacenet.tflite`) to recognize **which child** is using a shared tablet or parent phone.
  - Automatically counts screen time **separately for each child's daily pool** — when Child B picks up the tablet after Child A's time is up, it switches to Child B's timer and unlocks automatically if Child B still has time remaining.
  - Unrecognized (adult) faces pause counting and never lock the device.
- **Dedicated Child Tablet Mode (`Face Recognition: OFF`)**:
  - Assign a personal tablet directly to one child with **zero camera usage** (saves battery, no camera permission needed) while syncing into the same **shared daily screen-time pool** across all devices.
- **Admin-Only Enrollment**: All child profiles and multi-angle face enrollments are done exclusively in `CRayAdmin`. Raw face photos never leave your device — only numeric embeddings sync.

### 2. Cute Animated Mocking-Face Lock Screen, Sounds & Wallpapers
- **9 Animated Cartoon Mocking Faces** (squash-and-stretch bounce, rolling googly eyes, wiggling tongues, and interactive tap-to-boing):
  - 😜 **Cheeky Tongue** (flapping teasing hands + wagging tongue)
  - 🤪 **Silly Wink**
  - 🤡 **Giggling Clown**
  - 🦉 **Sleepy Bedtime Owl**
  - 🐤 **Como Chick** (chubby yellow chick with curly top tuft, flapping wings & cheeky wink)
  - 🐛 **Larva Red** (bouncing twin antennae, giant mismatched googly eyes, buck tooth & floppy tongue)
  - 💛 **Larva Yellow** (chubby yellow larva with silly single antenna & goofy grin)
  - 🐰 **Cheeky Bunny** (bouncing floppy ear, twitching nose & teasing tongue)
  - 🐸 **Silly Frog** (giant popping top eyes & bouncing frog tongue)
- **17 Funny Kid-Friendly Cartoon Sound Effects** (synthesized in real time on Media audio stream, zero external MP3s, with automatic non-repeating shuffle rotation):
  - 9 character signature sounds plus **Rubber Chicken Chaos**, **Banana-Peel Slip & BONK!**, **Whoopee Cushion Toot**, **Kazoo Party Fanfare**, **Alien Bloop-Bleep**, **Playful Puppy Yip**, **Pinball Boing & DING!**, and **Giggly Duck Parade** — plus chipmunk/minion giggles, duck quacks, bubble pops, and sad trombone *"wah-wah-waaah!"*.
- **10 Animated Selectable Lock-Screen Wallpapers**:
  - 🐣 **Pink Chicks** *(Default — pastel pink with hopping baby chicks)*, 🐤 **Como Garden**, 🐛 **Larva Duo**, 🐰 **Bunny Meadow**, 🐸 **Frog Pond**, 🌈 **Rainbow Hearts**, ☁️ **Sky Clouds**, ✨ **Mint Stars**, 🍬 **Candy Sunset**, and 🌙 **Night Galaxy**.
- **3 Dedicated Lock Screen Messages** (editable in `Edit Child`, `Lock Text`, and the `Lock` dialog):
  - **⏱️ Daily Shared Limit Message** (`TIME_UP`), **🌙 Bedtime Lock Message** (`BEDTIME`), and **🔒 Parent Lock Message** (`REMOTE_LOCK`), plus automatic `"🕒 Outside Allowed Hours!"` messaging during daytime windows.
- **Live Lock-Screen Text from `CRayAdmin`**: Update messages (or quick presets) live on an already-locked screen.
- **Media Pause & Built-in Touch Keypad**: Automatically pauses YouTube/media playback on lock (`AUDIOFOCUS_GAIN` + Home kick) and uses a built-in touch PIN keypad so Xiaomi/Honor overlays never flicker.

### 3. Dynamic Daily Limits, Allowed Time Windows, Healthy Breaks & Bedtime
- **Dynamic Per-Day Shared Limits (Mon–Sun)** (`15–360 min` / up to 6 hours):
  - Set custom screen-time limits per day of the week (e.g., extra time on Saturday & Sunday) and **Allowed Time Windows** (e.g., `7 AM–10 AM`, `12 PM–5 PM`).
- **Adjustable Short Break Mode** (`CRayAdmin` per child):
  - Automatically triggers a gentle break lock after **15–120 minutes** of continuous use for **5–30 minutes** (e.g., *"Break time! Drink a glass of water & exercise 5 min before continuing!"*).
  - Displays a live break countdown timer and **auto-unlocks** when the break ends.
- **Weekend vs. School-Night Bedtime & Automatic Wake-Up Unlock**:
  - Configurable school-night and weekend bedtime schedules (e.g., `21:00 → 07:00`) that lock automatically at bedtime and **automatically unlock** at wake-up time (`07:00`) — including clearing earlier parent locks placed the night before once tomorrow's bedtime finishes.
- **One-Tap Routine Modes**:
  - **📚 Study Mode (45m)**: Temporarily allows *only* `Free / Study` apps (blocks games/YouTube) during homework sessions.
  - **🍽️ Family / Dinner Mode (30m)**: Friendly timed lock with live countdown that **auto-unlocks** when finished.
- **Gentle Countdown Warnings**: Configurable 15-min, 5-min, and 1-min floating warning banners before lockdown.

### 4. Two-Way Live Video Call (WebRTC), Real-Time Voice Call & Instant Messages
- **Built-in 2-Way Live Video Call (`📹 Video`)**:
  - Tap **`📹 Video`** right beside **`🎙️ Call`** in `CRayAdmin → Devices` to start a real-time 2-way audio + video call over Android's built-in WebRTC engine using your existing VPS sync relay — with Mute, Camera On/Off, Front/Back Camera Flip, speakerphone routing, and incoming call support even while the child's tablet is locked.
- **Single-Device & Child-Wide Voice Calls / Messages**:
  - **Devices tab**: **`🎙️ Call`** and **`💬 Msg`** target **one specific tablet** only.
  - **Children tab**: **`🎙️ Call All`** and **`💬 Msg All`** reach **all devices** belonging to that child.
  - Record Mom or Dad's **real voice** (compressed 8 kHz PCM + GZIP) or send instant floating messages (full Unicode & Myanmar text) that appear right over YouTube or games.
- **Child Talk-Back Reply**:
  - While the call banner is showing, the child can tap **`🎤 Talk Back`** right on the banner to record a voice reply (up to 10s) and send it straight back to **both Mom's and Dad's `CRayAdmin`** phones.
  - Her voice reply **plays automatically** on `CRayAdmin` with **🔊 Replay** and **🎤 Reply** buttons.

### 5. Star / Chore Rewards & Time's Up Study Rewards
- **Star / Chore Rewards (`⭐ Stars`)**: Award stars for chores or good behavior and let kids redeem stars for bonus screen time (`5–30 min` per star).
- **Time's Up Rewards (Math Quiz & PDF Class Review Sheets)**:
  When a child's daily time runs out, they can earn **one bonus extension per day (`5–30 min`)**:
  - **Math Quiz Mode**: Generates kid-friendly arithmetic puzzles (e.g., `11 + 12 = ?`) with a built-in touch keypad.
  - **Class Review Sheet (PDF) Mode**:
    - Upload your child's school **PDF review sheet** in `CRayAdmin` (rendered to an image) along with the hidden **Answer Key**.
    - On time-up, the tablet displays the review sheet (without answers) and a built-in touch keyboard (QWERTY / MCQ / numbers).
    - **Smart Offline Answer Matcher**: Supports exact MCQs, numbers, fill-in-the-blank vocabulary with typo tolerance, built-in synonyms, parent alternatives (`happy / joyful`), short sentences with similar meaning, and **full Unicode / Myanmar text**.
    - **Learn & Reward**: As long as every question is attempted, if any answers are missed the tablet displays the **correct answers for 8 seconds** so the child learns, then automatically grants the bonus time and unlocks.

### 6. App Rules, Smart Counting & Instant Remote Device Controls
- **4-Category Per-Child App Rules** (with permanently cached child APKs that persist across `CRayAdmin` restarts even when tablets are offline):
  - **📊 Count (`Count ✓`)** — optionally pick *exact* APKs from your child's devices so **only** those selected apps (plus time-limited apps) count toward **Daily Shared Limit**.
  - **📚 Study (`Study ✓`)** — apps like **Microsoft Teams**, **WPS Office**, **Zoom**, or **Google Classroom** stay allowed during **Study Mode** and pause screen-time & break counters so homework/online classes never consume play time.
  - **🚫 Block** — instantly blocks restricted apps.
  - **⏱️ Limit** — per-app daily time limits (`15m–60m` per day for apps like YouTube or games).
- **Smart User-App-Only Counting & Advanced Activity Reports**:
  - Automatically pauses screen-time counting when no user app is open (Home screen / Launcher, Gestures, Keyboards, System UI, Settings, Recents) and filters system packages out of reports.
  - **Daily / Weekly / Monthly / Yearly Reports** (365-day retention) with **APK Usage Donut Pie Chart**, **Smart Reduce / Keep / Increase Advice** with 1-tap apply actions, and **A4 PDF Report Export**.
  - **Simultaneous Multi-Tablet Deduplication + Tablet-to-Tablet Wi-Fi Sync**: Disk-persisted 5-second slot bitsets (`DailyTimeSlots`) sync directly between a child's tablets over Wi-Fi (`UDP 48293`), count simultaneous 2-tablet use as **1x wall-clock time**, and enforce Time's Up even when all Admin phones are locked.
- **Instant (~25ms) Closed-Loop Remote Controls & Alerts**:
  - **Lock / Unlock** & **LOCK ALL NOW / UNLOCK ALL** with direct UDP push (`CRAY_ACT`) + instant UDP confirmation ACK (`CRAY_ACK`) so buttons only flip once the child tablet actually confirms.
  - **🙋 Child "Ask for More Time" Requests** (1-tap Approve/Deny banner in `CRayAdmin`), **🔔 "Find My Tablet" Loud Ring** (even when muted), **🆕 New App Installed Alerts** (with 1-tap Block/Allow & optional Auto-Block), **Child Profile Photos** synced across all Admin devices, **⏹️ Stop Current App**, **🔉 Vol- / 🔊 Vol+ / 🔇 Mute**, **🔄 Reset Today (0m)**, **🔋 Low Battery Alert (≤15%)**, **Optional Biometric / Face / PIN / Password App Lock** on `CRayAdmin`, and compact foldable GroupBox UI across all tabs.

### 7. Full Unicode & Myanmar Unicode Support
- Bundles open-source **Noto Sans Myanmar (Regular & Bold)** across both `CRayAdmin` (Jetpack Compose typography) and `CRayChild` (overlay `TextView`s with generous line spacing) so **Myanmar Unicode** and other scripts render cleanly even on Honor/Xiaomi devices with custom or Zawgyi system themes.
- Full UTF-8 byte-length handling across Wi-Fi LAN Sync, Cloud Sync, and Review Sheet answer matching.

### 8. Flexible Sync: Smart Auto Wi-Fi + Built-in VPS Cloud Sync
- **Smart Auto Sync (Home Wi-Fi First + Cloud Auto-Fallback — Zero Setup)**:
  - Pre-configured with a dedicated self-hosted VPS Cloud Sync Relay (`vps-server/server.js`), so both `CRayAdmin` and `CRayChild` sync automatically over **Home Wi-Fi and 4G/5G Mobile Data** right out of the box — just enter the same Family Code.
  - **Automatic Wi-Fi Detection**: When all paired devices are on the same Home Wi-Fi, fast Local Wi-Fi (~25ms) handles live sync while Cloud Sync drops to a lightweight 20s standby check (cutting VPS traffic by ~90% while still allowing a remote parent on 4G/5G to control home tablets). The instant any device leaves Wi-Fi, fast 1.5s Cloud Sync wakes up within 1 second.
  - Includes a single **Wi-Fi Only Mode** toggle in both apps whenever you want 100% local Home Wi-Fi only (zero internet/cloud traffic).
  - Self-hostable on any Ubuntu/Debian VPS (`vps-server/`) or Cloudflare Worker KV (`cloudflare-worker/`).
- **Zero-Config Multi-Admin Home Wi-Fi Mode** *(Works completely offline / no external servers)*:
  - **Both Mom's and Dad's phones (or 3+ Admin devices)** can control all children's tablets simultaneously using the same Family Code.
  - Child tablets auto-discover **every active `CRayAdmin`** on Wi-Fi and report heartbeats, live running apps, usage seconds, and voice replies to all of them at once.
  - `CRayAdmin` phones automatically discover each other (`CRayAdmin` ↔ `CRayAdmin`) and sync rules, locks, voice replies, and usage totals peer-to-peer (plus a top-bar **🔄 Refresh** button).

---

## Project Structure

```text
CRayChildCare/
├── shared/            # Models, LAN/Cloud sync engines, ML Kit + TFLite face matcher, mocking UI, sounds, Unicode fonts, AnswerMatcher
├── child-app/         # CRayChild daemon APK (com.cray.childcare.child)
├── admin-app/         # CRayAdmin parent control APK (com.cray.childcare.admin)
├── vps-server/        # Zero-dependency Node.js VPS Cloud Sync Relay + systemd unit
└── cloudflare-worker/ # Optional Cloudflare Worker + KV sync relay script
```

---

## Build from Source

### Prerequisites
- JDK 21 (e.g., Android Studio JBR)
- Android SDK (API 36)

### Build Commands
```powershell
# Run unit & end-to-end tests
.\gradlew.bat :shared:testDebugUnitTest

# Build Debug APKs
.\gradlew.bat :child-app:assembleDebug :admin-app:assembleDebug

# Build Signed Release APKs (requires keystore.properties in project root)
.\gradlew.bat :child-app:assembleRelease :admin-app:assembleRelease
```

### Release Signing (`keystore.properties`, gitignored)
```properties
storeFile=../keystore/cray-release.jks
storePassword=YOUR_STORE_PASSWORD
keyAlias=craychildcare
keyPassword=YOUR_KEY_PASSWORD
```

---

## License

This project is open source and licensed under the **[GNU General Public License v3.0 (GPL-3.0)](LICENSE)**.  
Bundled **Noto Sans Myanmar** fonts are licensed under the **SIL Open Font License 1.1**.
