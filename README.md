# WiFiX – Internet Speed & Network Optimisation Suite (`v1.0.0`)

Production native Android networking suite built with **Kotlin**, **Jetpack Compose (Material 3 Glassmorphism)**, **Coroutines/Flow**, **OkHttp**, **Room**, **DataStore**, **WorkManager**, **Android ConnectivityManager**, **WebView**, **NetworkStatsManager**, and **Android VpnService**.

## Key Capabilities (All 8 Phases Complete)
1. **Live Telemetry Dashboard**: Dual-path Wi-Fi (2.4/5/6 GHz) & 4G/5G monitoring, real-time `TrafficStats` sparkline (Mbps & MB/s), and TCP RTT/jitter/loss probes.
2. **Speed Test Laboratory & ISP Verification**: Multi-stream HTTPS download/upload benchmarking, loaded-latency Bufferbloat grading (`A+`–`F`), Peak vs Off-Peak & Wi-Fi vs Mobile analytics, and shareable ISP Complaint / CSV reports.
3. **Parallel Download Manager**: HTTP `Range` segmentation, `ETag`/`Last-Modified` resume validation, Room crash recovery, SHA-256 verification, `WorkManager` scheduling, Mobile Data consent guard, and `dataSync` foreground notifications.
4. **Multi-Network Bonding & Optional Go Relay**: Simultaneous Wi-Fi + Mobile Data HTTP Range bonding via dynamic work-stealing and cross-network failover, plus optional `WiFiXBondingVpnService` paired with the self-hosted Go relay server in `server/wifix-bonding-relay/`.
5. **Hardware-Accelerated Private Browser**: Adblock Plus & Hosts filter-list ad/tracker blocker, LRU memory-capped tabs with background pausing, strict public HTTPS enforcement, explicit consent dialog for local RFC 1918 router self-signed certs, cache manager, and download interception.
6. **Wi-Fi, Mobile, Smart DNS & Router Manager**: 2.4/5/6 GHz channel congestion analysis, RFC 1035 UDP DNS benchmarker, Wi-Fi vs Mobile switching advisor, and authorized OpenWrt (`ubus`) SQM/device QoS with automatic Backup & Rollback plus Read-Only detection for stock MiWiFi/Jio/ISP routers.
7. **AI Network Doctor & Smart Automation**: Telemetry-grounded bottleneck isolation, user-approved optimisation actions, 6 Smart Profiles (`Gaming`, `Download`, `Balanced`, `Streaming`, `Work Priority`, `Personal Priority`), scheduled rules, background outage alerts, and 24-hour per-app usage monitoring.
8. **Security, Cache Management & Release Pipeline**: Android Keystore AES-256-GCM credentials, automatic 35 MB cache cap + `onTrimMemory()` trimming, R8 release minification, 9 Android unit test suites + Go server tests, and complete documentation in `docs/`.

## Documentation
- [Architecture](docs/ARCHITECTURE.md)
- [Protocols & Relay API](docs/API_AND_PROTOCOLS.md)
- [Security & Privacy Audit](docs/SECURITY_AUDIT.md)
- [Testing & QA Matrix](docs/TESTING_AND_QA.md)
- [Go Relay Server Deployment](server/wifix-bonding-relay/README.md)

## Building Signed Release APKs via GitHub Actions
Add these optional repository secrets in GitHub (**Settings → Secrets and variables → Actions**) to build a signed R8 release APK:
- `WIFIX_KEYSTORE_BASE64`, `WIFIX_STORE_PASSWORD`, `WIFIX_KEY_ALIAS`, `WIFIX_KEY_PASSWORD`
Without secrets, `WiFiX Android CI` runs all unit tests, verifies the Go relay server, and builds an installable debug APK automatically on every push.
