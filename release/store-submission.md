# Store Submission & Reviewer Guide (0.0.23)

## Build, Packaging & Release Signing

| Field | Amazon Appstore (Fire TV) | Google Play (Android TV) | Local Sideload (`tv`) |
| --- | --- | --- | --- |
| Application ID | `com.harshgandhi.iscreen` | `com.harshgandhi.iscreen` | `local.iscreen.tv` |
| Version | `0.0.23` (`23`) | `0.0.23` (`23`) | `0.0.23` (`23`) |
| Format | Signed release APK (or AAB per console) | Signed release AAB | Locally signed `tv` APK |
| SDK | `minSdk 26` / `targetSdk 35` / `compileSdk 35` | `minSdk 26` / `targetSdk 35` / `compileSdk 35` | Same |
| NDK | `28.2.13676358` | `28.2.13676358` | Same |
| ABIs | `armeabi-v7a`, `arm64-v8a` | `armeabi-v7a`, `arm64-v8a` | `armeabi-v7a`, `arm64-v8a` |
| 16 KB page size | Verify ELF alignment | Required for Android 15+ / Play `targetSdk 35` native libs | Verify ELF alignment |
| Signing | Release keystore via CI secrets | Play App Signing upload key via CI secrets | Development key |
| Dependency metadata | Excluded from APK and AAB | Excluded from APK and AAB | Excluded from APK and AAB |

### CI Release-Signing Secret Names

Tagging `v0.0.23` triggers signed release builds with **no publishing** (upload to Amazon Appstore and Google Play stays manual). Configure these environment secret names only in CI — never commit values:

- `ISCREEN_KEYSTORE_B64`
- `ISCREEN_STORE_PASSWORD`
- `ISCREEN_KEY_ALIAS`
- `ISCREEN_KEY_PASSWORD`
- `ISCREEN_EXPECTED_CERT_SHA256`

## Manifest Permissions & Features

- Permissions (all normal, no runtime prompts): `INTERNET`, `ACCESS_NETWORK_STATE`, `ACCESS_WIFI_STATE`, `CHANGE_WIFI_MULTICAST_STATE`.
- Optional features: `android.software.leanback` (`required="false"`), `android.hardware.touchscreen` (`required="false"`).
- `android:allowBackup="false"`; `android:usesCleartextTraffic="true"` (local LAN AirPlay/RAOP/DACP endpoints and loopback HLS playback).
- Exported entry point: `MainActivity` only (`LAUNCHER` and `LEANBACK_LAUNCHER`). `AirPlayService` and cache-only `FileProvider` (`${applicationId}.fileprovider`) are not exported.

## Listing Copy

- **App name:** `iScreen`
- **Short summary:** Local-network receiver for screen mirroring, music, photos, and compatible video from Apple devices on Fire TV and Android TV.
- **Key features:**
  - Receives screen mirroring, audio, photos, and compatible direct/HLS video on the same trusted Wi-Fi or Ethernet network.
  - Four TV listening rooms selectable by D-pad remote in **Settings → Appearance** (Sunday Tapes, Moonlight Hi-Fi, Sunroom, Phosphor).
  - Three connection modes: **Ask each session** (default — D-pad TV overlay **Approve once / Decline**, no PIN), **Require PIN** (optional 4-digit PIN), or **Allow anyone** (open). No remembered devices.
  - Separate AirPlay 2 **iScreen Music** works in **Ask each session** and **Allow anyone**; disabled under **Require PIN**.
  - Foreground-only reception: leaving iScreen stops the receiver.
  - Optional HTTP or SOCKS5 proxy for cast-video fetches (loopback is never proxied).
  - Manual redacted event-category log export with local 24-hour expiry on access.
- **Disclaimers:**
  - DRM/protected content is unsupported.
  - Direct media URLs sent by an Apple device can cause the TV to contact external hosts directly.
  - Independent project; not affiliated with or endorsed by Apple Inc., Amazon.com, Inc., or Google LLC.
  - Source code available under GNU GPL v3 at `https://github.com/iharshgandhi/iScreen`.
- **Privacy policy URL (proposed, not yet deployed):** `https://harshgandhi.com/iscreen/privacy/`
- **Contact / project website:** `https://harshgandhi.com`
- **Accounts / ads / IAP:** None.
- **Encryption note:** Uses OpenSSL 3.4.4 and AirPlay pairing cryptography for protocol interoperability; answer each store's export-compliance questions accurately for your jurisdiction.

## Reviewer Walkthrough (Apple Device)

Needs a Fire TV or Android TV device and an iPhone, iPad, or Mac on the **same trusted LAN** (AP/client isolation off). No account or login credentials are required.

1. **Launch iScreen** on the TV and confirm it shows `AirPlay ready` with the receiver name (default `iScreen`).
2. **Default `Ask each session` mode (no PIN):**
   - Open **Control Center → Screen Mirroring** on the Apple device. Confirm **`iScreen`** and **`iScreen Music`** both appear.
   - Select **`iScreen`**. Confirm the TV shows a D-pad overlay with **Approve once / Decline** (no PIN).
   - Select **Approve once** with the TV remote; confirm video and audio stream.
   - Disconnect and reconnect; confirm the prompt appears again (**no remembered devices**). Test **Decline**.
3. **Optional `Require PIN` mode:**
   - In **Settings → Security & Privacy**, choose **Require PIN**. Confirm **`iScreen Music`** disappears.
   - Connect to **`iScreen`** and enter the 4-digit PIN shown on the TV.
4. **`Allow anyone` mode (explicit open):**
   - In **Settings → Security & Privacy**, choose **Allow anyone**. Confirm **`iScreen`** and **`iScreen Music`** connect with no prompt and no PIN, with metadata, artwork, and D-pad playback controls.
   - Return to **Ask each session**.
5. **Photos & compatible video (non-DRM):**
   - Cast a non-DRM photo and, if desired, a compatible non-DRM video URL (direct URLs make the TV fetch from the remote host).
6. **Lifecycle & logs:**
   - Press **Home** on the TV remote and confirm reception stops.
   - Reopen iScreen, open **Settings → Logs**, verify **Export** opens the share sheet with a redacted event-category log file cached under `cache/logs`, and verify **Clear** empties logs.

> [!IMPORTANT]
> If a review lab isolates LAN multicast/mDNS, include a reviewer note explaining that AirPlay discovery requires same-subnet Wi-Fi or Ethernet without client isolation. No cloud relay exists.

## Launcher Assets

- **Square icon (`app/src/main/res/drawable-nodpi/launcher.png`):** 1:1 aspect ratio (`android:icon`, `android:roundIcon`, activity/intent-filter icon).
- **TV wide banner (`app/src/main/res/drawable-nodpi/launcher_banner.png`):** 16:9 aspect ratio (`android:banner` on application and `MainActivity`).
- **Automated check:** `checkLauncherArtwork` validates aspect ratios, opaque teal edge borders, and artwork reaching top/bottom edges.
- **Console assets:** Capture store screenshots from `0.0.23` once physical QA runs.
