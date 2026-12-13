# iScreen for Fire TV

Created by [Harsh Gandhi](https://harshgandhi.com). iScreen receives screen mirroring, music, photos and compatible video from devices on the same network. It targets Fire TV Stick Lite running Fire OS 7.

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
2. Select **iScreen** for screen mirroring, photos or supported video. With PIN protection off, **iScreen Music** also appears as an audio-only destination.
3. Use **Settings → Server** to enable a PIN. The default is off. Leaving the app stops reception.

Protected content is unsupported. Playback depends on the sender, codecs and network. Direct media URLs can make the TV contact external hosts.

## Build and test

Use Linux or WSL with JDK 21, Android SDK 35, NDK 27.0.12077973 and CMake 3.22.1. Install make, Perl, Python 3, patch and a C compiler. Clone inside Linux to preserve native patch line endings.

```bash
git clone --recurse-submodules https://github.com/iharshgandhi/iScreen.git
cd iScreen
bash app/src/test/cpp/run.sh
bash gradlew :app:testDebugUnitTest :app:lintDebug :app:assembleTv
```

The `tv` variant uses a development key. For local testing, install `app/build/outputs/apk/tv/app-tv.apk` with `adb install -r` on a compatible Fire TV Stick.

## License and origin

This is a modified version of [AirPlayer by seancheung](https://github.com/seancheung/airplayer/tree/374f2545fbb0927c566921e76a03c68827dc93a1). Changes through 12 December 2026 include Fire TV packaging, original artwork, remote navigation, listening rooms, native receiver patches and playback recovery. The source is available under [GNU GPL version 3](LICENSE) without warranty. Copyright © 2026 Harsh Gandhi for the iScreen additions. Earlier contributions remain the property of their authors.

See [credits and third-party notices](app/src/main/assets/THIRD_PARTY_NOTICES.md) and **Settings → Credits**. Before distributing binaries, provide the complete corresponding source for that exact build, verify dependency notices and check distribution terms.

AirPlay is a trademark of Apple Inc. Fire TV and Fire TV Stick are trademarks of Amazon.com, Inc. or its affiliates. All third-party trademarks belong to their respective owners. Harsh Gandhi claims no rights in them. This independent project has no affiliation with or endorsement from Apple or Amazon.
