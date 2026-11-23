# Contributing to Chege Photos Android App

Thank you for contributing to **Chege Photos Android App**!

## Architecture & Boundaries
- **Native Client:** Built with Kotlin, Jetpack Compose, Room, Retrofit, Coil, and WorkManager (Android 10+ / API 29–36).
- **Strict API Isolation:** The mobile app communicates **exclusively** with `Chege-Photos-Platform` via `/api/v1/` over port `80` (`http://10.0.2.2` in emulator or host LAN IP). Never add direct connections to ML, Redis, Qdrant, or internal MinIO ports.
- **Privacy & Sanitization:** Never commit `local.properties`, signing keystores (`*.jks`), `google-services.json`, or machine-specific JDK paths in `gradle.properties`.

## Development Workflow
1. Fork the repository and create a feature branch (`git checkout -b feat/your-feature`).
2. Open the project in Android Studio and verify builds with `./gradlew assembleDebug testDebugUnitTest`.
3. If modifying Room entities (`CachedPhoto.kt`, `PhotoDatabase.kt`), always increment the database version and provide an explicit `Migration`.
4. Open a Pull Request describing your changes and test steps.
