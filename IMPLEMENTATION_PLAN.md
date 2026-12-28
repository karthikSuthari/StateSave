# StateSave — Implementation Plan

> Free-tier-first engineering plan for **Gemini 4 Sprints — Hyderabad Edition** (28–29 Dec 2026).
> Do **not** pre-build competition code prior to official kickoff unless event rules explicitly permit.

## Mode
- **Tier:** Free tier only (INR 0 target; no billing account linked).
- **Model:** Configurable via `GEMINI_MODEL` (default `gemini-4-hydrogen` Free Tier; currently `gemini-3.5-flash-lite` in local `.env` with user approval due to upstream `gemini-4-hydrogen` timeouts; synthetic media only).
- **Firebase Project:** `statesave-hyd-2026` (Spark plan — Anonymous Auth + Firestore).
- **Cloud Run:** Deferred until event credits or explicit billing approval (Phase 4).

---

## P0 Scope (Must Ship)
1. **Four Compose Material 3 Screens**
   - `Dashboard`: Recent snapshots, New Capture CTA, empty/error/loading states.
   - `Capture`: CameraX photo / gallery picker, ~10 s `MediaRecorder` audio record/stop + preview, Analyze trigger.
   - `Review`: Evidence-labeled draft (`completed`, `inProgress`, `materials`, `unknowns`, `nextSteps`), inline edits, Save to Firestore.
   - `Resume`: Summary, evidence labels, checklist, offline Android TTS `Listen` / `Stop` + text fallback.
2. **Auth & Persistence**
   - Firebase Anonymous Auth (`uid`).
   - Firestore path: `users/{uid}/snapshots/{snapshotId}` with restrictive `firebase/firestore.rules`.
   - Store reviewed structured JSON only (no raw media in cloud).
3. **Multimodal Gemini Analysis**
   - Single multimodal request (photo + short audio + language) to `gemini-4-hydrogen` returning validated JSON matching the Snapshot schema.
   - Separate observed image facts, user-reported voice facts, suggestions, and unknowns.
   - Disagreement between image and audio must populate `unknowns` instead of fabricating progress.
4. **On-Device Voice Output**
   - Android `TextToSpeech` selecting an installed offline voice (`!isNetworkConnectionRequired`).
   - Always display text equivalent; prompt clearly if offline voice is missing.

## P1 / P2 (Shipped in v3 vs. Deferred to Phase 4)
- **Shipped (Batch A–C + v3 Phases 1–3):**
  - Optional typed text note (`<=1000` chars) alongside/instead of voice; `EN | HI | TE` language toggle + locale-aware offline TTS matching + direct `Install Voice` settings button.
  - Grouped `Dashboard` (`TaskChain` collapsing `v1 → v2 → v3`), `Checkpoint Timeline`, `Search` + `All / Needs Check`, `Share` (`Intent.ACTION_SEND`), 5s `Undo` snackbars (delete, dismiss unknown, auto-promote checklist), crisp white-backed `Not confirmed` badge, runtime Relay Server URL settings dialog.
  - `Update State` checkpoint diff (`previousState`), side-by-side `Before | After` local thumbnails, debounced 2.5s checklist auto-sync + manual `Save (N)` promote.
  - Grounded follow-up Q&A (`POST /api/resume`, typed or 10s voice + citations + offline `Read aloud`).
  - Multi-photo capture (`1–3` shots, `1024px` JPEG) + local-only `box_2d` visual highlights (`AnnotatedPhoto` `Canvas` overlay + `Boxes ON/OFF` toggle; excluded from Firestore).
  - Async `WorkManager` `Quick Pause` (`QuickPauseStore` + `QuickPauseWorker`, exponential backoff, notification deep-link, `Quick Pause Drafts` card), `ResumeReminderWorker` (`1h | 3h | Tomorrow`), static App Shortcut (`com.statesave.app.QUICK_PAUSE`), and Quick Settings Tile (`QuickPauseTileService`).
- **Deferred (Phase 4 — approval / external setup gated):** Cloud Run HTTPS deploy (requires billing account), Google Sign-In account linking (`firebase/google-services.json` has `oauth_clients=0`), privacy-safe paid/on-device VLM tier, `Glance` home widget.
- **Out of scope:** RAG, autonomous agents, payments, collaboration, Cloud Storage raw media.

---

## API Contract (Implemented 3-Route Ktor Relay `:server`)
Snapshot CRUD runs **directly** from `:app` → Cloud Firestore (`users/{uid}/snapshots/{snapshotId}`) via Firebase Anonymous Auth and `firebase/firestore.rules`.

| Route | Purpose |
| --- | --- |
| `GET /api/health` | Public health and readiness (`status`, `model`, `configured`; no secrets). |
| `POST /api/analyze` | Auth + rate-limited multipart: `photo` (1–3 files, <=3 MB each / <=6 MB total), optional `audio` (<=2 MB), optional `note` (<=1000 chars), optional `previousState` (<=2000 chars), `language` → validated `SnapshotDraft` incl. up to 12 local-only `highlights` (`box_2d`). Never auto-saved. |
| `POST /api/resume` | Auth + rate-limited multipart: `snapshotContext` (<=2000 chars), optional `question` (<=400 chars), optional `audio` (<=2 MB), `language` → grounded `ResumeAnswer` (`answer`, `grounded`, `citations` <=5). |

---

## Snapshot JSON Schema (v1)
```json
{
  "title": "Sensor assembly",
  "summary": "Assembly underway; testing unconfirmed.",
  "completed": [
    {
      "task": "Board placed on bench",
      "source": "image",
      "evidence": "Board visible on work surface"
    }
  ],
  "inProgress": ["Connecting sensor (user-reported)"],
  "materials": ["Board", "Wires"],
  "nextSteps": ["Verify sensor connections against guide"],
  "unknowns": ["Whether the circuit has been tested"],
  "schemaVersion": 1,
  "model": "gemini-4-hydrogen"
}
```
Firestore document metadata: `createdAt`, `updatedAt`, `schemaVersion`, `model`, optional `language`, `userEdited`, `userNotes`.

---

## Verified Build Stack
- **Gradle / AGP / Kotlin:** Gradle `9.5.0`, AGP `9.3.0`, Kotlin `2.2.10`
- **SDK:** `compileSdk = 37` (required by `lifecycle-runtime-compose-android:2.11.0`), `targetSdk = 36`, `minSdk = 24`
- **Compose BOM:** `2026.02.01` · **CameraX:** `1.6.0` · **WorkManager:** `2.10.1` · **Retrofit:** `2.11.0` · **OkHttp:** `4.12.0`
- **Serialization / Server:** `kotlinx-serialization-json:1.8.1` · **Ktor:** `3.1.2`
- **Firebase BOM:** **`34.12.0`** *(avoid `35.2.0` with Kotlin `2.2.10` — `firebase-auth:25.0.0` ships Kotlin `2.4.0` metadata)*

---

## Milestone Checklist

### Pre-Sprint (27 Dec — Free Tier Prep)
- [x] `AGENTS.md`, `IMPLEMENTATION_PLAN.md`, `.gitignore` created
- [x] Local Git repository initialized (`main`); `google-services.json`, `.env`, `local.properties` verified ignored
- [x] `ANDROID_HOME` & `ANDROID_SDK_ROOT` configured
- [x] Free-tier Firebase project `statesave-hyd-2026` (Spark, no billing), Android app (`com.statesave.app`), `google-services.json`, Anonymous Auth, and Firestore `(default)` (`asia-south1`) with `firebase/firestore.rules` deployed
- [x] Synthetic demo photo + audio fixtures prepared (`fixtures/`)
- [x] Compose/CameraX/Firebase/Retrofit/OkHttp warmup APK built (`SprintWarmup`, 19.96 MB) — dependencies cached locally
- [x] Phone connected via wireless debugging (`LAVA LXX529`, Android 16, `192.168.137.18:41195`) + app smoke-tested end-to-end (Relay auth, Firestore save/reload, offline TTS `en-in-x-enc-local`)
- [x] `GEMINI_API_KEY` set locally and verified across all 3 synthetic fixtures (`gemini-4-hydrogen` hit upstream `503`/timeouts; `gemini-3.5-flash-lite` passed 3/3 in `4.5–4.8s` with env-only switch approved)

### Sprint Day (28 Dec — IST)
- [ ] **08:45–11:00:** Arrive, check in, keynote; confirm scoring, rules, and credits.
- [x] **11:00–11:30:** Scaffold Android app (`:app`) + 3-route Ktor relay (`:server`: `/api/health`, `/api/analyze`, `/api/resume`) + 4 screens inside `StateSave/`.
- [x] **11:30–13:00:** CameraX/audio/typed-note capture + multimodal Gemini JSON analysis (verified live on all 3 fixtures).
- [ ] **13:00–14:00:** Lunch, mentor feedback, trim scope if needed.
- [x] **14:00–15:15:** Firebase Anonymous Auth + Firestore + `Dashboard`/`Review`/`Resume` (verified live on `LAVA LXX529`, including force-close persistence).
- [x] **15:15–16:00:** Offline Android TTS (`en-in-x-enc-local`) verified live (`Listen` → `Speaking offline…` → `Stop`).
- [x] **v3 Phases 1–3 (28 Dec):** Grouped `TaskChain` `Dashboard` + `Checkpoint Timeline`, 5s `Undo` + 2.5s checklist auto-sync, runtime Relay URL dialog, `Install Voice` button, `1–3` multi-photo + local-only `box_2d` `AnnotatedPhoto` overlay, async `WorkManager` `Quick Pause` + `ResumeReminderWorker`, App Shortcut + Quick Settings Tile (unit-tested and verified live on `LAVA LXX529`).
- [ ] **16:00–16:45:** Optional real multi-photo CameraX/mic + Quick Settings tile pin + Airplane Mode check (Cloud Run stays deferred unless credits/billing approved).
- [ ] **16:45–17:30:** Mentor demo + prioritized fixes.
- [ ] **19:00–22:00:** Bug fixes, error states (`429`, offline, denied permission, invalid JSON), regression tests.

### Ship Day (29 Dec — IST)
- [ ] **09:00–13:00:** Regression across all 3 fixtures + APK rebuild.
- [ ] **14:00–16:00:** Record 90-second demo video + screenshots.
- [ ] **16:00–18:00:** README, architecture notes, limitations, repo cleanup.
- [ ] **18:00–20:00:** Submit early and verify receipt (official deadline: 11:59 PM IST).

---

## Test Plan
| Test | Pass Condition |
| --- | --- |
| Real capture | Camera & mic permissions granted; preview works; valid upload MIME/size. |
| AI grounding | Image facts vs reported voice claims separated; unsupported claims in `unknowns`. |
| Disagreement | `sample_3_pasta_contradiction` triggers uncertainty rather than invented completion. |
| Persistence | Force-close app, reopen, and reload saved snapshot from Firestore. |
| Voice | `Listen`/`Stop` work offline; zero cloud TTS requests; text fallback visible. |
| Auth isolation | User A cannot read, modify, or delete User B's snapshot. |
| Failure handling | Offline / permission denied / `429` / timeout / invalid JSON show retry or fallback. |
| Release/Debug APK | Installs and runs full loop on physical Android device. |
