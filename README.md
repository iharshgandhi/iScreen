# iScreen for Fire TV and Android TV

Created by [Harsh Gandhi](https://harshgandhi.com). iScreen receives screen mirroring, music, photos and compatible video from devices on the same network. It targets Fire TV and Android TV (API 26–35).

## Listening rooms

Choose a room in **Settings → Appearance**. These screenshots were captured on a Fire TV Stick Lite.

| Sunday Tapes | Moonlight Hi-Fi |
| --- | --- |
| ![Cassette deck and tape stacks](docs/screenshots/sunday-tapes.png) | ![Disc player and speakers beside a moonlit window](docs/screenshots/moonlight-hi-fi.png) |
| **Sunroom** | **Phosphor** |
| ![Framed artwork in the afternoon sun](docs/screenshots/sunroom.png) | ![Green spectrum visualizer](docs/screenshots/phosphor.png) |

[View the room selector](docs/screenshots/appearance.png)

## Connect

1. Open iScreen on the TV and keep it visible. Connect the sender to the same trusted network.
2. Select **iScreen** for mirroring, photos or supported video, or **iScreen Music** for audio-only playback.
3. Choose connection access in **Settings → Security & Privacy** (no remembered devices): **Ask each session** (default — D-pad TV overlay **Approve once / Decline**, no PIN), optional **Require PIN** (4-digit PIN; disables **iScreen Music**), or **Allow anyone** (explicit open). Leaving the app stops reception.

Protected content is unsupported. Playback depends on the sender, codecs and network. Direct media URLs from an Apple sender can make the TV contact external hosts (optionally via a user-configured HTTP or SOCKS5 proxy; loopback is never proxied). Diagnostic logs store always-redacted event categories with local 24-hour expiry on access and manual export cached under `cache/logs`.

See [release/](release/README.md) for the `0.0.23` QA matrix, store submission notes, privacy worksheet, migration guide, CI signing secret names, and static privacy policy (`release/privacy/index.html`, proposed for `https://harshgandhi.com/iscreen/privacy/`).

## Build and test

Use Linux or WSL with JDK 21, Android SDK 35 (`targetSdk 35`), NDK 28.2.13676358 and CMake 3.22.1. Install make, Perl, Python 3, patch and a C compiler. Clone inside Linux to preserve native patch line endings.

Version `0.0.23` (`versionCode = 23`, tag `v0.0.23`) builds both ARM ABIs (`armeabi-v7a`, `arm64-v8a`), with store package `com.harshgandhi.iscreen` and sideload `tv` package `local.iscreen.tv`. Signed release tags do not publish to stores automatically.

```bash
git clone --recurse-submodules https://github.com/iharshgandhi/iScreen.git
cd iScreen
bash app/src/test/cpp/run.sh
bash gradlew :app:testDebugUnitTest :app:lintDebug :app:assembleTv
```

The `tv` variant uses a development key (`local.iscreen.tv`). For local testing, install the built `tv` APK with `adb install -r` on a compatible Fire TV or Android TV device. Store builds use `com.harshgandhi.iscreen` and cannot upgrade in place over `local.iscreen.tv`; see [release/ownership-license-migration.md](release/ownership-license-migration.md).

## License and origin

This is a modified version of [AirPlayer by seancheung](https://github.com/seancheung/airplayer/tree/374f2545fbb0927c566921e76a03c68827dc93a1). Changes through 12 December 2026 include Fire TV packaging, original artwork, remote navigation, listening rooms, native receiver patches and playback recovery. The source is available under [GNU GPL version 3](LICENSE) without warranty. Copyright © 2026 Harsh Gandhi for the iScreen additions. Earlier contributions remain the property of their authors.

See [credits and third-party notices](app/src/main/assets/THIRD_PARTY_NOTICES.md) and **Settings → Credits**. Before distributing binaries, provide the complete corresponding source for that exact build, verify dependency notices and check distribution terms.

AirPlay is a trademark of Apple Inc. Fire TV and Fire TV Stick are trademarks of Amazon.com, Inc. or its affiliates. Android TV and Google Play are trademarks of Google LLC. All third-party trademarks belong to their respective owners. Harsh Gandhi claims no rights in them. This independent project has no affiliation with or endorsement from Apple, Amazon or Google.
