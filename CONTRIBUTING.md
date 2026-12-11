# Contributing to Chege Photos Android App

Thank you for your interest in **Chege Photos Android App**! This started as a personal hobby project designed to scale alongside large self-hosted photo libraries, and it is still an active **Work in Progress**. Fellow Kotlin/Android developers and testers are warmly welcome to contribute.

## Architecture & Boundaries
- **Native Client:** Built with Kotlin, Jetpack Compose, Room, Retrofit, Coil, and WorkManager (Android 10+ / API 29–36).
- **Strict API Isolation:** The mobile app communicates **exclusively** with [Chege-Photos-Platform](https://github.com/Niccher/Chege-Photos-Platform) via `/api/v1/` through Caddy (`:80`/`:443` in production, or `:11080`/`:11443` with `deploy-local.sh`). Never add direct connections to ML, Redis, Qdrant, MySQL, or internal MinIO ports.
- **Privacy & Sanitization:** Never commit `local.properties`, signing keystores (`*.jks`), `google-services.json`, or machine-specific JDK paths in `gradle.properties`.

## Branching & Development Workflow
This repository uses a two-branch model:
- `main` — stable release branch.
- `dev` — active integration/staging branch where all work is staged before opening a Merge/Pull Request into `main`.

1. Fork the repository and branch from `dev` (`git checkout -b feat/your-feature dev`).
2. Open the project in Android Studio and verify builds locally:
   - Build & Tests: `./gradlew assembleDebug testDebugUnitTest`
   - Docs: `python3 scripts/lint-docs.py .`
3. If modifying Room entities (`CachedPhoto.kt`, `PhotoDatabase.kt`), always increment the database version and provide an explicit `Migration`.
4. Open a Pull Request targeting **`dev`** describing your changes and test steps.

For deeper Compose guidelines and Definition of Done, see [docs/engineering/contributing.md](docs/engineering/contributing.md).
