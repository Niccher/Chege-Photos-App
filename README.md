# Chege Photos Android App

> **Status: Active Work in Progress (WIP)** — Started as a personal **hobby project**, Chege Photos is engineered with offline-first Room caching, SHA-256 deduplicated WorkManager sync, and HTTP 206 streaming so it can **scale smoothly alongside large multi-terabyte backend libraries**. Fellow Android/Kotlin developers and contributors are warmly welcome — see [CONTRIBUTING.md](CONTRIBUTING.md)!

**Chege Photos App** is the native Android companion client (Android 10+ / API 29–36) for [Chege-Photos-Platform](https://github.com/Niccher/Chege-Photos-Platform), giving you fast mobile backup, multimodal AI search, face clustering, and a biometric Private Vault without third-party clouds.

> **If you only need to build and connect the app, this page is enough.**  
> Software engineers & contributors: see [docs/README.md](docs/README.md) and [CONTRIBUTING.md](CONTRIBUTING.md).

---

## Tech Stack

| Layer | Technology | What It Does |
| :--- | :--- | :--- |
| **UI** | Kotlin + Jetpack Compose (Material 3) | Timeline feed, Albums, People, Multimodal Search, Photo Info Sheet & Private Vault |
| **Local Cache** | Room SQLite (v7) | Offline cache for photo metadata, Florence-2 AI captions/OCR, Whisper transcripts & pending offline actions |
| **Background Sync** | WorkManager | 15-minute auto-backup & manual upload with SHA-256 hash deduplication |
| **Networking & Media** | Retrofit + OkHttp + Coil | Authenticated `/api/v1/` REST calls, image caching & HTTP 206 Range video playback |
| **Security** | AndroidX Biometric + Encrypted prefs | Local Private Vault lock and Bearer token session management |

---

## Two-Repo Architecture & Backend Interaction

```mermaid
flowchart LR
    subgraph Android["Chege-Photos-App (Native Android Client)"]
        UI["Compose UI\nFeed · Albums · People · Vault"]
        Room["Room SQLite (v7)\nCachedPhoto · OfflineActions\nLocalSyncRecord"]
        Sync["WorkManager\nSHA-256 Deduplicated Upload"]
        Net["Retrofit + OkHttp\nToken Auth (/api/v1/)"]
        UI <--> Room
        Sync --> Net
        UI --> Net
    end

    subgraph Platform["Chege-Photos-Platform (Backend Monorepo)"]
        Caddy["chege-photos-caddy\n(:80/:443 or Dev :11080/:11443)"]
        Web["chege-photos-web\nPHP 8.4.28 FPM + CI4"]
        Engines["MinIO S3 · MySQL 8.4\nRedis 7 · Qdrant · FastAPI ML"]
        Caddy <--> Web
        Web <--> Engines
    end

    Net -- REST /api/v1/ --> Caddy
```

> **Strict Boundary:** This app talks **exclusively** to [Chege-Photos-Platform](https://github.com/Niccher/Chege-Photos-Platform) through `chege-photos-caddy` (`/api/v1/...`). It has **zero** direct connections to FastAPI ML, MySQL, Redis, Qdrant, or MinIO. All AI features (SigLIP search, Florence-2 captions/OCR, Whisper transcripts, InsightFace clustering) are processed by the backend containers and consumed over REST.

---

## Quick Start

### 1. Prerequisites
- Android Studio Ladybug+ (JDK 17 or 21)
- Android SDK 29–36 (`$ANDROID_HOME`)
- A running [Chege-Photos-Platform](https://github.com/Niccher/Chege-Photos-Platform) backend:
  - **Local Multi-App Dev (`deploy-local.sh`, Slot 1):** `http://10.0.2.2:11080/` (emulator) or `https://chegephotos.local:11443/`
  - **Production / Standalone (`deploy.sh`):** `http://10.0.2.2/` (emulator), `https://chegephotos.local/`, or host LAN IP (`http://192.168.x.x/`)

### 2. Build & Run
```bash
git clone https://github.com/Niccher/Chege-Photos-App.git chege-photos-app
cd chege-photos-app
./gradlew assembleDebug
```
Install on an emulator or Android 10+ device via Android Studio (or `./gradlew installDebug`), pick one of the built-in **Quick Presets** (or scan the Web Dashboard QR code) in Server Settings, and sign in.

---

## Key Capabilities
- **Deduplicated Auto-Backup:** `WorkManager` hashes media (`SHA-256`) and checks `POST /api/v1/photos/exists-by-hash` before streaming uploads to MinIO via WebApp.
- **Offline-First AI Metadata:** Room v7 caches Florence-2 captions (`ai_caption`), OCR text (`ocr_text`), and Whisper video transcripts (`audio_transcript`, `transcript_segments`).
- **Multimodal Search:** Unified search across visual similarity (SigLIP 768-d), dense captions, OCR, and spoken video dialogue.
- **Private Vault & People:** Biometric/PIN-protected vault streaming (HTTP 206 Range) and InsightFace people albums.

---

## Documentation & Governance
- **Engineering Handbook:** [docs/README.md](docs/README.md) · **Mobile Architecture:** [docs/architecture/overview.md](docs/architecture/overview.md) · **Setup & Pairing:** [docs/user/setup-and-run.md](docs/user/setup-and-run.md)
- **Backend Repository:** [Chege-Photos-Platform](https://github.com/Niccher/Chege-Photos-Platform)
- **Contributing:** [CONTRIBUTING.md](CONTRIBUTING.md) · **Code of Conduct:** [CODE_OF_CONDUCT.md](CODE_OF_CONDUCT.md) · **Security:** [SECURITY.md](SECURITY.md) · **License:** [MIT](LICENSE)
