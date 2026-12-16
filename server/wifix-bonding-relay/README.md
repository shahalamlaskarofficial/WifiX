# WiFiX Bonding Relay Server (Go)

Optional self-hosted Linux relay server enabling **true single-stream / whole-device Wi-Fi + Mobile Data connection bonding** with the Android `WiFiXBondingVpnService`.

> **When is this server required?**
> - **HTTP Range multi-network downloads:** NOT required. WiFiX bonds Wi-Fi + Mobile Data directly on the device using independent `Network.socketFactory` sockets.
> - **Non-range downloads, video streaming, calls, and general browsing:** Required, because standard TCP binds to one IP address and needs a remote aggregation endpoint to reassemble packets arriving across two ISP routes.

## Quick Deployment (Linux VPS / Cloud VM)
1. Provision any Ubuntu/Debian VPS with Docker and open **UDP port `51880`**.
2. Clone this repo and deploy:
   ```bash
   cd server/wifix-bonding-relay
   export WIFIX_RELAY_TOKEN="$(openssl rand -hex 24)"
   echo "Save this token for WiFiX app: $WIFIX_RELAY_TOKEN"
   sudo -E bash deploy.sh
   ```
3. In the **WiFiX Android app → Network Bonding → Relay VPN Bonding**, tap the edit icon, enter your VPS IP, port `51880`, and your `WIFIX_RELAY_TOKEN` (stored encrypted in Android Keystore), tap **Test Relay**, and tap **Start Tunnel**.

## Security Notes
- Every UDP frame is authenticated with a 128-bit truncated **HMAC-SHA256** tag; invalid or tampered packets are silently dropped.
- For confidentiality over untrusted public Wi-Fi, remember that HTTPS/TLS traffic inside the tunnel remains end-to-end encrypted; if you need outer transport payload encryption for plaintext protocols, wrap the UDP port inside WireGuard or DTLS.
