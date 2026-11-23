# Chege Photos Android App

**Chege Photos App** is the native Android companion client (Android 10+ / API 29–36) for **Chege Photos Platform**, built with **Kotlin**, **Jetpack Compose**, **Room**, **Coil**, **Retrofit**, and **WorkManager**.

> **If you only need to build and connect the app, this page is enough.**  
> Software engineers & contributors: see [docs/README.md](docs/README.md) and [CONTRIBUTING.md](CONTRIBUTING.md).

---

## Architecture & Platform Isolation

```mermaid
flowchart LR
    subgraph Android["Chege Photos Android App (Kotlin + Compose)"]
        UI["Compose UI\n• Feed, Albums, People, Vault\n• Florence-2 AI Descriptions\n• Whisper Video Transcripts"]
        Room["Room SQLite (v7)\nCachedPhoto + OfflineActions\n+ LocalSyncRecord"]
        Sync["WorkManager\nSHA-256 Deduplicated Upload"]
        Net["Retrofit + OkHttp\nToken Auth (/api/v1/)"]
        UI <--> Room
        Sync --> Net
        UI --> Net
    end

    subgraph Platform["Chege-Photos-Platform (Backend Monorepo)"]
        Caddy["chege-photos-caddy (:80/:443)\nREST Gateway & Zero-Disk MinIO Stream"]
        Backend["PHP 8.4.28 FPM · MySQL 8.4\nRedis 7 · Qdrant · MinIO · FastAPI ML"]
        Caddy <--> Backend
    end

    Net -- HTTP :80 (LAN IP or 10.0.2.2) --> Caddy
```

> **Strict Boundary:** The Android app communicates **exclusively** with `Chege-Photos-Platform` on standard Port `80` (`/api/v1/...`). It has zero direct connections to ML, Redis, Qdrant, or MinIO.

---

## Quick Start

### 1. Prerequisites
- Android Studio Ladybug+ (JDK 17 / 21)
- Android SDK 29–36 (`$ANDROID_HOME`)
- A running **Chege Photos Platform** instance (`http://10.0.2.2` for emulator, or your host LAN IP e.g. `http://192.168.x.x`)

### 2. Build & Run
```bash
git clone <your-repo-url> chege-photos-app
cd chege-photos-app
./gradlew assembleDebug
```
Install on a connected device or emulator via Android Studio, then enter your server URL (or scan the pairing QR code from the Web Dashboard) to sign in.

---

## Key Capabilities
- **Background Auto-Backup:** `WorkManager` + SHA-256 hash deduplication (`POST /api/v1/photos/exists-by-hash`) uploads directly to MinIO via WebApp.
- **Offline-First Caching:** Room v7 caches photo metadata, Florence-2 AI descriptions (`ai_caption`), OCR text (`ocr_text`), and Whisper video transcripts (`audio_transcript`, `transcript_segments`).
- **Multimodal Search:** Unified search across SigLIP 768-d visual similarity, Florence-2 dense captions/OCR, and Whisper spoken video dialogue.
- **Private Vault & Faces:** Biometric/PIN-protected vault streaming (HTTP 206 Range via Caddy + MinIO) and InsightFace people clustering.

---

## Documentation & Links
- **Engineering Handbook:** [docs/README.md](docs/README.md)
- **Mobile Architecture:** [docs/architecture/overview.md](docs/architecture/overview.md)
- **Contributing Guide:** [CONTRIBUTING.md](CONTRIBUTING.md)
- **License:** [MIT License](LICENSE)
