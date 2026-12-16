# WiFiX – Internet Speed & Network Optimisation Suite

Production-grade native Android networking suite built with Kotlin, Jetpack Compose (Material 3 Glassmorphism), Coroutines/Flow, OkHttp, Room, DataStore, WorkManager, Android ConnectivityManager, WebView, and Android VpnService.

## Implemented Phases
- **Phase 1:** Real-time Dual-Path `ConnectivityManager` telemetry (Wi-Fi 2.4/5/6 GHz + 4G/5G cellular), live `TrafficStats` bandwidth sparkline (Mbps & MB/s), TCP latency/jitter/loss probe, and Glassmorphism UI shell.
- **Phase 2:** Multi-stream HTTPS Speed Test Laboratory, loaded-latency Bufferbloat grading (`A+`–`F`), Room speed history database, ISP plan verification, and ISP complaint/CSV report export.
- **Phase 3:** Complete Multi-Threaded Parallel Download Engine with HTTP `Range` probing, explicit fallback for non-range servers, `ETag`/`Last-Modified` resume validation, Room segment persistence, SHA-256 integrity verification, WorkManager scheduling, Mobile Data consent guard, and Android 10–15 `dataSync` Foreground Service.
- **Phase 4:** True Multi-Network Wi-Fi + Mobile Data Download Bonding (`DualNetworkAcquisitionManager` + dynamic work-stealing segment queue + automatic cross-network failover), independent Wi-Fi vs Mobile Data path benchmarking, Android Keystore AES-256-GCM encrypted credential storage, optional `WiFiXBondingVpnService`, and a complete zero-dependency Go Relay Server (`server/wifix-bonding-relay/`).
- **Phase 5:** Built-in Private Browser (Android WebView) with maintained Ad & Tracker Filter Lists (Adblock Plus & Hosts parser + live HTTPS updates), multi-tab + private browsing isolation, strict TLS certificate enforcement, search engine selection, cookie & Room browsing history controls, and download interception into WiFiX Downloader.
- **Phase 6:** Advanced Wi-Fi Optimisation (2.4/5/6 GHz channel congestion bar chart & recommendation, gateway vs ISP diagnostics, Room Wi-Fi performance history), Mobile Data Diagnostics & Wi-Fi vs Mobile switching advisor, RFC 1035 Smart DNS Benchmarker + Android Private DNS helper, and Authorized OpenWrt (`ubus`) Router Manager with compatibility detection, Gaming/Balanced/Personal Priority SQM profiles, per-device limits, Keystore-encrypted credentials, and automatic Backup & Rollback.

## Automated Build (Phone-Only GitHub Actions)
Push to `main` to trigger `.github/workflows/android-ci.yml`, which runs all 7 Android unit test suites and Go relay server tests, then builds the downloadable debug APK.
