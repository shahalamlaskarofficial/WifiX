# WiFiX Testing & QA Matrix

## Automated CI Verification (`.github/workflows/android-ci.yml`)
1. **`NetworkMathTest`**: Mbps vs MB/s math, 2.4/5/6 GHz band classification, jitter, stability score.
2. **`SpeedAnalyticsTest`**: Bufferbloat grading (`A+`–`F`), consistency score, multi-test ISP violation guard, CSV export.
3. **`DownloadMathTest`**: Contiguous range segmentation, non-range fallback, categorization, `ETag`/`Last-Modified` resume validator, mobile consent threshold, SHA-256 verification.
4. **`BondingMathTest`**: Weighted dual-path worker allocation, single-path fallback, sequence dispatch, HMAC packet codec tamper rejection.
5. **`BrowserFilterAndUtilsTest`**: Adblock Plus + Hosts parser, subdomain blocking, first-party protection, HTTPS upgrades, download limitation classification.
6. **`WifiAndDnsMathTest`**: IEEE 802.11 2.4/5/6 GHz channel mapping, 2.4 GHz overlapping channel congestion recommendation, RFC 1035 DNS packet encoding/parsing.
7. **`RouterProtocolUtilsTest`**: RFC 1918 LAN guard, OpenWrt `ubus` session/config/DHCP lease parsing, SQM backup round-trip.
8. **`NetworkDoctorAndAutomationTest`**: Weak Wi-Fi vs ISP isolation, bufferbloat diagnosis, unsupported router action transparency, WorkManager schedule math.
9. **`CacheAndSecurityAuditTest`**: Cache directory size & cleanup, auto-trim cap, public HTTPS vs RFC 1918 local router boundary.
10. **Go Relay Server (`server/wifix-bonding-relay`)**: `go vet`, `go test -v ./...`, and Linux binary compilation check.

## Manual On-Device QA Checklist
- [ ] Cold start -> Home Dashboard live Mbps/MB/s graph, TCP ping probe, active profile display.
- [ ] Speed Test -> Cloudflare Edge DL + UL + Bufferbloat grade + Room persistence + ISP Report/CSV share.
- [ ] Downloads -> 50 MB Range test, Pause/Resume across app kill, Mobile Data warning dialog, SHA-256 verification.
- [ ] Bonding -> Dual-Path lease, Wi-Fi vs Mobile benchmark, 50 MB Bonded download with cellular byte counter.
- [ ] Private Browser -> Smooth scrolling (zero 1s stutter), ad blocking + live filter list update, Private tab isolation, local router self-signed SSL prompt, WebView cache clear.
- [ ] Wi-Fi & DNS -> Channel congestion bar chart, Router vs ISP diagnostics, Smart DNS UDP benchmark.
- [ ] Router Manager -> Auto-detected gateway (`192.168.31.1`, etc.), HTTP/HTTPS fallback, In-App & Chrome portal buttons, OpenWrt SQM + Backup/Rollback when on OpenWrt.
- [ ] AI Doctor & Settings -> Full diagnosis, user-approved action dialog, Smart Profiles, Per-App 24h usage, Cache & Wipe controls.
