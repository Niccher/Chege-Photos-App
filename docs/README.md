# Chege Photos Android App — Engineering Documentation

Engineering handbook for the native Kotlin / Jetpack Compose client (`Chege-Photos-App`). For quick build and pairing instructions, see [README.md](../README.md).

```mermaid
flowchart TB
    Compose["Jetpack Compose Screens\n(Feed, Search, Photo Info Sheet, Vault, People)"]
    Repo["PhotoRepository\n(Single Source of Truth)"]
    Room["AppDatabase (Room v7)\n• cached_photos (ai_caption, ocr_text, audio_transcript, transcript_segments)\n• pending_actions\n• local_sync_records"]
    Workers["WorkManager\n(SyncWorker, ManualUploadWorker, OfflineSyncWorker)"]
    Api["PhotoService (Retrofit)\n-> Caddy (:80/:443 or Dev :11080/:11443) /api/v1/..."]

    Compose --> Repo
    Repo <--> Room
    Repo --> Api
    Workers --> Room
    Workers --> Api
```

---

## Documentation Map

### User Guides
- [Setup & Run](user/setup-and-run.md) — Building, installing, and launching the debug APK
- [Configuration & Pairing](user/configuration.md) — Server URLs, Quick Presets, and QR/PIN pairing
- [User Troubleshooting](user/troubleshooting.md) — Emulator networking (`10.0.2.2`), cleartext HTTP, and sync issues

### Architecture & Decisions
- [Architecture Overview](architecture/overview.md) — Two-repo boundary, Room v7 schema & migrations, offline sync, and MinIO streaming
- [Communication & Sequences](architecture/communication.md) — REST contract, auth headers, and sync sequences
- [Data & Storage](architecture/data-and-storage.md) — Room entities, local cache, and MediaStore sync tracking
- [Threat Model](architecture/threat-model.md) — STRIDE analysis for LAN/Wi-Fi, Vault isolation, and token security
- [ADR 0001: Hybrid QR & Numeric Pairing](adr/0001-hybrid-qr-numeric-pairing.md)
- [ADR 0003: On-Device OCR via ML Kit](adr/0003-on-device-ocr-via-ml-kit.md)

### Service & Engineering Guides
- [Android Service Guide](services/android.md) — Gradle modules, SDK levels, Retrofit, and Compose recipes
- [Local Development](engineering/local-development.md) — Native IDE setup and connecting to `deploy-local.sh`
- [Making Changes](engineering/making-changes.md) — Task map and contract Definition of Done
- [Testing](engineering/testing.md) — Unit tests, lint, and instrumentation checks
- [Local Verification (CI)](engineering/ci.md) — Pre-merge Gradle and documentation checks
- [Contributing](engineering/contributing.md) — `dev` → `main` workflow and Compose/Room rules
- [Release & Compatibility](engineering/release.md) — Version matrix with `Chege-Photos-Platform`
- [Security](engineering/security.md) — Token storage, Vault, and keystore hygiene
- [Engineering Troubleshooting](engineering/troubleshooting.md) — Gradle, JDK, and build issues
