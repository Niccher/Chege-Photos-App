# Chege Photos App

**Native Android Jetpack Compose gallery and backup client for self-hosted `Chege-Photos-Platform` — featuring offline-first Room caching, SHA-256 deduplicated WorkManager sync, multimodal AI search, and a biometric Private Vault.**

Chege Photos App started as a personal hobby project sized for families and small groups (roughly 1–20 users) who want a Google Photos-style experience on their own hardware without handing family media to third-party clouds. Because every screen reads from a local Room SQLite cache and uploads through an authenticated gateway with SHA-256 deduplication and HTTP 206 Range streaming, the mobile client stays fast as the self-hosted backend grows.

| Attribute | Value |
| :--- | :--- |
| **Repository** | `https://github.com/Niccher/Chege-Photos-App` |
| **Application ID** | `com.niccher.chege_photos_app` |
| **Language & UI** | Kotlin, Jetpack Compose (Material 3, 5 themes incl. Dynamic Color) |
| **Android SDK Targets** | `minSdk = 29` (Android 10), `targetSdk = 36`, `compileSdk = 36` |
| **Local Database** | AndroidX Room v7 (KSP, `app/schemas/`): `CachedPhoto`, `OfflineAction`, `LocalSyncRecord` |
| **Background Sync** | AndroidX WorkManager (`SyncWorker`, `ManualUploadWorker`, `OfflineSyncWorker`) |
| **Networking & Media** | Retrofit, OkHttp, `kotlinx.serialization`, Coil Compose, Media3 ExoPlayer `1.4.1`, CameraX, ML Kit Face Detection, ZXing QR |
| **Security** | AndroidX Biometric, conditional private/public TLS, Bearer auth with 401 session logout |
| **Git Branches** | `dev` (active staging), `main`, `master`, `archive/legacy_version` |
| **Commit History** | 53 commits (`2026-02-22` through `2026-12-13`, canonical `VERSION` file) |
| **Companion Backend** | [Chege-Photos-Platform](https://github.com/Niccher/Chege-Photos-Platform) |
| **License** | MIT (`LICENSE`) |

---

## 1. The Problem & Final Goal

Self-hosting a photo server is only half the battle. If the phone client feels sluggish, re-uploads the same 4K videos twice, loses your favorites when you lose signal on a train, or exposes raw database ports to the internet, nobody in the family will stick with it.

Chege Photos App was designed around five concrete goals:

- **Instant offline-first browsing:** The timeline loads immediately from a local Room SQLite v7 cache (complete with EXIF data, Florence-2 `ai_caption`, `ocr_text`, and Whisper transcripts) before syncing deltas from the server.
- **Zero duplicate uploads:** Before streaming bytes over Wi-Fi or cellular, background workers hash each media file (`SHA-256`) and check `POST /api/v1/photos/exists-by-hash` so existing photos and videos are skipped cleanly.
- **Resilient offline mutations:** Favoriting, archiving, deleting, or restoring photos while offline queues an `OfflineAction` in Room; `OfflineSyncWorker` replays it once connectivity returns.
- **Strict API gateway boundary:** The Android app talks exclusively to the Caddy-fronted CodeIgniter 4 REST API (`/api/v1/*`). It never touches MySQL, Redis, Qdrant, MinIO, or FastAPI ML directly.
- **Fast local developer ergonomics:** Built-in `ApiClient.LOCAL_DEV_PRESETS` and QR code server pairing let developers switch between local multi-app dev slots (`:11080` / `:11443`) and standard ports (`:80` / `:443`) in seconds.

---

## 2. System Architecture

Chege Photos follows a strict two-repository split: this native Android client (`Chege-Photos-App`) connects only to the HTTPS/HTTP REST edge of `Chege-Photos-Platform`.

```mermaid
flowchart LR
    subgraph AndroidClient["Chege-Photos-App (Android API 29-36, Kotlin Compose)"]
        UI["Compose Material 3 UI (Feed, Albums, People, Search, Info, Vault)"]
        Room[("Room SQLite v7 (CachedPhoto, OfflineAction, LocalSyncRecord)")]
        AutoSync["SyncWorker (15-Min Auto-Backup)"]
        ManualSync["ManualUploadWorker (Expedited JSON Queue)"]
        ActionSync["OfflineSyncWorker (Pending Mutation Replay)"]
        Net["ApiClient and PhotoService (Retrofit, OkHttp, Coil, ExoPlayer)"]
        Bio["BiometricPrompt and SessionManager"]
    end

    subgraph PlatformBackend["Chege-Photos-Platform (Companion Monorepo)"]
        Caddy["Caddy 2 Gateway (:80/:443 or Slot 1 :11080/:11443)"]
        WebApp["CodeIgniter 4 WebApp (PHP 8.4 FPM REST Gateway)"]
        Engines["MySQL 8.4, MinIO S3, Redis 7, Qdrant, FastAPI ML"]
    end

    UI --> Room
    Room --> UI
    UI --> Bio
    UI --> Net
    AutoSync --> Room
    AutoSync --> Net
    ManualSync --> Net
    ActionSync --> Room
    ActionSync --> Net
    Net -->|"Bearer Auth REST /api/v1/* and HTTP 206 Range"| Caddy
    Caddy --> WebApp
    WebApp --> Engines
```

---

## 3. Modules & Integration

The Android codebase lives inside a single Gradle application module (`app/`) divided into clear functional layers.

| Layer / File | Location | Responsibility | Integrates With |
| :--- | :--- | :--- | :--- |
| **Compose UI & Themes** | `ui/theme/Theme.kt`, `ui/theme/Color.kt`, Compose screens | Material 3 UI with 5 switchable themes (`DEFAULT` with Android 12+ Dynamic Color, `SOLARIZED`, `GREY`, `MIDNIGHT`, `BLACK`), Glance app widget | ViewModels, Coil Compose, Media3 ExoPlayer `1.4.1`, `BiometricPrompt` |
| **Room Persistence (`AppDatabase` v7)** | `data/PhotoDatabase.kt` | Three entities (`CachedPhoto`, `OfflineAction`, `LocalSyncRecord`) and DAOs (`PhotoDao`, `OfflineActionDao`, `LocalSyncDao`) with exported schemas | `PhotoRepository`, `OfflineSyncWorker`, Timeline & Photo Info UI |
| **Auto-Backup (`SyncWorker`)** | `utils/SyncWorker.kt` | 15-minute `CoroutineWorker` that checks login + server reachability, filters allowed folders, streams SHA-256 deduplicated uploads with live byte progress notifications | `SessionManager`, `PhotoRepository`, `NotificationManager` |
| **Manual Upload (`ManualUploadWorker`)** | `utils/ManualUploadWorker.kt` | Expedited `CoroutineWorker` that serializes large user-selected photo batches into a temp JSON file under `cacheDir/upload_queues/` to bypass WorkManager's 10 KB `Data` limit | `WorkManager` (`ExistingWorkPolicy.REPLACE`), `PhotoRepository` |
| **Offline Queue (`OfflineSyncWorker`)** | `utils/OfflineSyncWorker.kt` | Replays queued `FAVORITE`, `UNFAVORITE`, `ARCHIVE`, `UNARCHIVE`, `DELETE`, and `RESTORE` actions in timestamp order and deletes each row only on HTTP 2xx | `OfflineActionDao`, `PhotoService`, `SessionManager` |
| **HTTP & TLS (`ApiClient`)** | `network/ApiClient.kt` | URL normalization, `LOCAL_DEV_PRESETS`, conditional TLS (self-signed allowed only on RFC 1918 / `.local` hosts, strict TLS on public domains), `HEADERS`-level logging, 401 logout hook | OkHttp, Retrofit, `kotlinx.serialization.json`, `SessionManager` |
| **REST Contract (`PhotoService`)** | `network/PhotoService.kt` | Typed Retrofit endpoints for `/api/v1/config`, `/api/v1/login`, `/api/v1/auth-with-token`, `/api/v1/photos`, `/api/v1/albums`, `/api/v1/photos/exists-by-hash`, `/api/v1/upload`, `/api/v1/uploads/init` | `Chege-Photos-Platform` Caddy / CodeIgniter 4 gateway |
| **Device Pairing & Media** | CameraX, ZXing, ML Kit, Media3 | QR pairing against Web Dashboard, on-device face detection, and HTTP 206 Range video playback | `PhotoService`, Vault & Viewer screens |

---

## 4. How It Works Under the Hood

### Bypassing WorkManager's 10 KB Input Limit in `ManualUploadWorker`
Android's `WorkManager` enforces a strict 10 KB cap on `workDataOf(...)` payloads. When a user selects 500 photos from a folder for manual upload, passing URIs directly in `Data` crashes the job. `ManualUploadWorker.enqueue()` solves this by writing the full selection array (`uri`, `filePath`, `name`, `size`, `folder`) to a timestamped JSON file inside `context.cacheDir/upload_queues/` and passing only `queue_file`, `album_id`, `bucket_name`, and `total_bytes` to an expedited `OneTimeWorkRequest` keyed as `"ChegePhotosManualUpload"`.

### SHA-256 Deduplicated Background Sync
`SyncWorker` runs on a 15-minute cadence when enabled in Settings. It exits cleanly if the user is logged out, retries with backoff if `repository.isServerReachable()` fails, filters local media against `sessionManager.getBackupFolders()`, and skips items already tracked as uploaded in `local_sync_records`. For each fresh file, `repository.syncPhoto()` hashes the file with `SHA-256`, checks `POST /api/v1/photos/exists-by-hash`, and only streams multipart or chunked upload bytes (`/api/v1/upload` or `/api/v1/uploads/init`) when the server confirms the hash is new. Meanwhile, `ApiClient` sets `HttpLoggingInterceptor.Level.HEADERS` instead of `BODY` so large videos are never buffered into Android RAM during logging.

### Smart Conditional TLS & Device Fingerprinting
Home labs and NAS servers often serve local `.local` or `192.168.x.x` addresses over Caddy's internal self-signed CA, whereas public cloud deployments use valid public certificates. `ApiClient.isPrivateOrLocalHost()` inspects the normalized host (`localhost`, `127.0.0.1`, `::1`, `*.local`, `10.*`, `172.16-31.*`, `192.168.*`, `169.254.*`) so private LAN hosts default to `http` or accept local self-signed certs while public domains always enforce strict Android TLS. During login (`POST /api/v1/login` or `POST /api/v1/auth-with-token`), `PhotoService` sends rich device metadata (`device_id`, `device_fingerprint`, `device_uuid`, `os_version`, `screen_metrics`, `locale`, `timezone`, `kernel_version`), and `ApiClient.onUnauthorizedCallback` triggers automatic logout if a session token is revoked (`HTTP 401`).

### Offline-First Room v7 Schema & AI Metadata
`AppDatabase` (version 7, KSP-compiled with `room.schemaLocation` set to `app/schemas/`) caches server photos alongside `exif_data`, Florence-2 `ai_caption`, `ocr_text`, and Whisper video transcripts. `PhotoDao.getAllPhotos()` returns a Kotlin `Flow<List<CachedPhoto>>`, so the Compose timeline updates reactively the instant background sync writes new rows or deletes removed IDs.

### Key Capabilities Matrix

| Capability | How It Works | Status |
| :--- | :--- | :---: |
| **Deduplicated Auto-Backup** | `SyncWorker` hashes media (`SHA-256`) and queries `POST /api/v1/photos/exists-by-hash` before uploading | Implemented |
| **Large Manual Batch Uploads** | `ManualUploadWorker` writes selection JSON to `cacheDir/upload_queues/` and runs as an expedited foreground worker | Implemented |
| **Offline-First AI Metadata** | Room v7 caches `CachedPhoto` rows with EXIF, Florence-2 `ai_caption`, `ocr_text`, and Whisper transcripts | Implemented |
| **Offline Action Queue** | `OfflineSyncWorker` replays queued `FAVORITE`, `ARCHIVE`, `DELETE`, and `RESTORE` mutations once online | Implemented |
| **Multimodal AI Search & People** | Queries `/api/v1/photos?q=...`, `/api/v1/albums`, `/api/v1/memories`, and face clusters via WebApp gateway | Implemented |
| **Biometric Private Vault** | AndroidX Biometric / PIN gate paired with Media3 ExoPlayer `1.4.1` HTTP 206 Range video streaming | Implemented |
| **5 Material 3 Themes** | `ChegePhotosTheme` supports `DEFAULT` (Dynamic Color on Android 12+), `SOLARIZED`, `GREY`, `MIDNIGHT`, and `BLACK` | Implemented |
| **Multi-App Dev Quick Presets** | Built-in `ApiClient.LOCAL_DEV_PRESETS` and ZXing QR server pairing for Slot 1 (`:11080`/`:11443`) and prod ports | Implemented |

### Deduplicated Upload & Offline Sync Sequence

```mermaid
sequenceDiagram
    autonumber
    participant Media as Android MediaStore
    participant Worker as SyncWorker
    participant Room as Room SQLite v7
    participant API as ApiClient and PhotoService
    participant Gateway as Chege-Photos-Platform (/api/v1)

    Worker->>API: GET /api/v1/test (reachability probe)
    Worker->>Media: Scan fresh media in allowed backup folders
    Worker->>Worker: Compute SHA-256 file hash
    Worker->>Gateway: POST /api/v1/photos/exists-by-hash (sha256)
    alt Hash already exists on server
        Gateway-->>Worker: Exists = true (skip network transfer)
        Worker->>Room: markAsUploaded(uri, sha256)
    else New photo or video
        Worker->>Gateway: POST /api/v1/upload or /api/v1/uploads/init
        Gateway-->>Worker: UploadResponse (201 Created)
        Worker->>Room: markAsUploaded(uri, sha256) and update CachedPhoto
    end
```

### Real Client Configuration & API Contract Snippets

In `network/ApiClient.kt`, four local presets make switching between Slot 1 multi-app development (`11xxx`) and standard ports effortless:

```kotlin
const val DEFAULT_BASE_URL = "http://10.0.2.2:11080/"

val LOCAL_DEV_PRESETS = listOf(
    ServerPreset("Emulator Dev (:11080)", DEFAULT_BASE_URL),
    ServerPreset("Emulator Std (:80)", "http://10.0.2.2/"),
    ServerPreset("Local HTTPS (:11443)", "https://chegephotos.local:11443/"),
    ServerPreset("Local HTTPS (:443)", "https://chegephotos.local/")
)
```

In `app/build.gradle.kts`, KSP exports Room v7 schemas automatically and reads `versionName` directly from the canonical root `VERSION` file:

```kotlin
defaultConfig {
    applicationId = "com.niccher.chege_photos_app"
    minSdk = 29
    targetSdk = 36
    val versionFile = rootProject.file("VERSION")
    val semver = if (versionFile.exists()) versionFile.readText().trim() else "1.3.0"
    versionCode = 4
    versionName = semver
}

ksp {
    arg("room.schemaLocation", "$projectDir/schemas")
}
```

### What "Running" Looks Like

| Screen / Flow | How to Verify | Expected Result |
| :--- | :--- | :--- |
| **Server Pairing & Sign-In** | Pick a preset in Server Settings or scan WebApp QR | Normalizes URL, stores Bearer session, registers device metadata |
| **Timeline Feed** | Open primary gallery tab | Renders cached Room photos immediately, then syncs server deltas |
| **Auto-Backup** | Enable background sync and choose folders | `SyncWorker` checks hashes via `/api/v1/photos/exists-by-hash` and shows byte progress |
| **Photo Info Sheet** | Open any synced photo's info panel | Displays EXIF metadata alongside cached Florence-2 captions, OCR text, or transcripts |
| **Private Vault** | Switch to Vault tab | Prompts AndroidX Biometric / device credential before streaming HTTP 206 media |

---

## 5. Repository Structure & Git Branches

```text
Chege_Photos_App/
├── app/
│   ├── build.gradle.kts                 # Kotlin, Compose, KSP, Room schemaLocation, VERSION reader
│   ├── proguard-rules.pro               # R8/ProGuard rules
│   ├── schemas/                         # Exported Room v7 JSON schemas
│   └── src/
│       ├── main/
│       │   ├── AndroidManifest.xml
│       │   ├── java/com/niccher/chege_photos_app/
│       │   │   ├── data/PhotoDatabase.kt
│       │   │   ├── network/ApiClient.kt
│       │   │   ├── network/PhotoService.kt
│       │   │   ├── ui/theme/{Color.kt, Theme.kt}
│       │   │   └── utils/{ManualUploadWorker.kt, OfflineSyncWorker.kt, SyncWorker.kt}
│       │   └── res/
│       ├── test/java/com/niccher/chege_photos_app/
│       │   ├── ChunkSliceRequestBodyTest.kt
│       │   └── ExampleUnitTest.kt
│       └── androidTest/java/com/niccher/chege_photos_app/
│           └── ExampleInstrumentedTest.kt
├── docs/
│   ├── adr/                             # 0001 QR/Numeric Pairing, 0003 On-Device OCR via ML Kit
│   ├── architecture/                    # overview, communication, data-and-storage, threat-model
│   ├── engineering/                     # ci, local-development, release, security, testing
│   ├── services/android.md              # Android architecture notes
│   └── user/                            # setup-and-run, configuration, troubleshooting
├── scripts/lint-docs.py                 # Automated documentation linter
├── VERSION                              # Canonical SemVer read by app/build.gradle.kts
├── mkdocs.yml                           # MkDocs site configuration
├── AGENTS.md                            # Ground-truth system boundaries & checks
└── CHANGELOG.md / CONTRIBUTING.md / LICENSE
```

### Git Branch Strategy
- **`dev` (active staging branch):** Primary integration branch where features, Room schema updates, and version syncs with `Chege-Photos-Platform` land.
- **`main` & `master`:** Stable release tracking branches.
- **`archive/legacy_version`:** Preserved snapshot of earlier pre-modernization mobile code.

---

## 6. Prerequisites & Configuration

### Prerequisites
- **Android Studio** Ladybug or newer with **JDK 17 or 21** (set via Android Studio Gradle JDK settings; do not hardcode machine paths in `gradle.properties`).
- **Android SDK** API 29–36 (`compileSdk = 36`, `targetSdk = 36`, `minSdk = 29`).
- **Android device or emulator** running Android 10+ (API 29+).
- A running **`Chege-Photos-Platform`** backend instance.

### Server Presets & Configuration

| Deployment Mode | Emulator Base URL | LAN / Local HTTPS URL | Backend Deploy Script |
| :--- | :--- | :--- | :--- |
| **Local Multi-App Dev (Slot 1 — `11xxx`)** | `http://10.0.2.2:11080/` (`DEFAULT_BASE_URL`) | `https://chegephotos.local:11443/` or `http://<LAN_IP>:11080/` | `scripts/deploy-local.sh` |
| **Standalone / Production (Standard Ports)** | `http://10.0.2.2/` | `https://chegephotos.local/` or `http://<LAN_IP>/` | `scripts/deploy.sh` |

Additional settings live inside the app UI: **Backup Settings** (Wi-Fi / charging constraints and allowed folders), **Security Settings** (Biometric / PIN Private Vault lock), and **Appearance** (`DEFAULT`, `SOLARIZED`, `GREY`, `MIDNIGHT`, `BLACK`). The root `VERSION` file drives `versionName` automatically inside `app/build.gradle.kts`.

---

## 7. Running Locally

Prebuilt APKs are intentionally not distributed. Clone the repo and build locally so you inspect the exact code and sign with your own keystore.

```bash
# 1. Clone the repository
git clone https://github.com/Niccher/Chege-Photos-App.git chege-photos-app
cd chege-photos-app

# 2. Build the debug APK (runs KSP and exports Room schemas to app/schemas/)
./gradlew assembleDebug

# 3. Install onto a connected device or running Android emulator
./gradlew installDebug
```

### Connecting to Your Backend
1. Start `Chege-Photos-Platform` locally (`scripts/deploy-local.sh` for Slot 1 on `:11080`/`:11443`, or `scripts/deploy.sh` for standard `:80`/`:443`).
2. Open **Server Settings** in the app and either choose one of the 4 presets from `ApiClient.LOCAL_DEV_PRESETS` or scan the QR pairing code shown in the Web Dashboard.
3. Sign in with email/password or pairing token to verify the Timeline Feed, Auto-Backup, Multimodal Search, and Private Vault flows.

---

## 8. Production Deployment & Operations

- **Security-First Source Builds:** Release builds should be compiled from tagged Git commits (e.g., `v1.3.1`) using your own release keystore. Keep `local.properties` strictly out of version control.
- **Version Synchronization:** Bump the root `VERSION` file and `CHANGELOG.md` in lockstep with `Chege-Photos-Platform` API releases so `/api/v1/*` contracts stay aligned.
- **Database Migrations:** Room `exportSchema = true` writes JSON snapshots under `app/schemas/` on every build. Always add an explicit `Migration(n, n+1)` in `PhotoDatabase.kt` when altering `CachedPhoto`, `OfflineAction`, or `LocalSyncRecord`.
- **Upload & Bandwidth Safety:** OkHttp timeouts are tuned to 30s connect / 300s read & write for large video chunks, with `HttpLoggingInterceptor.Level.HEADERS` preventing OOM crashes on multi-hundred-MB uploads.

---

## 9. Testing & Troubleshooting

### Verification Commands

```bash
# Run Android Lint and JVM unit tests (including ChunkSliceRequestBodyTest)
./gradlew lintDebug testDebugUnitTest

# Build debug APK and verify KSP + Room schema export
./gradlew assembleDebug

# Lint documentation and verify strict MkDocs build
python3 scripts/lint-docs.py
mkdocs build --strict
```

### Troubleshooting Quick Reference

| Symptom | Likely Cause | Fix |
| :--- | :--- | :--- |
| **Emulator cannot reach local backend** | Pointed to `localhost` instead of Android emulator host loopback | Select `http://10.0.2.2:11080/` (Slot 1) or `http://10.0.2.2/` (standard) in Server Settings |
| **Duplicate check fails or unexpected logout** | Expired Bearer token or backend `/api/v1/` version mismatch | Re-authenticate via QR pairing or login; verify `POST /api/v1/photos/exists-by-hash` is reachable |
| **Gradle build fails on JDK error** | Android Studio using an incompatible Gradle JDK | Configure JDK 17 or 21 in Android Studio Settings (do not commit JDK paths in `gradle.properties`) |
| **Offline favorites/deletes not reflected on web** | Device still offline or `OfflineSyncWorker` awaiting network | Reconnect to Wi-Fi/cellular; `OfflineSyncWorker` drains `pending_actions` automatically |

---

## 10. Companion Repositories & License

- **Paired Backend Repository:** [Chege-Photos-Platform](https://github.com/Niccher/Chege-Photos-Platform) — Caddy 2, CodeIgniter 4 WebApp (PHP 8.4 FPM), MySQL 8.4, MinIO S3, Redis 7, Qdrant vector search, and FastAPI multimodal ML (SigLIP, Florence-2, InsightFace, Whisper).
- **Documentation Hub:** See [docs/README.md](docs/README.md) and [AGENTS.md](AGENTS.md) for architecture diagrams, ADRs, and API contracts.
- **Contributing:** Fork the repository, create a feature branch off `dev`, run `./gradlew lintDebug testDebugUnitTest`, and submit a Pull Request — see [CONTRIBUTING.md](CONTRIBUTING.md).
- **License:** Released under the [MIT License](LICENSE).
