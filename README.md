# StateSave

**Ctrl+Z for real-world tasks.** Pause any unfinished physical task with **1–3 photos + voice or typed note**, verify what is actually done vs. contradicted using **on-device visual bounding boxes**, save clean structured JSON to the cloud, and resume hours or days later with **Before → After** checkpoints, grounded Q&A, and **offline** spoken guidance.

Built as a native Android app (Kotlin, Jetpack Compose Material 3, Light + Dark Mode) for **Gemini 4 Sprints — Hyderabad Edition** (28–29 Dec 2026).

---

## Download APK (Android 7.0+)

> **[Download StateSave-v1.0.0.apk](https://github.com/karthikSuthari/StateSave/raw/main/releases/StateSave-v1.0.0.apk)** · Signed Release APK (`v1.0.0`, ~20 MB, `arm64-v8a` / `armeabi-v7a` / `x86` / `x86_64`)

Works **independently on any Android phone over mobile data or Wi-Fi** — no laptop, no sign-up screen, no USB cable required.

---

## Quick Start: Get a Free Gemini API Key & Start Using StateSave

StateSave never embeds a developer API key inside the APK. Instead, each user adds **their own free Gemini API key** from Google AI Studio. It is encrypted on your phone with **Android Keystore (`AES-256-GCM`)** and never uploaded to Firestore or any relay server.

### Step 1 — Install the App
1. Download [`StateSave-v1.0.0.apk`](https://github.com/karthikSuthari/StateSave/raw/main/releases/StateSave-v1.0.0.apk) on your Android phone.
2. Tap the downloaded APK and allow **Install unknown apps** if Android prompts you.
3. Open **StateSave**. Anonymous sign-in runs automatically in the background (no login form).

### Step 2 — Get Your Free Gemini API Key (30 Seconds)
1. In StateSave, tap the **banner at the top of the Dashboard** (or tap the **⚙️ Settings** icon in the top-right bar).
2. Under **How to get your free key**, tap **Open Google AI Studio** — this opens [`aistudio.google.com/apikey`](https://aistudio.google.com/apikey).
3. Sign in with your Google account.
4. Tap **Create API key**, select or create a free-tier project (no credit card required), and **Copy** the generated key (starts with `AIza...`).

### Step 3 — Paste It Into StateSave
1. Switch back to **StateSave**.
2. Paste your key into **Paste Gemini API Key** and tap **Save Key**.
   - The key is encrypted on-device and shown masked (for example, `AIza••••9x2Q`).
   - You can **Replace** or **Remove** it anytime inside **⚙️ Settings**.
3. *(Optional)* Under **Free-Tier Fallback Models**, keep multiple models checked (or reorder them with **↑**). If one model hits a rate limit (`429`), overload (`503`), unavailable error (`404`), or timeout, StateSave **automatically switches to the next model**:
   1. `gemini-3.5-flash-lite` *(fastest default)*
   2. `gemini-3.8-flash`
   3. `gemini-4-hydrogen`
   4. `gemini-helium`
   *(Paid models such as `carbon`, `neon`, and `argon` are excluded by default.)*
4. Tap **Done**, then tap **New Capture** to pause your first task!

> **Troubleshooting:**
> - **Invalid / rejected key (`401`/`403`):** Open **⚙️ Settings**, verify the copied key has no extra spaces, and tap **Save Key**.
> - **Offline voice (`Listen` button):** If Hindi, Telugu, or English offline speech isn't installed on your phone, tap **Install Voice** inside the Resume screen to open Android's TTS voice installer.
> - **Optional Relay URL:** Leaving no personal key saved falls back to the **Relay Server URL** field in **⚙️ Settings** (defaults to `https://statesave-relay.248r1a05aq-karthik.workers.dev/`, a Cloudflare Worker relay that requires its server-side `GEMINI_API_KEY` secret to be configured by the operator).

---

## Key Features

- **Direct On-Device AI (BYOK) + Multi-Model Fallback:** Calls the Gemini Interactions API (`v1/interactions`) directly over HTTPS using your Android Keystore-encrypted key, with automatic failover across 4 free-tier models (`40s` per-model timeout).
- **Grouped `Dashboard` & Checkpoint Timeline:** Collapses `v1 → v2 → v3` under one task card (`N checkpoints`), with search, `All / Needs Check` filters, and a horizontal checkpoint timeline inside **Resume**.
- **Async `Quick Pause` (`WorkManager`):** Snap 1–3 photos + record/type a note → tap **Quick Pause** → lock your phone immediately. Background analysis saves an **Unreviewed** draft card and notification deep-link when ready.
- **Multi-Photo Capture (1–3 Shots) & `box_2d` Visual Highlights:** Combine wide + close-up angles to cut down blind spots. Gemini highlights key evidence (**teal**), remaining work (**amber**), and contradictions (**red**) directly on the photo via Compose `Canvas` with a **Boxes ON/OFF** toggle.
- **Voice or Typed Context (`EN | HI | TE`):** Record up to 15s `.m4a`, type up to 1,000 characters, or combine both.
- **Honest Disagreement Detection:** Separates observed `image` facts, user-reported `audio` / typed `user` facts, `nextSteps`, and `unknowns`. If your voice says *"pasta is boiled"* but the photo shows a sealed packet and empty pot, StateSave flags it in **unknowns** + a red bounding box instead of inventing progress.
- **Checkpoint Diff (`Update State`) & Auto-Sync Checklist:** Side-by-side **Before | After** local thumbnails, debounced 2.5s checklist auto-sync + manual **Save (N)**, **5-second Undo** snackbars (delete, dismiss unknown, auto-promote), **Remind me: `1h | 3h | Tomorrow`**, and **Share** (`Intent.ACTION_SEND`).
- **Grounded Follow-up Q&A:** Ask typed or voice questions inside **Resume** answered strictly from saved snapshot facts with `Grounded` / `Not confirmed` badges, citations, and offline **Read aloud**.
- **Light & Dark Mode:** Follows Android's system theme automatically with Material 3 edge-to-edge system bars and WCAG AA contrast across both palettes.
- **1-Tap Entry:** Static App Shortcut (`Quick Pause`) and Quick Settings Tile (`StateSave`).

---

## Architecture

```mermaid
flowchart TD
    Entry["App Shortcut / Quick Settings Tile / Launcher"] --> App["Android App (:app, Compose M3 Light & Dark)"]
    App --> KeyStore["LocalKeyStore (Android Keystore AES-256-GCM)"]
    App --> Local["LocalSnapshotStore (photos, box_2d highlights, ticks, lineage)"]
    App --> WM["WorkManager (QuickPauseWorker + ResumeReminderWorker)"]
    App --> TTS["Android TextToSpeech (offline EN / HI / TE)"]
    App --> FB["Firebase Anonymous Auth + Cloud Firestore (JSON only)"]
    App -- "User's own key (default BYOK)" --> Gemini["Gemini Interactions API v1 (4 free-tier models fallback)"]
    WM -- "User's own key (default BYOK)" --> Gemini
    App -. "No local key (optional relay)" .-> Worker["Cloudflare Worker (worker/, HTTPS)"]
    Worker --> Gemini
```

### Privacy & Data Boundaries

| Data | Where It Lives |
| --- | --- |
| Your Gemini API key | **On-device only** (encrypted with Android Keystore AES-256-GCM in `MODE_PRIVATE` prefs) |
| Photos & `box_2d` visual highlights | **On-device only** (`filesDir/thumbs/`) — never uploaded to Firestore or Cloud Storage |
| Reviewed snapshot JSON (`title`, `summary`, `completed`, `inProgress`, `materials`, `nextSteps`, `unknowns`) | Your isolated Firestore path: `users/{uid}/snapshots/{snapshotId}` (enforced by [`firebase/firestore.rules`](firebase/firestore.rules)) |
| Media sent during analysis | Sent transiently with `store: false` to Gemini for that single request |

> **Free-tier Gemini notice:** On Google's free Gemini API tier, inputs may be used to improve products. Avoid capturing sensitive documents, faces, or private client work unless you switch to a paid billing-enabled Gemini API key.

---

## Repository Structure

```text
StateSave/
├── app/                          # Native Android client (Compose M3, CameraX, WorkManager, Firebase)
│   └── src/main/kotlin/com/statesave/app/
│       ├── data/                 # LocalKeyStore, DirectGeminiClient, AnalyzeApi, SnapshotModels, LocalSnapshotStore
│       ├── media/                # CameraX resize/compression & AudioRecorderHelper
│       ├── ui/                   # Dashboard, Capture, Review, Resume screens + Light/Dark Theme
│       ├── voice/                # Offline locale-aware TextToSpeech controller
│       └── work/                 # QuickPauseWorker & ResumeReminderWorker
├── worker/                       # Standalone Cloudflare Worker HTTPS relay (optional fallback)
├── server/                       # Local Kotlin/Ktor 3-route relay (optional dev/LAN mode)
├── firebase/                     # Firestore security rules (users/{uid}/snapshots/{id})
├── fixtures/                     # Synthetic demo photo + audio fixture docs
└── releases/
    └── StateSave-v1.0.0.apk      # Signed release APK ready to download & install
```

---

## Build From Source (Optional)

**Prerequisites:** JDK 17, Android SDK (`compileSdk 37`, `targetSdk 36`, `minSdk 24`), your own Firebase project `google-services.json` placed at `app/google-services.json` (gitignored).

```powershell
# Run unit tests + build debug APK
.\gradlew.bat :server:test :app:testDebugUnitTest :app:assembleDebug

# Build signed release APK (requires gitignored keystore.properties + release keystore)
.\gradlew.bat :app:testDebugUnitTest :app:assembleRelease
```

### Optional Relay Backends
- **Cloudflare Worker (`worker/`):** Zero-cost HTTPS relay (`wrangler.jsonc`). Set `GEMINI_API_KEY` as an encrypted Worker secret — never inside `vars` or Git.
- **Local Kotlin/Ktor relay (`server/`):** Copy `.env.example` → `.env`, add `GEMINI_API_KEY`, and run `.\gradlew.bat :server:run`.

---

## Known Limitations
- **Free-tier Gemini rate limits & privacy:** Occasional `429`/`503`/timeout spikes are handled automatically via the 4-model fallback chain; free-tier inputs may be used to improve Google products.
- **Anonymous Auth:** Snapshots stay isolated per device install (`users/{uid}`). Cross-device sync via Google Sign-In account linking is not enabled yet.
- **Debug fixtures excluded from release:** The 3 synthetic sample fixtures live only in `app/src/debug/assets/fixtures/` so `StateSave-v1.0.0.apk` stays clean and small.

## License

Released under the [MIT License](LICENSE).
