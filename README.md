# WiFiX – Internet Speed & Network Optimisation Suite

Production-grade native Android networking suite built with Kotlin, Jetpack Compose (Material 3 Glassmorphism), Coroutines/Flow, OkHttp, Room, DataStore, WorkManager, Android ConnectivityManager, and Android VpnService.

## Implemented Phases
- **Phase 1:** Real-time Dual-Path `ConnectivityManager` telemetry (Wi-Fi 2.4/5/6 GHz + 4G/5G cellular), live `TrafficStats` bandwidth sparkline (Mbps & MB/s), TCP latency/jitter/loss probe, and Glassmorphism UI shell.
- **Phase 2:** Multi-stream HTTPS Speed Test Laboratory, loaded-latency Bufferbloat grading (`A+`–`F`), Room speed history database, ISP plan verification, and ISP complaint/CSV report export.
- **Phase 3:** Complete Multi-Threaded Parallel Download Engine with HTTP `Range` probing, explicit fallback for non-range servers, `ETag`/`Last-Modified` resume validation, Room segment persistence, SHA-256 integrity verification, WorkManager scheduling, Mobile Data consent guard, and Android 10–15 `dataSync` Foreground Service.
- **Phase 4:** True Multi-Network Wi-Fi + Mobile Data Download Bonding (`DualNetworkAcquisitionManager` + dynamic work-stealing segment queue + automatic cross-network failover), independent Wi-Fi vs Mobile Data path benchmarking, Android Keystore AES-256-GCM encrypted credential storage, optional `WiFiXBondingVpnService`, and a complete zero-dependency Go Relay Server (`server/wifix-bonding-relay/`).

## Automated Build (Phone-Only GitHub Actions)
Push to `main` to trigger `.github/workflows/android-ci.yml`, which:
1. Runs all Android unit tests (`NetworkMathTest`, `SpeedAnalyticsTest`, `DownloadMathTest`, `BondingMathTest`) and builds `wifix-phase4-debug-apk`.
2. Runs `go vet`, `go test`, and `go build` on `server/wifix-bonding-relay`.
