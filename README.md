# WiFiX — Internet Speed & Network Optimisation Suite

![Version](https://img.shields.io/badge/version-1.0.0-3B82F6?style=flat-square)
![Platform](https://img.shields.io/badge/Android-10%2B%20(API%2029%2B)-10B981?style=flat-square)
![Kotlin](https://img.shields.io/badge/Kotlin-2.0%20%7C%20Compose%20M3-8B5CF6?style=flat-square)
![Relay](https://img.shields.io/badge/Bonding%20Relay-Go%201.22-00ADD8?style=flat-square)

**WiFiX** is a native Android networking, diagnostics, and download acceleration suite built with Kotlin, Jetpack Compose (Material 3 Glassmorphism), Coroutines/Flow, OkHttp, Room, DataStore, WorkManager, and Android networking APIs. Every feature is backed by real OS telemetry and genuine network protocols—no simulated boosters or placeholder controls.

---

## Key Features

### 1. Live Telemetry Dashboard
* Real-time dual-path monitoring for **Wi-Fi (2.4 / 5 / 6 GHz)** and **Mobile Data (4G / 5G)** via `ConnectivityManager`.
* Live `TrafficStats` bandwidth sparkline displaying both **Mbps** and **MB/s**.
* On-demand **TCP latency, jitter, packet loss, and stability score** probes bound to the active network handle.

### 2. Speed Test Laboratory & ISP Verification
* Multi-stream HTTPS download and upload benchmarking (Cloudflare Edge, Hetzner mirrors, or custom HTTPS endpoints).
* Concurrent loaded-latency **Bufferbloat grading (`A+` to `F`)**, DNS lookup timing, and consistency scoring.
* Persistent Room test history with **Subscribed ISP Plan** comparison, Peak vs. Off-Peak analysis, Wi-Fi vs. Mobile averages, and one-tap **ISP Complaint Report** and **CSV** export.

### 3. Parallel Download Engine
* Probes `HEAD` and `Range: bytes=0-0` to split supported files into **2–8 parallel `RandomAccessFile` segments**, with transparent fallback for single-stream servers.
* Validates `ETag` / `Last-Modified` on resume, persists byte offsets across app restarts, and verifies **SHA-256** checksums.
* Includes **WorkManager** delayed/Wi-Fi-only scheduling, a **Mobile Data Consent Guard**, and an Android 10–15 `dataSync` foreground notification.

### 4. Multi-Network Bonding & Optional Go Relay
* **Direct Bonded Downloads (No Server Required):** Acquires simultaneous Wi-Fi and Mobile Data handles (`ConnectivityManager.requestNetwork`), benchmarks both interfaces, and pulls HTTP Range chunks through a shared work-stealing queue with automatic cross-network failover.
* **Optional Whole-Device Relay VPN:** `WiFiXBondingVpnService` authenticates UDP packets with 128-bit truncated **HMAC-SHA256** and multiplexes IPv4 traffic across Wi-Fi and Cellular to your self-hosted Go relay server (`server/wifix-bonding-relay/`).

### 5. Hardware-Accelerated Private Browser
* Built-in Adblock Plus (`||domain^`) and Hosts (`0.0.0.0`) ad/tracker blocker with one-tap live HTTPS updates from **Peter Lowe** and **StevenBlack** lists.
* Multi-tab browsing with isolated **Private Tabs** (no history, no disk cache, automatic cookie/storage wipe on close).
* Performance-tuned with hardware acceleration, automatic background tab pausing, a 2-tab warm RAM cap, and a built-in **Cache Manager** (35 MB auto-trim on launch).
* Strict TLS enforcement for public websites, explicit session-only consent prompts for local RFC 1918 self-signed router certificates, and download handoff to the WiFiX Downloader.

### 6. Wi-Fi Optimisation, Smart DNS & Router Manager
* **Wi-Fi Analyzer:** 2.4 / 5 / 6 GHz channel congestion bar chart, cleanest channel recommendation (`1`, `6`, `11` on 2.4 GHz), and separate **Router Gateway vs. Internet** latency diagnostics with Room history.
* **Smart DNS Benchmarker:** Sends uncached RFC 1035 UDP port 53 queries to rank System DNS, Cloudflare, Google, Quad9, AdGuard, OpenDNS, and Mullvad, with one-tap Private DNS hostname copy.
* **Authorized Router Manager:** Restricted strictly to RFC 1918 local gateways with Android Keystore credentials. Supports **OpenWrt (`ubus`)** SQM profiles (`CAKE` / `FQ-CoDel`), per-device rate limits, and automatic **Backup & Rollback**. Automatically detects stock ISP, Jio, MiWiFi, AsusWRT, and MikroTik gateways as Read-Only with direct portal launch buttons.

### 7. AI Network Doctor & Smart Automation
* Telemetry-grounded diagnostics isolating **Wi-Fi signal/channel issues**, **router bufferbloat**, **ISP under-delivery**, **DNS failures**, and **local congestion**—with explicit user confirmation required before applying any action.
* Six configurable **Smart Profiles** (*Balanced*, *Gaming*, *Download*, *Streaming Stability*, *Work Priority*, *Personal Priority*), daily WorkManager schedule rules, 15-minute background outage alerts, and 24-hour per-app bandwidth usage via `NetworkStatsManager`.

### 8. Security & Privacy Architecture
* **Mandatory Terms & Conditions Gate** on first launch.
* **Android Keystore (AES-256-GCM)** encryption for router passwords and relay tokens—zero hardcoded secrets.
* **100% On-Device Storage** (`android:allowBackup="false"`), zero analytics or third-party tracking SDKs, and one-tap **Wipe Saved Data** in Settings.

---

## Installation Guide (Android)

### Requirements
* **OS:** Android 10 (API 29) or higher
* **Storage:** ~15 MB free space (APK size: ~3.65 MB)

### Step-by-Step Install
1. Open the [**Releases**](https://github.com/shahalamlaskarofficial/WiFiX/releases/latest) page and download **`WiFiX-v1.0.0-release.apk`**.
   > *Use `WiFiX-v1.0.0-release.apk` (R8-optimized & signed). Only download `WiFiX-v1.0.0-debug.apk` if you are debugging with Android Studio/ADB.*
2. If you previously installed a beta/debug build of WiFiX, uninstall it first via **Android Settings → Apps → WiFiX → Uninstall** to avoid duplicate icons or signature conflicts.
3. Open your Downloads folder and tap **`WiFiX-v1.0.0-release.apk`**.
4. If prompted by Android, tap **Settings → Allow from this source** for your browser/file manager, then tap **Install**.
5. Launch **WiFiX**, read and check **I have read and accept the Terms & Conditions**, and tap **Accept & Continue**.

### Permissions Setup (Inside WiFiX)
| Permission | Why WiFiX Requests It | Required? |
| :--- | :--- | :--- |
| **Fine Location** | Required by Android to read Wi-Fi SSID, band, and nearby channel scan results. | Recommended |
| **Phone State** | Detects cellular radio generation (`4G LTE` / `5G NR`). | Recommended |
| **Notifications** | Shows live download progress, bonding VPN status, and outage alerts. | Recommended |
| **Usage Access** | Optional—enables 24-hour per-app Wi-Fi/Mobile bandwidth breakdown in AI Doctor. | Optional |
| **VPN Consent** | Prompted only if you start the optional Relay Bonding VPN tunnel. | Optional |

---

## Optional: Self-Hosting the Go Bonding Relay Server

Direct multi-network downloads (`Wi-Fi + Mobile`) work without a server for HTTP Range files. Deploy the Go relay only if you want whole-device VPN bonding across Wi-Fi and Cellular:

1. Provision a Linux VPS (Ubuntu/Debian) with Docker and open **UDP port `51880`**.
2. Clone the repository and deploy:
   ```bash
   git clone [https://github.com/shahalamlaskarofficial/WiFiX.git](https://github.com/shahalamlaskarofficial/WiFiX.git)
   cd WiFiX/server/wifix-bonding-relay
   export WIFIX_RELAY_TOKEN="$(openssl rand -hex 24)"
   echo "Save this token: $WIFIX_RELAY_TOKEN"
   sudo -E bash deploy.sh
   ```
3. In **WiFiX → Network Bonding → Relay VPN Bonding**, tap the edit icon, enter your VPS IP, port `51880`, and your `WIFIX_RELAY_TOKEN`, tap **Test Relay**, then tap **Start Tunnel**.

---

## Building from Source

WiFiX builds automatically via **GitHub Actions** (`.github/workflows/android-ci.yml`) with zero local PC setup required:
* Runs all 9 Android JVM unit test suites (`gradle testDebugUnitTest`).
* Runs `go vet`, `go test`, and `go build` on `server/wifix-bonding-relay`.
* Compiles and signs `WiFiX-v1.0.0-release.apk` (`gradle assembleRelease`) and publishes it to GitHub Releases.

To sign release builds with a permanent keystore across future updates, add these secrets under **Repository Settings → Secrets and variables → Actions**:
* `WIFIX_KEYSTORE_BASE64`
* `WIFIX_STORE_PASSWORD`
* `WIFIX_KEY_ALIAS`
* `WIFIX_KEY_PASSWORD`

---

## Documentation
* [Architecture Overview](docs/ARCHITECTURE.md)
* [Protocols & Relay Wire Spec](docs/API_AND_PROTOCOLS.md)
* [Security & Privacy Audit](docs/SECURITY_AUDIT.md)
* [Testing & QA Matrix](docs/TESTING_AND_QA.md)

---

## Developer
* **Name:** Shahalam Laskar
* **Email:** [shahalamlaskar.official@gmail.com](mailto:shahalamlaskar.official@gmail.com)
* **GitHub:** [github.com/shahalamlaskarofficial](https://github.com/shahalamlaskarofficial)
