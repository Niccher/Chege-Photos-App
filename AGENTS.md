# Chege Photos Android App — Agent Ground Truth

## Stack & Layout
- **Role:** Native Android mobile companion client (Kotlin, Jetpack Compose, Room, Retrofit, OkHttp, WorkManager, ML Kit, CameraX).
- **SDK Targets:** `minSdk = 29` (Android 10), `targetSdk = 36`, `compileSdk = 36`.
- **Layout:** `app/` (Android module), `docs/` (`mkdocs.yml`), `scripts/lint-docs.py`.

## System Boundaries (Two-Repo Arrangement)
- **Paired Backend:** Communicates **exclusively** with `Chege Photos Platform` WebApp REST API (`/api/v1/*`):
  - **Standalone / Production (`scripts/deploy.sh`):** `http://10.0.2.2` (emulator), `https://chegephotos.local`, or LAN IP on ports `80`/`443`.
  - **Local Multi-App Dev (`scripts/deploy-local.sh`, default Slot 1 `11xxx`):** `http://10.0.2.2:11080`, `https://chegephotos.local:11443`, or LAN IP `:11080` (see `ApiClient.LOCAL_DEV_PRESETS`).
- **Strict Isolation:** ZERO direct connections to the ML microservice, Redis, Qdrant, or MinIO. All AI features (face clustering, CLIP search, smart albums) go through WebApp `/api/v1/*`.

## Verification Commands (Run Before Finishing)
- **Lint & Unit Tests:** `./gradlew lintDebug testDebugUnitTest`
- **Debug Build:** `./gradlew assembleDebug`
- **Docs:** `python3 scripts/lint-docs.py` and `mkdocs build --strict`

## Repo-Specific Constraints
- Preserve offline-first Room caching and SHA-256 deduplicated WorkManager upload behavior.
- Never commit `local.properties` or machine-specific JDK/SDK paths in `gradle.properties`.
