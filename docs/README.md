# Chege Photos Android App — Engineering Documentation

Engineering handbook for the native Kotlin / Jetpack Compose client (`Chege-Photos-App`). For quick build and pairing instructions, see [README.md](../README.md).

```mermaid
flowchart TB
    Compose["Jetpack Compose Screens\n(Feed, Search, Photo Info Sheet, Vault, People)"]
    Repo["PhotoRepository\n(Single Source of Truth)"]
    Room["AppDatabase (Room v7)\n• cached_photos (ai_caption, ocr_text, audio_transcript, transcript_segments)\n• pending_actions\n• local_sync_records"]
    Workers["WorkManager\n(SyncWorker, ManualUploadWorker, OfflineSyncWorker)"]
    Api["PhotoService (Retrofit)\n-> http://<host>:80/api/v1/..."]

    Compose --> Repo
    Repo <--> Room
    Repo --> Api
    Workers --> Room
    Workers --> Api
```

## Documentation Map
- [Architecture Overview](architecture/overview.md) — Two-repo boundary, Room v7 schema & migrations, offline sync, and MinIO zero-disk streaming via Port `80`
- [User Setup & Pairing](user/setup-and-run.md)
- [Engineering & Testing](engineering/local-development.md)
