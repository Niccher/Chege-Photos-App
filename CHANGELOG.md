# Changelog

All notable changes to the Chege Photos Android App will be documented in this file.

The format is based on [Keep a Changelog](https://keepachangelog.com/en/1.1.0/),
and this project adheres to [Semantic Versioning](https://semver.org/spec/v2.0.0.html).

---

## [1.3.0] - 2026-10-22

### Changed
- Synchronized versioning with Chege Photos Platform backend (`1.3.0`, versionCode 4).
- Verified full compatibility with PHP 8.4.27 WebApp REST API gateway (`/api/v1/`).
- Supported MinIO S3 object storage media URLs served through WebApp gateway.

### Added
- Root `VERSION` file single source of truth integration in `app/build.gradle.kts`.

---

## [1.2.0] - 2026-09-15

### Added
- Instant QR code and 6-digit numeric PIN pairing with Chege Photos WebApp.
- Background media synchronization using Android WorkManager.
- Semantic AI search, face albums, and smart categories support via WebApp REST endpoints.

---

## [1.1.0] - 2026-08-01

### Added
- Initial native Android companion client built with Jetpack Compose and Room.
- Local photo indexing and secure token-based authentication.
