# iScreen 0.0.23 Release Documentation

QA, store submission, privacy, licensing, signing, and migration pack for iScreen `0.0.23` (`versionCode = 23`). No store uploads or privacy-page deployments are performed by these documents.

## Documents

- [store-submission.md](store-submission.md) — Amazon Appstore and Google Play metadata, CI release-signing secret names, Apple-device reviewer walkthrough, and launcher notes.
- [privacy-worksheet.md](privacy-worksheet.md) — Store privacy-form data-flow worksheet.
- [ownership-license-migration.md](ownership-license-migration.md) — Ownership, GPLv3 source distribution, third-party notices, trademarks, and sideload-to-store migration.
- [qa-matrix.md](qa-matrix.md) — Pending physical-device QA matrix across Fire TV, Android TV, both ARM ABIs, 16 KB page size, PIN/session modes, logs, proxy, direct URLs, and launcher.
- [privacy/index.html](privacy/index.html) — Ready-to-host static accessible HTML privacy policy for proposed URL `https://harshgandhi.com/iscreen/privacy/` (effective 28 Dec 2026; not yet deployed).

## Release Summary

| Item | Value |
| --- | --- |
| Version | `0.0.23` (`versionCode = 23`), tag `v0.0.23` |
| Store package ID | `com.harshgandhi.iscreen` |
| Sideload `tv` package ID | `local.iscreen.tv` |
| Platforms | Fire TV / Android TV (`minSdk 26`, `compileSdk 35`, `targetSdk 35`) |
| NDK / ABIs | `28.2.13676358` — `armeabi-v7a`, `arm64-v8a` |
| Connection access | Three choices: **Ask each session** (default — D-pad TV overlay **Approve once / Decline**, no PIN), **Require PIN** (optional 4-digit PIN), or **Allow anyone** (open). No remembered devices |
| AirPlay 2 music | Supported in **Ask each session** and **Allow anyone**; disabled under **Require PIN** |
| Diagnostic logs | Always redacted event categories, local 24-hour expiry on access, manual export cached under `cache/logs` |
| Signing / publishing | Tag `v0.0.23` produces signed release artifacts via CI secrets with no automatic store publishing |
| Physical QA | Pending |
