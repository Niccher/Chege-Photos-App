# Local Verification & Quality Checks

Build verification, unit tests, static analysis, and documentation checks for **Chege Photos Android App**.

> **Standard Git Repo Policy:** This repository intentionally omits `.github/` CI workflows and Dependabot configs to remain a clean, portable, provider-agnostic Git repository. Run the checks below locally before pushing to `dev` or opening a Merge Request into `main`.

---

## 1. Documentation Quality Linter

```bash
python3 scripts/lint-docs.py .
```

---

## 2. Debug Build & Unit Tests

```bash
./gradlew assembleDebug testDebugUnitTest
```

---

## 3. Android Lint & Static Analysis

```bash
./gradlew lintDebug
```
