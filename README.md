# StateSave

**Ctrl+Z for real-world tasks.** Pause any unfinished physical task with **1–3 photos + voice or typed note**, verify what is actually done vs. contradicted using **on-device visual bounding boxes**, save clean structured JSON to the cloud, and resume hours or days later with **Before → After** checkpoints, grounded Q&A, and **offline** spoken guidance.

Built as a native Android app (Kotlin, Jetpack Compose Material 3, Light + Dark Mode) for **Gemini 4 Sprints — Hyderabad Edition** (28–29 Dec 2026).

---

## Live Deployment & Download (No Laptop, No API Key Required)

- **Live Cloud Run Service (Sprint Credits — `gdp-event-ivydzz`):** **https://statesave-relay-754416203942.asia-south1.run.app**
  - Open in any browser for live health status, architecture summary, API reference, and judge test instructions.
  - Health endpoint: [`/api/health`](https://statesave-relay-754416203942.asia-south1.run.app/api/health)
- **Download Signed Android APK (Android 7.0+):** **[StateSave-v1.0.0.apk](https://github.com/karthikSuthari/StateSave/raw/main/releases/StateSave-v1.0.0.apk)** (~20 MB, `arm64-v8a` / `armeabi-v7a` / `x86` / `x86_64`)

Works **out of the box** on any Android phone over mobile data or Wi-Fi against the live Cloud Run backend — **no laptop, no login screen, no API key required.** *(Optional: power users can also paste their own free Gemini API key in **⚙️ Settings** to run directly on-device.)*

---

## Quick Start (Judges & Users)

### Option 1 — Instant Use (Default Cloud Run Backend)
1. Download and install [`StateSave-v1.0.0.apk`](https://github.com/karthikSuthari/StateSave/raw/main/releases/StateSave-v1.0.0.apk) (allow **Install unknown apps** if prompted).
2. Open **StateSave** — Anonymous Auth signs in automatically in the background (no login form).
3. Tap **New Capture**, snap 1–3 photos, add a voice or typed claim (try a contradicting claim like *"the cable is unplugged"* or *"the container is open"*), and review the red `box_2d` callout box and `unknowns` list.
4. Save to Firestore, try **Update State** for **Before → After** checkpoints, ask a follow-up question under **Ask About This Task**, and tap **Listen** for offline on-device TTS.

### Option 2 — Optional: Bring Your Own Free Gemini API Key (On-Device BYOK)
StateSave never embeds a developer API key inside the APK. If you want to bypass the relay and call Gemini directly from your phone (encrypted with **Android Keystore `AES-256-GCM`**):
1. Tap the **banner at the top of the Dashboard** (or the **⚙️ Settings** icon).
2. Tap **Open Google AI Studio** (`aistudio.google.com/apikey`), sign in, click **Create API key**, and copy the key (`AIza...`).
3. Paste it into **Paste Gemini API Key** and tap **Save Key**.
4. *(Optional)* Toggle or reorder **Free-Tier Fallback Models** (`↑`). If one model hits `429`, `503`, `404`, or timeout, StateSave automatically switches to the next:
   1. `gemini-3.5-flash-lite` *(fastest default)*
   2. `gemini-3.8-flash`
   3. `gemini-4-hydrogen`
   4. `gemini-helium`
   *(Paid models `carbon`, `neon`, and `argon` are excluded by default.)*

> **Troubleshooting:**
> - **Offline voice (`Listen` button):** If Hindi, Telugu, or English offline speech isn't installed on your phone, tap **Install Voice** inside the Resume screen to open Android's TTS voice installer.
> - **Invalid personal key (`401`/`403`):** Open **⚙️ Settings**, remove or replace your key (removing it returns immediately to the Cloud Run backend).

---

## Why StateSave? (vs. ChatGPT, Gemini, Claude, Notepad & Todo Apps)

General AI chats are built for **prompting conversations**. Notepad and Todo apps are built for **typing what you *think* you finished**. Neither is built for a 3-second real-world interruption where you return hours later to a half-built circuit, shelf, or meal:

| Capability | ChatGPT / Gemini / Claude Chat | Notepad / Todo App | **StateSave** |
| --- | --- | --- | --- |
| **Capture friction** | Open → new chat → upload → write prompt → wait | Manually type every step | **1-tap tile/shortcut → snap 1–3 photos + voice → lock phone** (`WorkManager` Quick Pause) |
| **Contradiction honesty** | Often agrees with your text unless prompted carefully | Blindly stores what you type | **Strict schema** separating `image` vs. `audio` vs. `user` vs. `unknowns`; contradictions go to `unknowns`, never `completed` |
| **Visual proof** | Long text reply | Plain bullets | **On-device `box_2d` callout boxes** (red contradiction, amber remaining, teal evidence) |
| **Progress over time** | Buried in chat scrollback | Flat checklist | **Grouped `v1 → v2 → v3` checkpoints** + side-by-side **Before → After** thumbnails + diff summary |
| **Hands-free offline resume** | Needs internet + reading | Reading only | **Offline on-device TTS (`EN / HI / TE`)** + grounded Q&A with citations |
| **Photo privacy** | Raw photos stored in chat history | Raw photos synced to cloud | **Photos & boxes stay strictly on-device**; Firestore stores reviewed JSON only |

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
    App -- "Default (zero key needed)" --> CloudRun["Cloud Run Relay (server/, Kotlin/Ktor, asia-south1)"]
    WM -- "Default (zero key needed)" --> CloudRun
    CloudRun --> Gemini["Gemini Interactions API v1 (4 free-tier models fallback)"]
    App -. "Optional BYOK key" .-> Gemini
    App -. "Optional alt relay" .-> Worker["Cloudflare Worker (worker/, HTTPS)"]
    Worker -.-> Gemini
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
├── worker/                       # Optional Cloudflare Worker HTTPS relay
├── server/                       # Cloud Run Kotlin/Ktor relay (Dockerfile, landing page, 4-model fallback)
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

### Relay Backends
- **Google Cloud Run (`server/`, default production):** Deployed on `gdp-event-ivydzz` (`asia-south1`) at `https://statesave-relay-754416203942.asia-south1.run.app`. Containerized via `server/Dockerfile` after `.\gradlew.bat :server:installDist`.
- **Cloudflare Worker (`worker/`, optional free-tier alt):** Zero-cost HTTPS relay (`wrangler.jsonc`). Set `GEMINI_API_KEY` as an encrypted Worker secret — never inside `vars` or Git.
- **Local Kotlin/Ktor (`server/`, dev):** Copy `.env.example` → `.env`, add `GEMINI_API_KEY`, and run `.\gradlew.bat :server:run`.

---

## Known Limitations
- **Free-tier Gemini rate limits & privacy:** Occasional `429`/`503`/timeout spikes are handled automatically via the 4-model fallback chain; free-tier inputs may be used to improve Google products.
- **Anonymous Auth:** Snapshots stay isolated per device install (`users/{uid}`). Cross-device sync via Google Sign-In account linking is not enabled yet.
- **Debug fixtures excluded from release:** The 3 synthetic sample fixtures live only in `app/src/debug/assets/fixtures/` so `StateSave-v1.0.0.apk` stays clean and small.

## License

Released under the [MIT License](LICENSE).
