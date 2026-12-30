# Privacy Form Data-Flow Worksheet (0.0.23)

Use this worksheet for Google Play **Data safety** and Amazon Appstore privacy disclosures. Declare only verified behavior; make no unsupported certifications or claims.

## Overview

- **Developer servers, accounts, ads, analytics, crash SDKs:** None.
- **Cloud backup:** Disabled (`android:allowBackup="false"`).
- **Network flows:** Local LAN AirPlay/RAOP/DACP discovery and media reception. Outbound traffic occurs only when (a) a sender supplies a direct HTTP/HTTPS media URL (optionally through a user-configured proxy), or (b) the user manually exports a log via the Android share sheet.

## Data Flows

| Data / Artifact | Source | Destination | Stored Locally? | Retention / Deletion | Developer Collection? |
| --- | --- | --- | --- | --- | --- |
| mDNS advertisement (`_raop._tcp`, `_airplay._tcp`) | Receiver name, port, local NIC MAC (or fallback ID) | Local LAN multicast | Receiver name in private app preferences | Until changed, cleared, or uninstalled | No |
| Pairing key (`airplay.pem`) | Generated on device | App-private storage | Yes | Until app data cleared or uninstalled | No |
| Session approval / optional PIN | D-pad TV overlay (**Approve once / Decline**) in **Ask each session** (default, no PIN); optional 4-digit PIN in **Require PIN**; none in **Allow anyone** | Shown on TV UI; PIN verified over LAN when enabled | Not saved as remembered device | Cleared on disconnect or stop | No |
| Sender control metadata (IP, DACP ID, remote token) | AirPlay sender on LAN | In memory for local playback controls | No persistent device list | Cleared on disconnect or stop | No |
| Streamed media, metadata, album art, photos | AirPlay sender on LAN | Decoded/rendered in memory (small bounded photo cache) | Not saved to disk | Cleared on stop or app exit | No |
| Direct media URLs (`http`/`https`) | AirPlay sender | TV fetches from remote host (or user-configured HTTP/SOCKS5 proxy; loopback bypassed) | Not persisted | Session only | No (remote host receives TV request) |
| Proxy settings (type, host, port) | User input in Settings | Private app preferences | Yes | Until changed, cleared, or uninstalled | No |
| Diagnostic logs | App events recorded as **redacted event categories** | Local private storage; manual export staged in `cache/logs` | Yes | Local **24-hour expiry on access**; manual Clear in **Settings → Logs** | Only if user manually shares exported file |
| Native formatted logs | Native receiver layer | Suppressed | No | N/A | No |
| Optional developer debug stats | Manual toggle (default off) | Android `logcat` | System log buffer only | OS-managed | No |

## Direct URLs & Optional Proxy

- When an Apple device casts a **direct media URL**, the TV requests that external `http://` or `https://` URL directly. The destination host receives the TV's IP address, URL path, and standard HTTP headers under that host's own privacy policy.
- With **Video proxy** enabled (HTTP or SOCKS5), cast-video network fetches route through the configured proxy host and port. Loopback targets (`localhost`, `127.0.0.1`, `::1`) are never proxied.

## Store Questionnaire Notes

| Question Area | Grounded Answer | Note |
| --- | --- | --- |
| Does the developer collect or share user data? | **No.** No developer backend, telemetry, ads, or crash SDKs. | Re-confirm merged manifest/dependencies for final release artifact. |
| Is all traffic encrypted in transit? | **Mixed by design:** AirPlay 2 pair-setup encrypts its control channel; some local LAN AirPlay/DACP HTTP is cleartext; external direct URLs use whatever scheme (`http`/`https`) the sender supplies. | Do not claim all traffic is encrypted if forms ask about every network flow. |
| How can users delete data? | **Settings → Logs → Clear** deletes logs immediately; logs also expire locally after 24 hours on access. Clearing app storage or uninstalling deletes all preferences, pairing keys, and logs. | Documented in [privacy/index.html](privacy/index.html). |
| Privacy policy URL & contact | Proposed URL: `https://harshgandhi.com/iscreen/privacy/` (not yet deployed). Contact: `https://harshgandhi.com`. | Host the HTML page before submitting store forms. |
| Effective date | `28 Dec 2026` | Matches [privacy/index.html](privacy/index.html). |
