# CRayChildCare — Smart Parental Control & Face-Recognition Screen Time Suite

**CRayChildCare** is a two-app native Android parental control system built with **Kotlin**, **Jetpack Compose**, **CameraX**, **Google ML Kit**, **TensorFlow Lite**, and **Firebase Firestore**.

It consists of:
1. **`CRayChild` (`child-app`)** — A stealth background daemon APK installed on your children's tablets and shared parent phones (no launcher icon once hidden).
2. **`CRayAdmin` (`admin-app`)** — The parent control center APK installed on your phone to enroll children, control screen time, manage app rules, customize lock screens, and monitor activity in real time.

---

## Key Features

### Face Recognition & Per-Device Modes
- **Shared Parent Phone Mode (`Face Recognition: ON`)**: Periodically checks the front camera on-device to distinguish your child from adults — counts screen time and locks **only** when your child is using the phone.
- **Dedicated Child Tablet Mode (`Face Recognition: OFF`)**: Assign a tablet directly to a child with zero camera usage (saves battery, no Camera permission needed) while still syncing into the exact same **shared daily screen-time pool** across all phones and tablets.
- **Admin-Only Enrollment**: All child profiles and 5-angle face enrollments are managed exclusively in `CRayAdmin` and synced automatically to all child devices (face photos never leave your devices; only numeric embeddings sync).
- **TensorFlow Lite Ready**: Supports dropping a `mobilefacenet.tflite` (112×112 RGB → 192-D) model into `shared/src/main/assets/`, with a built-in 192-D aligned HOG + luminance + 28-landmark matcher out of the box.

### Funny Animated Mocking-Face Lock Screen & Wallpapers
- **4 Animated Cartoon Mocking Faces**:
  - 😜 **Cheeky Tongue** (flapping *"nyah-nyah!"* teasing hands, cross-eyed pupils, wagging glossy tongue, squash-and-stretch bounce)
  - 🤪 **Silly Wink**
  - 🤡 **Giggling Clown**
  - 🦉 **Sleepy Bedtime Owl**
- **4 Signature Funny Cartoon Sounds**: Synthesized in real time (zero external MP3s) — *"Nyah-nyah"* + raspberry + BOING, slide-whistle + double BOING, clown horn *"HONK-HONK!"* + giggle, and sleepy owl yawn + hoot. Tapping the face on the lock screen triggers an extra BOING + sound!
- **5 Selectable Lock-Screen Wallpapers** (Default: **🐣 Pink Chicks** — soft pastel pink background with animated hopping small cute yellow baby chickens; plus *☁️ Sky Clouds*, *✨ Mint Stars*, *🍬 Candy Sunset*, and *🌙 Night Galaxy*).
- **Live Lock Screen Text from `CRayAdmin`**: Send or update custom messages (or quick presets like *"Dinner time! 🍽️"* or *"Finish your homework first! 📚"*) and see them update **live** on an already-locked screen!

### Screen Time, App Rules & Safety
- **Shared Daily Time Pool** across all linked phones and tablets, plus **Bedtime Schedules**.
- **15-Minute Countdown Warning Banner** (configurable 5–30 min in Admin), plus gentle 5-min and 1-min reminders before lockdown.
- **Immediate Controls in `CRayAdmin`**:
  - Top bar **🔒 LOCK ALL NOW / 🔓 UNLOCK ALL** buttons (one tap for every device)
  - Per-child & per-device **Lock / Unlock**
  - **Extend Time (1 – 30 min)** slider & quick buttons (`+1m`, `+5m`, `+10m`, `+15m`, `+20m`, `+30m`)
- **4-Mode App Rules (Per Child)**:
  - **Block (Prohibited APKs)** — automatically synced with the real list of apps installed on each child device + popular presets + custom package names.
  - **Per-App Daily Time Limits** (`15m / 20m / 30m / 45m / 60m` per day for specific apps like YouTube or Roblox).
  - **Always-Allowed / Emergency Whitelist** — keeps Emergency Dialer and chosen study apps accessible even when locked.
  - **Normal** — counts toward the shared daily pool.
- **Stealth Daemon & Anti-Tamper**:
  - One-tap **Start Daemon & Hide App Icon** on `CRayChild` (with remote **Hide Icon / Show Icon** toggle in `CRayAdmin → Devices`).
  - **Accessibility Guard** (anti-bypass & instant app blocking), **Device Admin** (anti-uninstall), **Boot Auto-Start**, and **Camera-Covered Tamper Alerts** to `CRayAdmin`.
- **Weekly 7-Day Screen Time Charts & Top Apps Report** in `CRayAdmin → Activity`.

---

## Project Structure

```text
CRayChildCare/
├── shared/        # Shared models, Firebase/local sync, ML Kit + TFLite face engine, mocking UI & sound
├── child-app/     # CRayChild stealth daemon APK (com.cray.childcare.child)
└── admin-app/     # CRayAdmin parent control APK (com.cray.childcare.admin)
```

---

## Setup & Build

### 1. Enable Firebase Cloud Sync (Recommended for Multi-Device Control)
Both apps work offline in **Local Mode** out of the box. To sync across your parent phone, tablets, and shared phones over Wi-Fi or mobile data:
1. Create a free Firebase project at [Firebase Console](https://console.firebase.google.com/) and enable **Cloud Firestore**.
2. Register both Android apps in Firebase Project Settings:
   - `com.cray.childcare.child` → save `google-services.json` to `child-app/google-services.json`
   - `com.cray.childcare.admin` → save `google-services.json` to `admin-app/google-services.json`
3. Rebuild the APKs (Gradle automatically detects `google-services.json`).

### 2. Build Debug or Signed Release APKs
```powershell
# Debug APKs
.\gradlew.bat :child-app:assembleDebug :admin-app:assembleDebug

# Signed Release APKs (requires keystore.properties)
.\gradlew.bat :child-app:assembleRelease :admin-app:assembleRelease
```

### 3. Configure Release Signing (Optional for Local Builds)
Create `keystore.properties` in the project root (ignored by Git):
```properties
storeFile=../keystore/cray-release.jks
storePassword=YOUR_STORE_PASSWORD
keyAlias=craychildcare
keyPassword=YOUR_KEY_PASSWORD
```
