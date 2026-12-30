# Device & QA Matrix (0.0.23 — Physical QA Pending)

`0.0.23` (`versionCode = 23`, tag `v0.0.23`) targets both ARM ABIs (`armeabi-v7a`, `arm64-v8a`), `NDK 28.2.13676358`, and `targetSdk 35`. Physical QA remains **Pending**; do not mark any item passed without recorded device/ABI/build evidence.

## Release Artifact Verification

| ID | Check | Target | Status |
| --- | --- | --- | --- |
| B-01 | Version & IDs | Store: `com.harshgandhi.iscreen` (`0.0.23`/`23`); sideload `tv`: `local.iscreen.tv` (`0.0.23`/`23`) | Pending |
| B-02 | Signed tag build (no publish) | Tag `v0.0.23` signed via `ISCREEN_KEYSTORE_B64`, `ISCREEN_STORE_PASSWORD`, `ISCREEN_KEY_ALIAS`, `ISCREEN_KEY_PASSWORD`, `ISCREEN_EXPECTED_CERT_SHA256`; confirm no auto-publish | Pending |
| B-03 | Toolchain & ABIs | `NDK 28.2.13676358`, `targetSdk 35`, `compileSdk 35`, `minSdk 26`, both `armeabi-v7a` and `arm64-v8a` | Pending |
| B-04 | 16 KB ELF alignment | Verify all `.so` files in `arm64-v8a` (and `armeabi-v7a`) APK/AAB have `LOAD` alignment `>= 0x4000` (16384 bytes) and zip alignment passes | Pending |
| B-05 | Native & Kotlin checks | `app/src/test/cpp/run.sh`, `:app:testDebugUnitTest`, `:app:lintDebug`, `checkLauncherArtwork` | Pending |
| B-06 | Packaging & manifest | Dependency metadata excluded; only 4 normal permissions; `allowBackup="false"`; `MainActivity` only exported; `FileProvider` cache-only | Pending |

## Device Matrix

| Device Profile | OS / API | ABI | Form Factor | Status |
| --- | --- | --- | --- | --- |
| Fire TV Stick Lite | Fire OS 7 (API 28) | `armeabi-v7a` | TV HDMI stick | Pending |
| Fire TV Stick 4K / Max | Fire OS 7 / 8 | `arm64-v8a` or `armeabi-v7a` | TV HDMI stick | Pending |
| Android TV / Google TV | Android 11–14 (API 30–34) | `arm64-v8a` | TV box / dongle | Pending |
| Android 15 TV (16 KB pages) | Android 15 (API 35) | `arm64-v8a` (16 KB pages) | Emulator or device | Pending |
| Apple senders | iPhone, iPad, Mac | Apple Silicon / Intel | Same LAN | Pending |

## Functional, Security & Privacy Checks

### Connection Access (3 Modes)
- [ ] **Q-01 (Pending) Ask each session (default, no PIN):** Fresh install defaults to **Ask each session**; connecting triggers a D-pad TV overlay (**Approve once / Decline**) with no PIN. **Approve once** connects; **Decline** rejects.
- [ ] **Q-02 (Pending) Music in Ask & Allow anyone:** Separate AirPlay 2 **`iScreen Music`** is available in **Ask each session** and **Allow anyone**.
- [ ] **Q-03 (Pending) Require PIN (optional):** Switching to **Require PIN** prompts for a 4-digit PIN (wrong rejected, valid connects, clears on disconnect/cancel) and disables/hides **`iScreen Music`**.
- [ ] **Q-04 (Pending) Allow anyone (explicit open):** Connects to **`iScreen`** and **`iScreen Music`** with no prompt and no PIN.
- [ ] **Q-05 (Pending) No remembered devices:** Reconnecting from the same Apple sender prompts again in **Ask each session** and **Require PIN**; no remember-device option exists.
- [ ] **Q-06 (Pending) Preemption & stop confirmation:** `Allow new connections` matches its label; Back while casting prompts to end session.

### Media, Direct URLs & Proxy
- [ ] **Q-07 (Pending) Mirroring:** iPhone, iPad, and Mac mirroring (H.264 / H.265), rotation, aspect ratio, audio sync, decoder modes.
- [ ] **Q-08 (Pending) Audio & rooms:** RAOP and AirPlay 2 music playback, cover art, metadata, progress, D-pad DACP controls, and all 4 listening rooms.
- [ ] **Q-09 (Pending) Mode switching:** Transitions between `iScreen Music`, mirroring, photos, and direct/HLS video without audio overlap.
- [ ] **Q-10 (Pending) Photos:** Single photo and cached slideshow display/clear cleanly; oversized images rejected gracefully.
- [ ] **Q-11 (Pending) Direct URLs & HLS:** Compatible non-DRM direct/HLS video plays with seek/rate controls; unsafe URLs rejected; external-host behavior confirmed.
- [ ] **Q-12 (Pending) Optional proxy:** HTTP and SOCKS5 proxy route external cast-video traffic while loopback (`localhost`, `127.0.0.1`, `::1`) is never proxied.
- [ ] **Q-13 (Pending) DRM handling:** Protected content fails gracefully without crashing.

### Redacted Logs & Retention
- [ ] **Q-14 (Pending) Always-redacted export:** **Settings → Logs → Export** stages a redacted event-category log file under `cache/logs` and opens the share sheet; inspect exported file to confirm no PINs, pairing secrets, full URLs, tokens, or personal identifiers appear.
- [ ] **Q-15 (Pending) Local 24h expiry on access:** Verify entries older than 24 hours expire on access and **Clear** removes stored logs immediately.
- [ ] **Q-16 (Pending) Native logs suppressed:** Confirm `logcat` does not leak pairing keys, PINs, or private URLs during casting.

### Launcher, Accessibility & Migration
- [ ] **Q-17 (Pending) Launcher & banner:** Crisp square icon and 16:9 TV banner on Fire TV and Android TV home screens.
- [ ] **Q-18 (Pending) D-pad navigation:** Complete remote-only navigation with clear focus states; Settings opens without popping the keyboard.
- [ ] **Q-19 (Pending) Overscan & legibility:** Safe-area margins verified on 1080p and 4K displays.
- [ ] **Q-20 (Pending) Power & foreground-stop:** Screen stays awake only during active media; paused audio/HLS allows sleep; pressing Home stops reception.
- [ ] **Q-21 (Pending) Accessibility:** Control labels work with screen readers; `release/privacy/index.html` passes keyboard navigation, 200% zoom, contrast, and screen-reader checks.
- [ ] **Q-22 (Pending) 16 KB runtime test:** Install `com.harshgandhi.iscreen` (`arm64-v8a`) on Android 15 16 KB page-size environment; launch and cast video + audio cleanly.
- [ ] **Q-23 (Pending) Sideload coexistence & migration:** Confirm `local.iscreen.tv` and `com.harshgandhi.iscreen` stay isolated, port `7000` conflict behavior is documented, and uninstall leaves no leftover data.
- [ ] **Q-24 (Pending) Credits & source tag:** **Settings → Credits** matches `THIRD_PARTY_NOTICES.md` and signed tag `v0.0.23`.
