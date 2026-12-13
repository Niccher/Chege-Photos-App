# Chege Photos Android App

[![Status](https://img.shields.io/badge/Status-Work_in_Progress-orange.svg)](CONTRIBUTING.md)
[![License](https://img.shields.io/badge/License-MIT-blue.svg)](LICENSE)
[![Android](https://img.shields.io/badge/Android-API_29--36-3DDC84.svg)](app/build.gradle.kts)
[![Kotlin](https://img.shields.io/badge/Kotlin-Jetpack_Compose-7F52FF.svg)](app/build.gradle.kts)
[![Backend](https://img.shields.io/badge/Backend-Chege--Photos--Platform-blue.svg)](https://github.com/Niccher/Chege-Photos-Platform)

> **Status: Active Work in Progress (WIP)** — Started as a personal **hobby project** sized for **families and small groups (~1–20 users)**, Chege Photos is engineered with offline-first Room caching, SHA-256 deduplicated WorkManager sync, and HTTP 206 streaming so it **scales seamlessly as your self-hosted backend grows**. Fellow Android/Kotlin developers and contributors are warmly welcome — see [CONTRIBUTING.md](CONTRIBUTING.md)!

**Chege Photos App** is the native Android companion client (Android 10+ / API 29–36) for [Chege-Photos-Platform](https://github.com/Niccher/Chege-Photos-Platform), delivering private mobile photo/video backup, multimodal AI search, face clustering, and a biometric Private Vault without third-party clouds.

> **Security-First Build Policy:** Prebuilt APKs are intentionally **not** distributed. Always **`git clone`** this repository (or download a tagged source `.zip` from GitHub Releases) and **build locally in Android Studio** so you can inspect the code, sign with your own keystore, and avoid third-party binary tampering.

**If you only need to build and connect the app, this page is enough.**  
Software engineers & contributors: see [docs/README.md](docs/README.md) and [AGENTS.md](AGENTS.md).

---

## Key Capabilities & Feature Matrix

| Capability | How It Works | Status |
| :--- | :--- | :---: |
| **Deduplicated Auto-Backup** | `WorkManager` hashes local media (`SHA-256`) and checks `POST /api/v1/photos/exists-by-hash` before uploading | Implemented |
| **Offline-First AI Metadata** | Room v7 caches photo metadata, Florence-2 captions (`ai_caption`), OCR text (`ocr_text`), and Whisper video transcripts | Implemented |
| **Multimodal AI Search** | Unified search across SigLIP 768-d visual embeddings, dense captions, OCR text, and spoken video dialogue | Implemented |
| **People & Face Clustering** | Tenant-isolated InsightFace people albums served through the WebApp REST gateway | Implemented |
| **Biometric Private Vault** | AndroidX Biometric / PIN-protected vault with HTTP 206 Range video streaming | Implemented |
| **Multi-App Dev Quick Presets** | Built-in `ApiClient.LOCAL_DEV_PRESETS` + QR code server pairing for instant switching between dev slots & production | Implemented |

---

## High-Level Two-Repo Architecture

```mermaid
flowchart LR
    subgraph Android["Chege-Photos-App (Native Android Client)"]
        UI["Compose Material 3 UI\nFeed · Albums · People · Search · Vault"]
        Room["Room SQLite (v7 + Exported Schemas)\nCachedPhoto · OfflineActions · LocalSyncRecord"]
        Sync["WorkManager\n15-Min SHA-256 Deduplicated Upload"]
        Net["Retrofit + OkHttp + Coil\nBearer Auth (/api/v1/*) · HTTP 206 Range"]
        UI <--> Room
        Sync --> Net
        UI --> Net
    end

    subgraph Platform["Chege-Photos-Platform (Backend Monorepo)"]
        Caddy["Caddy 2 Gateway\n(:80/:443 or Local Dev Slot :11080/:11443)"]
        Web["CodeIgniter 4 WebApp\nPHP 8.4 FPM + Mobile REST Gateway"]
        Engines["MinIO S3 · MySQL 8.4\nRedis 7 · Qdrant · FastAPI ML"]
        Caddy <--> Web
        Web <--> Engines
    end

    Net -- "HTTPS / REST /api/v1/*" --> Caddy
```

> **Strict Boundary:** This mobile client talks **exclusively** to [Chege-Photos-Platform](https://github.com/Niccher/Chege-Photos-Platform) through Caddy (`/api/v1/*`). It has **zero** direct connections to FastAPI ML, MySQL, Redis, Qdrant, or MinIO. All media streams and AI search results are strictly scoped to the signed-in user's Bearer token.

---

## Tech Stack Summary

| Layer | Technology | Role |
| :--- | :--- | :--- |
| **Language & UI** | Kotlin, Jetpack Compose (Material 3) | Timeline feed, Albums, People, Multimodal Search, Photo Info Sheet, Private Vault |
| **Local Persistence** | AndroidX Room (v7, KSP, `app/schemas/`) | Offline cache for photos, AI captions/OCR, Whisper transcripts, and pending actions |
| **Background Sync** | AndroidX WorkManager | 15-minute auto-backup & manual upload with SHA-256 hash deduplication |
| **Networking & Media** | Retrofit, OkHttp, Coil, CameraX, ML Kit | Authenticated `/api/v1/*` REST calls, image caching, QR pairing, HTTP 206 video playback |
| **Security** | AndroidX Biometric + Encrypted Preferences | Local Private Vault lock and Bearer token session management |
| **SDK Targets** | `minSdk = 29`, `targetSdk = 36`, `compileSdk = 36` | Modern Android 10–16 permissions, scoped storage, and edge-to-edge UI |

---

## Prerequisites

- **Android Studio** Ladybug+ with **JDK 17 or 21**
- **Android SDK** API 29–36 (`$ANDROID_HOME`)
- **Android Device or Emulator** running Android 10+ (API 29+)
- A running [Chege-Photos-Platform](https://github.com/Niccher/Chege-Photos-Platform) instance

---

## Quick Start & Local Multi-App Dev (`1<SLOT>xxx`)

### 1. Clone & Build Locally

```bash
git clone https://github.com/Niccher/Chege-Photos-App.git chege-photos-app
cd chege-photos-app

# Build debug APK
./gradlew assembleDebug

# Install onto a connected device or running emulator
./gradlew installDebug
```

Open the cloned directory in **Android Studio** to auto-generate `local.properties` (never committed) and run directly on your device or emulator.

### 2. Connect to Your Backend (Quick Presets or QR Pairing)

Open **Server Settings** inside the app and pick a built-in preset from `ApiClient.LOCAL_DEV_PRESETS`, or scan the pairing QR code from the Web Dashboard:

| Deployment Mode | Emulator URL | LAN / Local HTTPS URL | Backend Script |
| :--- | :--- | :--- | :--- |
| **Local Multi-App Dev (Slot 1 — `11xxx`)** | `http://10.0.2.2:11080/` | `https://chegephotos.local:11443/` or `http://<LAN_IP>:11080/` | `scripts/deploy-local.sh` |
| **Standalone / Production (Standard Ports)** | `http://10.0.2.2/` | `https://chegephotos.local/` or `http://<LAN_IP>/` | `scripts/deploy.sh` |

### What "Running" Looks Like

| Screen / Flow | How to Verify | Expected Behavior |
| :--- | :--- | :--- |
| **Server Pairing & Sign-In** | Select preset or scan WebApp QR | Saves gateway URL and authenticates Bearer session |
| **Timeline Feed** | Launch main tab | Loads cached Room photos instantly, then syncs deltas from `/api/v1/` |
| **Auto-Backup** | Enable backup in Settings | WorkManager hashes photos (`SHA-256`) and skips already-uploaded items |
| **Multimodal Search** | Search tab | Returns results matched by visual similarity, captions, OCR, or speech |
| **Private Vault** | Vault tab | Prompts Biometric/PIN unlock before streaming protected media |

---

## Configuration Reference

| Setting | Where Configured | Purpose |
| :--- | :--- | :--- |
| **Server Base URL** | In-app Server Settings / QR scan | Points Retrofit/OkHttp to standalone (`80`/`443`) or local slot (`11080`/`11443`) |
| **Auto-Backup Constraints** | In-app Backup Settings | Controls Wi-Fi-only / charging constraints for WorkManager sync |
| **Private Vault Lock** | In-app Security Settings | Enables BiometricPrompt / device credential lock |
| **`VERSION`** | Root `VERSION` file | Canonical semantic version read automatically by `app/build.gradle.kts` |

Full user configuration guide: [docs/user/setup-and-run.md](docs/user/setup-and-run.md).

---

## Verification & Testing Commands

Run these checks locally before committing or opening a pull request:

```bash
# Run Android Lint + JVM unit tests
./gradlew lintDebug testDebugUnitTest

# Build debug APK (also verifies KSP + Room schema export to app/schemas/)
./gradlew assembleDebug

# Lint docs & validate strict MkDocs build
python3 scripts/lint-docs.py
mkdocs build --strict
```

---

## Troubleshooting Quick Reference

| Symptom | Likely Cause | Fix |
| :--- | :--- | :--- |
| Emulator cannot reach backend | Using `localhost` instead of host loopback | Use `http://10.0.2.2:11080/` (Slot 1) or `http://10.0.2.2/` (standard) |
| Duplicate upload check fails | Backend outdated or token expired | Re-authenticate in Server Settings and confirm `/api/v1/photos/exists-by-hash` |
| Local build fails on JDK version | Wrong Gradle JDK in Android Studio | Set Gradle JDK to JDK 17 or 21 in Android Studio Settings (never hardcode in `gradle.properties`) |

---

## Project Layout & Documentation Map

```text
Chege_Photos_App/
├── app/
│   ├── build.gradle.kts      # Kotlin/Compose/KSP config + Room schema export
│   ├── schemas/              # Exported Room JSON schemas for safe DB migrations
│   └── src/main/             # Compose UI, ViewModels, Room DB, WorkManager, Retrofit
├── docs/                     # Architecture, ADRs, user setup, engineering guides
├── scripts/lint-docs.py      # Automated documentation linter
├── VERSION                   # Canonical SemVer version
└── AGENTS.md                 # Ground-truth boundaries & commands for AI coding agents
```

| Audience | Document |
| :--- | :--- |
| **Engineers (Start Here)** | [docs/README.md](docs/README.md) · [AGENTS.md](AGENTS.md) |
| **Mobile Architecture** | [docs/architecture/overview.md](docs/architecture/overview.md) |
| **Setup & Pairing** | [docs/user/setup-and-run.md](docs/user/setup-and-run.md) |
| **Paired Backend Repo** | [Chege-Photos-Platform](https://github.com/Niccher/Chege-Photos-Platform) |
| **Governance & Releases** | [CONTRIBUTING.md](CONTRIBUTING.md) · [CODE_OF_CONDUCT.md](CODE_OF_CONDUCT.md) · [SECURITY.md](SECURITY.md) · [CHANGELOG.md](CHANGELOG.md) |

---

## Roadmap, Contributing & License

- **Focus Areas:** Automated Room migration tests using exported `app/schemas/`, expanded Compose UI/ViewModel unit tests, and GitHub Actions Gradle CI.
- **Contributing:** Fork the repo, create a feature branch, run `./gradlew lintDebug testDebugUnitTest`, and open a pull request — see [CONTRIBUTING.md](CONTRIBUTING.md).
- **License:** Released under the [MIT License](LICENSE).
