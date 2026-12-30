# Ownership, License, Source Distribution & Migration (0.0.23)

## Ownership & Attribution

- **iScreen additions:** Copyright © 2026 Harsh Gandhi (`https://harshgandhi.com`).
- **Upstream base:** Modified version of [seancheung/airplayer](https://github.com/seancheung/airplayer/tree/374f2545fbb0927c566921e76a03c68827dc93a1). Earlier contributions remain the property of their respective authors.
- **In-app notices:** [app/src/main/assets/THIRD_PARTY_NOTICES.md](../app/src/main/assets/THIRD_PARTY_NOTICES.md) and **Settings → Credits**.
- **Trademarks:** AirPlay, Apple, iPhone, iPad, and Mac are trademarks of Apple Inc. Amazon, Fire TV, and Fire TV Stick are trademarks of Amazon.com, Inc. or its affiliates. Android TV and Google Play are trademarks of Google LLC. All third-party trademarks belong to their respective owners. Harsh Gandhi claims no rights in them; iScreen is independent and not affiliated with or endorsed by those companies.

## Open-Source Components

- **iScreen / AirPlayer / UxPlay (with `app/src/main/cpp/patches/`):** GNU GPL v3 (includes notices for RPiPlay, ShairPlay, AirplayServer, PlayFair).
- **libplist:** LGPL 2.1+ (includes MIT-licensed jsmn).
- **llhttp, csrp, openssl-cmake:** MIT.
- **Apple ALAC reference decoder & OpenSSL 3.4.4:** Apache License 2.0.
- **App libraries:** Kotlin/coroutines, AndroidX (Core, Compose, Lifecycle, DataStore, Media, Media3/ExoPlayer), Dagger/Hilt, OkHttp, `dd-plist`.

## GPLv3 Complete Corresponding Source Checklist

For every distributed `0.0.23` binary (store APK/AAB or sideload `tv` APK), provide complete corresponding source for that exact build:

- [ ] Signed git tag `v0.0.23` matching the exact binary built (no automatic publishing).
- [ ] Exact pinned commits for submodules: `UxPlay`, `libplist`, `openssl-cmake`, `alac`.
- [ ] All native patches under `app/src/main/cpp/patches/`, CMake/Gradle build files, and Gradle wrapper.
- [ ] Exact toolchain versions (`JDK 21`, `SDK 35`, `NDK 28.2.13676358`, `CMake 3.22.1`, OpenSSL `3.4.4`, `make`, Perl, Python 3, `patch`, C compiler) and build instructions.
- [ ] `LICENSE`, third-party license texts, `THIRD_PARTY_NOTICES.md`, and **Settings → Credits** verified against `0.0.23`.
- [ ] Direct link to tag `v0.0.23` at `https://github.com/iharshgandhi/iScreen` (or equivalent written offer).

## Migration: Sideload (`local.iscreen.tv`) → Store (`com.harshgandhi.iscreen`)

The sideload `tv` build and store build use **different package IDs and different signing keys**:

| Aspect | Behavior |
| --- | --- |
| In-place upgrade | **Not possible.** Android treats them as separate apps. |
| Coexistence | Both can be installed together, but must **not** listen on port `7000` at the same time (port conflict and duplicate mDNS name). |
| Settings & data transfer | **None.** Cloud backup is disabled and storage is isolated per package ID. |
| User steps | 1. Install `com.harshgandhi.iscreen` (or uninstall `local.iscreen.tv` first).<br>2. Close or uninstall `local.iscreen.tv` so only one receiver binds port `7000`.<br>3. Re-enter any custom receiver name, listening room, or proxy settings.<br>4. Note the default **Ask each session** TV approval prompt (**Approve once / Decline**, no PIN by default). |
| Signing keys | Store builds use CI release-signing secrets (`ISCREEN_KEYSTORE_B64`, `ISCREEN_STORE_PASSWORD`, `ISCREEN_KEY_ALIAS`, `ISCREEN_KEY_PASSWORD`, `ISCREEN_EXPECTED_CERT_SHA256`), separate from the dev key used by `local.iscreen.tv`. |
