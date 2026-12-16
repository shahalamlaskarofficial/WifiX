# WiFiX Network Protocols & Server APIs

## 1. Relay Bonding Wire Protocol (Android `WiFiXBondingVpnService` <-> Go `wifix-bonding-relay`)
Binary big-endian UDP frame authenticated with 128-bit truncated HMAC-SHA256:
- Bytes `0..1`: Magic `0x57 0x58` (`"WX"`)
- Byte `2`: Protocol Version (`0x01`)
- Byte `3`: Flags (`0x01` DATA, `0x02` PING, `0x03` PONG, `0x04` KEEPALIVE)
- Byte `4`: Path ID (`0x01` Wi-Fi, `0x02` Cellular)
- Byte `5`: Reserved (`0x00`)
- Bytes `6..9`: Session ID (`uint32`)
- Bytes `10..13`: Sequence Number (`uint32`)
- Bytes `14..15`: Payload Length (`uint16`)
- Bytes `16..(16+N-1)`: Raw IPv4 packet or probe payload
- Last 16 bytes: `HMAC-SHA256(preSharedToken, header || payload)[0..15]`

## 2. OpenWrt `ubus` JSON-RPC Integration
- Endpoint: `http(s)://<RFC1918-gateway>/ubus`
- Methods used: `session.login`, `uci.configs`, `uci.get` (`sqm`), `uci.set` (`sqm` / `nft-qos`), `uci.commit`, `luci-rpc.getDHCPLeases`, `luci.setInitAction`.
- Automatic pre-change backup stored in Room table `router_config_backups` before every write.

## 3. RFC 1035 DNS Wire Benchmark
- Direct uncached UDP port 53 `Type A / Class IN` queries sent via `Network.bindSocket()` to benchmark System DNS, Cloudflare, Google, Quad9, AdGuard, OpenDNS, and Mullvad independently of Android's resolver cache.
