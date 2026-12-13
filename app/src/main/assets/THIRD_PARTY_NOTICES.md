# iScreen credits and license notices

iScreen was created by [Harsh Gandhi](https://harshgandhi.com). Copyright © 2026 Harsh Gandhi for the iScreen additions. The original authors retain their rights in their contributions.

This is a modified version of [seancheung/AirPlayer](https://github.com/seancheung/airplayer/tree/374f2545fbb0927c566921e76a03c68827dc93a1). Changes through 12 December 2026 include Fire TV packaging, artwork and remote navigation, listening rooms, receiver lifecycle, native protocol patches, playback recovery and tests. The patches under app/src/main/cpp/patches modify the UxPlay build copy. See the repository history for individual changes.

You can redistribute and modify iScreen under the GNU General Public License version 3. There is no warranty to the extent permitted by law. See LICENSE at the root of https://github.com/iharshgandhi/iScreen. Component licenses and original attribution notices remain in effect.

## Components

- AirPlayer by seancheung and contributors and the Android UxPlay fork build on FDH2/UxPlay (GPLv3). UxPlay includes contributions from RPiPlay, ShairPlay, AirplayServer and EstebanKubata's PlayFair. See the pinned UxPlay README and source headers for the individual GPL and LGPL terms.
- llhttp by Fedor Indutny and csrp by Tom Cocagne are included in UxPlay under MIT terms.
- libplist by Nikias Bassen, Martin Szulecki, Zach C. and contributors uses LGPL 2.1 or later. It includes the MIT-licensed jsmn parser by Serge A. Zaitsev.
- Apple Lossless Audio Codec, copyright © 2011 Apple Inc., and OpenSSL 3.4.4 by the OpenSSL Project use Apache License 2.0. The ViaDuck Project's openssl-cmake build helper uses the MIT license.
- The app uses Kotlin and coroutines, AndroidX (including Compose and Media3), Dagger/Hilt, OkHttp and dd-plist. See app/build.gradle.kts and gradle/libs.versions.toml for dependency declarations.

The licenses folder contains GPLv3, LGPL 2.1, Apache 2.0 and the listed MIT notices. For pinned native sources and their notices, clone with submodules as described in the README.

## Trademarks

AirPlay, Apple, iPhone, iPad and Mac are trademarks of Apple Inc. Amazon, Fire TV and Fire TV Stick are trademarks of Amazon.com, Inc. or its affiliates. All third-party trademarks belong to their respective owners. Harsh Gandhi claims no rights in those marks. iScreen is independent and is neither affiliated with nor endorsed by those companies.
