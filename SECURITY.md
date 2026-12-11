# Security Policy

## Supported Versions

Only the latest release on the `main` branch receives security updates.

| Version | Supported |
| :--- | :---: |
| `main` (latest) | Yes |
| Older releases | No |

## Reporting a Vulnerability

**Please do not report security vulnerabilities via public GitHub issues.**

Instead, report them privately using GitHub's **Security Advisories** feature:
1. Go to the **Security** tab of this repository.
2. Click **Report a vulnerability** to open a private advisory draft.
3. Include:
   - Affected area (auth/token storage, Private Vault, Room cache, WorkManager sync, or network client)
   - Steps to reproduce or minimal proof of concept
   - Potential impact and any suggested remediation

We aim to acknowledge reports within **48 hours** and publish a fix or mitigation plan as quickly as possible.

## Mobile Security Baseline

- Never commit `local.properties`, signing keystores (`*.jks` / `*.keystore`), or personal server URLs/tokens.
- Use HTTPS (`https://chegephotos.local` or your TLS-enabled host) outside trusted local emulator/LAN testing.
- Keep all backend communication isolated to `/api/v1/` on `Chege-Photos-Platform`; never expose or connect directly to internal ML, Redis, Qdrant, MySQL, or MinIO ports.
