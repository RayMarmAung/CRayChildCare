<p align="center">
  <img src="r_logo.png" alt="CRayChildCare Logo" width="96" />
</p>

<h1 align="center">CRayChildCare</h1>
<p align="center">
  <strong>Open-Source Android Parental Control, Face-Recognition Screen Time, Study Rewards &amp; Family Voice Call Suite</strong>
</p>
<p align="center">
  <a href="LICENSE"><img src="https://img.shields.io/badge/License-MIT-blue.svg" alt="License: MIT" /></a>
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
- **Funny Kid-Friendly Cartoon Sound Effects** (synthesized in real time on Media audio stream, zero external MP3s):
  - Chipmunk/Minion giggles, rubber-chicken squeaky toys, big wet cartoon raspberries, silly duck quacks, bubble pops, classic *"wah-wah-waaah"* sad trombone, springy triple boings, and comical snore-snorts.
- **10 Animated Selectable Lock-Screen Wallpapers**:
  - 🐣 **Pink Chicks** *(Default — pastel pink with hopping baby chicks)*, 🐤 **Como Garden**, 🐛 **Larva Duo**, 🐰 **Bunny Meadow**, 🐸 **Frog Pond**, 🌈 **Rainbow Hearts**, ☁️ **Sky Clouds**, ✨ **Mint Stars**, 🍬 **Candy Sunset**, and 🌙 **Night Galaxy**.
- **Live Lock-Screen Text from `CRayAdmin`**: Update messages (or quick presets) live on an already-locked screen.
- **Media Pause & Built-in Touch Keypad**: Automatically pauses YouTube/media playback on lock (`AUDIOFOCUS_GAIN` + Home kick) and uses a built-in touch PIN keypad so Xiaomi/Honor overlays never flicker.

### 3. Healthy Short Breaks & Automatic Bedtime Schedules
- **Adjustable Short Break Mode** (`CRayAdmin` per child):
  - Automatically triggers a gentle break lock after **15–120 minutes** of continuous use for **5–30 minutes** (e.g., *"Break time! Drink a glass of water & exercise 5 min before continuing!"*).
  - Displays a live break countdown timer and **auto-unlocks** when the break ends.
- **Automatic Bedtime & Daily Reset**:
  - Configurable bedtime window (e.g., `21:00 → 07:00`) that locks automatically at bedtime and **automatically unlocks** at wake-up time (`07:00`) or daily reset.
- **Gentle Countdown Warnings**: Configurable 15-min, 5-min, and 1-min floating warning banners before lockdown.

### 4. Two-Way Real-Time Voice Call (Walkie-Talkie) & Spoken Announcements
- **Instant Voice Call to Child's Tablet** (`CRayAdmin` → **Call** button):
  - Hold to record Mom or Dad's **real voice** (compressed 8 kHz PCM + GZIP) or tap quick presets (*"It's dinner time, come on baby!"*, *"Come to your study room and do your homework!"*).
  - Plays immediately on the child's tablet over YouTube or games with a cheerful floating banner.
- **Child Talk-Back Reply**:
  - While the call banner is showing, the child can tap **`🎤 Talk Back`** right on the banner to record a voice reply (up to 10s) and send it straight back to **both Mom's and Dad's `CRayAdmin`** phones.
  - Her voice reply **plays automatically** on `CRayAdmin` with **🔊 Replay** and **🎤 Reply** buttons.

### 5. Time's Up Rewards: Math Quiz & PDF Class Review Sheets
When a child's daily time runs out, they can earn **one bonus extension per day (`5–30 min`)**:
- **Math Quiz Mode**: Generates kid-friendly arithmetic puzzles (e.g., `11 + 12 = ?`) with a built-in touch keypad.
- **Class Review Sheet (PDF) Mode**:
  - Upload your child's school **PDF review sheet** in `CRayAdmin` (rendered to an image) along with the hidden **Answer Key**.
  - On time-up, the tablet displays the review sheet (without answers) and a built-in touch keyboard (QWERTY / MCQ / numbers).
  - **Smart Offline Answer Matcher**: Supports exact MCQs, numbers, fill-in-the-blank vocabulary with typo tolerance, built-in synonyms, parent alternatives (`happy / joyful`), short sentences with similar meaning, and **full Unicode / Myanmar text**.
  - **Learn & Reward**: As long as every question is attempted, if any answers are missed the tablet displays the **correct answers for 8 seconds** so the child learns, then automatically grants the bonus time and unlocks.

### 6. App Rules, Study Exclusions & Multi-App Live Monitoring
- **4-Mode Per-Child App Rules** (synced with real installed apps on each child device):
  - **Block (Prohibited APKs)** — instantly blocks restricted apps.
  - **Per-App Daily Limits** (`15m–60m` per day for apps like YouTube or games).
  - **Free / Study Excluded Apps** — apps like **Microsoft Teams**, **WPS Office**, **Zoom**, or **Google Classroom** pause the screen-time & break counters so homework/online classes never consume play time (unless a game or YouTube is open in split-screen).
  - **Normal** — counts toward the shared daily pool.
- **Live Running Apps & Real-Time 5-Second Usage Reporting**:
  - `CRayAdmin → Devices` shows **all currently running apps** on each tablet in real time (e.g., `YouTube + Roblox` in split-screen or Picture-in-Picture).
  - Usage time counts exact wall-clock seconds, reports every **5 seconds**, displays live seconds (`12m 35s`), and buffers unsent seconds offline if a parent phone sleeps so zero usage time is ever lost.
- **Immediate Parent Controls**: Top-bar **🔄 Refresh**, **LOCK ALL NOW / UNLOCK ALL**, per-child/per-device Lock/Unlock, **Extend Time (`1–30 min`)**, Remove Device, Weekly 7-Day Charts & Top Apps Today, and Camera-Covered Tamper Alerts.

### 7. Full Unicode & Myanmar Unicode Support
- Bundles open-source **Noto Sans Myanmar (Regular & Bold)** across both `CRayAdmin` (Jetpack Compose typography) and `CRayChild` (overlay `TextView`s with generous line spacing) so **Myanmar Unicode** and other scripts render cleanly even on Honor/Xiaomi devices with custom or Zawgyi system themes.
- Full UTF-8 byte-length handling across Wi-Fi LAN Sync, Cloud Sync, and Review Sheet answer matching.

### 8. Flexible Sync: Multi-Admin Home Wi-Fi Mode & Cloud Sync
- **Zero-Config Multi-Admin Home Wi-Fi Only Mode** *(Works completely offline / no external servers)*:
  - **Both Mom's and Dad's phones (or 3+ Admin devices)** can control all children's tablets simultaneously using the same Family Code.
  - Child tablets auto-discover **every active `CRayAdmin`** on Wi-Fi and report heartbeats, live running apps, usage seconds, and voice replies to all of them at once.
  - `CRayAdmin` phones automatically discover each other (`CRayAdmin` ↔ `CRayAdmin`) and sync rules, locks, voice replies, and usage totals peer-to-peer (plus a top-bar **🔄 Refresh** button).
- **Cloud Sync (Wi-Fi + 4G/5G Mobile Data)**:
  - Supports **Firebase Realtime Database URL**, **Cloudflare Worker KV** (template included in `cloudflare-worker/`), or **Firebase Cloud Firestore** (`google-services.json`).

---

## Project Structure

```text
CRayChildCare/
├── shared/            # Models, LAN/Cloud sync engines, ML Kit + TFLite face matcher, mocking UI, sounds, Unicode fonts, AnswerMatcher
├── child-app/         # CRayChild daemon APK (com.cray.childcare.child)
├── admin-app/         # CRayAdmin parent control APK (com.cray.childcare.admin)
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

This project is open source and licensed under the **[MIT License](LICENSE)**.  
Bundled **Noto Sans Myanmar** fonts are licensed under the **SIL Open Font License 1.1**.
