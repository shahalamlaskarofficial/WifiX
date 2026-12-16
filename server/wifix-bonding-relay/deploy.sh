#!/usr/bin/env bash
set -euo pipefail

if [ -z "${WIFIX_RELAY_TOKEN:-}" ] || [ "${#WIFIX_RELAY_TOKEN}" -lt 12 ]; then
  echo "ERROR: Export WIFIX_RELAY_TOKEN (minimum 12 characters) before running deploy.sh"
  echo "Example: export WIFIX_RELAY_TOKEN='$(openssl rand -hex 24)'"
  exit 1
fi

WAN_IFACE="${WAN_IFACE:-$(ip route show default | awk '/default/ {print $5; exit}')}"
echo "Configuring Linux IPv4 forwarding and NAT on ${WAN_IFACE}..."
sysctl -w net.ipv4.ip_forward=1
iptables -t nat -C POSTROUTING -s 10.88.0.0/24 -o "${WAN_IFACE}" -j MASQUERADE 2>/dev/null ||   iptables -t nat -A POSTROUTING -s 10.88.0.0/24 -o "${WAN_IFACE}" -j MASQUERADE

echo "Building and starting wifix-bonding-relay container on UDP 51880..."
docker build -t wifix-bonding-relay .
docker rm -f wifix-bonding-relay 2>/dev/null || true
docker run -d   --name wifix-bonding-relay   --restart unless-stopped   --network host   --cap-add=NET_ADMIN   --device /dev/net/tun   -e WIFIX_RELAY_TOKEN="${WIFIX_RELAY_TOKEN}"   wifix-bonding-relay -listen :51880 -tun tun0 -cidr 10.88.0.1/24 -mtu 1380

echo "WiFiX Bonding Relay is running on UDP port 51880."
echo "Open UDP port 51880 in your cloud firewall, then enter your server IP & token in WiFiX -> Network Bonding."
