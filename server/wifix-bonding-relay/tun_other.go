//go:build !linux

package main

import (
	"errors"
	"os"
)

func openTunDevice(name string, cidr string, mtu int) (*os.File, error) {
	return nil, errors.New("wifix-bonding-relay requires Linux (/dev/net/tun)")
}
