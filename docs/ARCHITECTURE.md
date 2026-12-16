# WiFiX Architecture (`v1.0.0`)

## Layering & Modularity
- **`core/network/`**: Passive `DualNetworkMonitor`, `RealtimeTrafficMeter` (`TrafficStats`), `TcpLatencyProbe` (bound to explicit `Network.socketFactory`), `AppUsageMonitor` (`NetworkStatsManager`), and pure `NetworkMath`.
- **`core/speedtest/`**: Multi-stream HTTPS `SpeedTestEngine` (4 DL / 3 UL streams + concurrent loaded-latency bufferbloat measurement) and `SpeedAnalytics` (ISP plan deficit, Peak vs Off-Peak, Wi-Fi vs Mobile, CSV & complaint reports).
- **`core/download/`**: `DownloadEngine` (HTTP `Range` + `ETag`/`Last-Modified` validation + SHA-256 checksums + single-stream fallback), `DownloadManagerController`, `DownloadForegroundService` (`dataSync`), and `WorkManager` scheduler.
- **`core/bonding/`**: `DualNetworkAcquisitionManager` (reference-counted `ConnectivityManager.requestNetwork()` dual Wi-Fi + Cellular leases), `SmartBondingEngine`, `BondingPacketCodec` (binary HMAC-SHA256 framing), and `WiFiXBondingVpnService`.
- **`core/browser/`**: `AdBlockFilterEngine` (Adblock Plus + Hosts parser with live HTTPS updates) and `BrowserUtils` (omnibox, HTTPS-only enforcement, download limitation classifier).
- **`core/wifi/` & `core/dns/` & `core/router/`**: IEEE 802.11 2.4/5/6 GHz channel congestion analyzer, RFC 1035 raw UDP DNS benchmarker, and authorized RFC 1918 router client (`OpenWrt ubus`, Xiaomi MiWiFi, Jio Gateway, MikroTik REST, AsusWRT) with Room SQM backups and rollback.
- **`core/doctor/` & `core/automation/`**: Deterministic telemetry-grounded `NetworkDoctorEngine`, 6 `OptimisationProfile` presets, `WorkManager` daily scheduler, and background network health/outage worker.
- **`core/security/`**: `SecureTokenStore` & `RouterCredentialStore` (Android Keystore AES-256-GCM) and `CacheManager` (35 MB startup cap + `onTrimMemory` eviction).
- **`data/db/` & `data/prefs/`**: Room SQLite (`v4` with explicit migrations `1->2->3->4`) and Jetpack DataStore Preferences.
- **`ui/`**: Jetpack Compose Material 3 Glassmorphism UI with per-route StateFlow isolation to prevent background telemetry ticks from recomposing WebView or forms.
