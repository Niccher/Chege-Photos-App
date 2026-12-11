# Chege Photos Android App — Agent Guidelines & Ground Truth

## 1. Ground Truth Architecture
* **App Role**: Native mobile companion client built with Jetpack Compose, Room, and WorkManager.
* **Target Platforms**: Android 10+ (API level 29 to 36).
* **Backend Connection**: The app communicates **strictly with Chege Photos Platform**:
  - **Production / Standalone (`scripts/deploy.sh`)**: `http://10.0.2.2` (emulator), `https://chegephotos.local`, or host LAN IP (`http://192.168.x.x`) on standard ports `80`/`443`.
  - **Local Multi-App Dev (`scripts/deploy-local.sh`, default Slot 1 `11xxx`)**: `http://10.0.2.2:11080` (emulator), `https://chegephotos.local:11443`, or host LAN IP (`http://192.168.x.x:11080`). Quick presets are built into `ApiClient.LOCAL_DEV_PRESETS` and the in-app Server Settings UI.

## 2. Multi-Repo Boundaries (Two-Repo Arrangement)
* **Two-Repo Architecture**: Chege-Photos-App (Mobile Client) + Chege-Photos-Platform (Unified Backend Monorepo).
* **No Direct ML/Redis Connection**: The mobile client has ZERO direct network connections to the ML microservice, Redis, or the Qdrant vector engine.
* **Delegated AI Features**: All ML features (face clustering, CLIP search, smart albums) are served through WebApp REST endpoints (`/api/v1/...`).

## 3. Privacy & Sanitization
* Never commit or document absolute personal filesystem paths (e.g. personal user directories).
* Never commit machine-specific paths in `gradle.properties` (e.g. local JDK paths).
* Use `$ANDROID_HOME`, `path/to/project`, or relative paths in all examples.
