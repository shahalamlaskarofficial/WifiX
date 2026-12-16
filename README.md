# WiFiX – Internet Speed & Network Optimisation Suite

Production-grade native Android networking suite built with Kotlin, Jetpack Compose (Material 3 Glassmorphism), Coroutines/Flow, OkHttp, Room, DataStore, WorkManager, Android ConnectivityManager, WebView, NetworkStatsManager, and Android VpnService.

## Implemented Phases
- **Phase 1:** Dual-Path `ConnectivityManager` telemetry (Wi-Fi 2.4/5/6 GHz + 4G/5G), live `TrafficStats` bandwidth sparkline (Mbps & MB/s), TCP latency/jitter/loss probe, and Glassmorphism UI.
- **Phase 2:** Multi-stream HTTPS Speed Test Laboratory, loaded-latency Bufferbloat grading (`A+`–`F`), Room history, ISP plan verification, and ISP complaint/CSV report export.
- **Phase 3:** Multi-Threaded Parallel Download Engine with HTTP `Range` probing, fallback for non-range servers, `ETag`/`Last-Modified` resume validation, Room segment persistence, SHA-256 verification, WorkManager scheduling, Mobile Data consent guard, and `dataSync` Foreground Service.
- **Phase 4:** Simultaneous Wi-Fi + Mobile Data Download Bonding (`DualNetworkAcquisitionManager` + work-stealing segment queue + failover), independent dual-path benchmarking, Android Keystore AES-256-GCM credential storage, optional `WiFiXBondingVpnService`, and zero-dependency Go Relay Server (`server/wifix-bonding-relay/`).
- **Phase 5:** Integrated Private Browser (WebView) with maintained Ad & Tracker Filter Lists, multi-tab + private isolation, strict TLS enforcement, cookie & Room history controls, and download interception.
- **Phase 6:** 2.4/5/6 GHz Wi-Fi Channel Congestion Analyzer, Gateway vs ISP Diagnostics, Room Wi-Fi History, RFC 1035 Smart DNS Benchmarker, Mobile Data comparison, and Authorized Router Manager (OpenWrt `ubus` SQM + Backup/Rollback, Xiaomi MiWiFi, JioFiber/AirFiber, MikroTik, AsusWRT, and built-in Router Web Portal launcher).
- **Phase 7:** AI Network Doctor (telemetry-grounded bottleneck isolation & user-approved optimisation actions), Smart Automation Profiles (`Gaming`, `Download`, `Balanced`, `Streaming Stability`, `Work Priority`, `Personal Priority`), WorkManager daily scheduling & background health/outage alerts, and 24-hour Per-App `NetworkStatsManager` bandwidth monitoring.
