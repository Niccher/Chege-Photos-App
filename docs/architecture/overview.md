# Android Client Architecture Overview

## Two-Repo Boundary
The Android client (`Chege-Photos-App`) is intentionally decoupled from backend infrastructure (`Chege-Photos-Platform`):
- **Single Entry Point:** All REST calls and media streams traverse `chege-photos-caddy` on Port `80` / `443` (`http://10.0.2.2` in emulator or host LAN IP).
- **Zero Internal Exposure:** Android never connects directly to FastAPI ML (`:8000`), Redis (`:6379`), Qdrant (`:6333`), MySQL (`:3306`), or internal MinIO (`:9000`).
- **Seamless Media Playback:** Because Caddy (`flush_interval -1`) + PHP 8.4.28 FPM (`StorageManager::streamObject()`) pass through `Accept-Ranges: bytes` (HTTP 206) and `ETag` (HTTP 304) directly from MinIO, Coil image loading and video seeking work out of the box over Port `80`.

---

## Data & Sync Flow

```mermaid
sequenceDiagram
    participant W as WorkManager (SyncWorker)
    participant DB as Room DB (v7)
    participant API as WebApp (/api/v1/)
    participant MinIO as MinIO (chege-photos)
    participant ML as FastAPI ML

    W->>DB: Check local_sync_records (SHA-256)
    W->>API: POST /api/v1/photos/exists-by-hash
    alt Not on Server
        W->>API: POST /api/v1/upload (Multipart)
        API->>MinIO: Stream upload & thumbnail (zero disk)
        API-->>W: HTTP 200 (fastcgi_finish_request)
        API->>ML: Queue SigLIP + Florence-2 / Whisper scan
        W->>DB: Mark mediaUri uploaded
    end
```

---

## Room Database Schema (Version 7)
Defined in `app/src/main/java/com/niccher/chege_photos_app/data/PhotoDatabase.kt`:
- **`cached_photos`:** Mirrors `tbl_photos` including `sha256`, `exif_data`, `ocr_text`, `ai_caption` (Florence-2), `audio_transcript` (Whisper Large-v3-Turbo), and `transcript_segments` (added in `MIGRATION_6_7`).
- **`pending_actions`:** Queues offline favorite/archive/delete mutations for replay by `OfflineSyncWorker`.
- **`local_sync_records`:** Tracks local `MediaStore` URIs and SHA-256 hashes to prevent duplicate uploads.
