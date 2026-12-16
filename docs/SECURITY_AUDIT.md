# WiFiX Phase 8 Security & Privacy Audit

| Control | Implementation | Status |
| :--- | :--- | :--- |
| **Credential Storage** | Relay tokens (`SecureTokenStore`) and router admin passwords (`RouterCredentialStore`) encrypted using **AES-256-GCM** backed by **Android Keystore**. | Verified |
| **Hardcoded Secrets** | Zero hardcoded passwords, tokens, or API keys anywhere in source or build files. | Verified |
| **Public HTTPS Enforcement** | `network_security_config.xml` sets `cleartextTrafficPermitted="false"` globally; `BrowserScreen` unconditionally cancels invalid TLS certificates for all public internet hosts. | Verified |
| **Local LAN Router Boundary** | `RouterProtocolUtils.isLocalLanHost()` restricts router probes, credentials, and explicit user-approved self-signed certificate consent dialogs strictly to RFC 1918 private LAN addresses. | Verified |
| **Explicit User Consent** | Runtime permissions, `VpnService.prepare()`, large cellular download consent dialog, AI Doctor action approval dialog, and local router self-signed cert dialog all require explicit user confirmation. | Verified |
| **Backup & Data Minimization** | `android:allowBackup="false"`, zero analytics/tracking SDKs, 1-tap credential/cookie/cache wipe in Settings. | Verified |
| **Memory & Cache Hygiene** | WebView LRU cap (max 2 warm tabs), background tab `onPause()`, 35 MB startup cache trim (`WiFiXApplication`), and `onTrimMemory()` eviction. | Verified |
