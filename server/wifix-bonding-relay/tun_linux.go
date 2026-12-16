//go:build linux

package main

import (
	"fmt"
	"os"
	"os/exec"
	"syscall"
	"unsafe"
)

const (
	iffTun   = 0x0001
	iffNoPi  = 0x1000
	tunSetIf = 0x400454ca
)

type ifReq struct {
	Name  [16]byte
	Flags uint16
	pad   [22]byte
}

func openTunDevice(name string, cidr string, mtu int) (*os.File, error) {
	f, err := os.OpenFile("/dev/net/tun", os.O_RDWR, 0)
	if err != nil {
		return nil, fmt.Errorf("open /dev/net/tun: %w", err)
	}

	var req ifReq
	copy(req.Name[:], name)
	req.Flags = iffTun | iffNoPi

	_, _, errno := syscall.Syscall(
		syscall.SYS_IOCTL,
		f.Fd(),
		uintptr(tunSetIf),
		uintptr(unsafe.Pointer(&req)),
	)
	if errno != 0 {
		_ = f.Close()
		return nil, fmt.Errorf("ioctl TUNSETIFF failed: %v", errno)
	}

	if err := exec.Command("ip", "addr", "replace", cidr, "dev", name).Run(); err != nil {
		_ = f.Close()
		return nil, fmt.Errorf("ip addr replace failed: %w", err)
	}
	if err := exec.Command("ip", "link", "set", "dev", name, "mtu", fmt.Sprintf("%d", mtu), "up").Run(); err != nil {
		_ = f.Close()
		return nil, fmt.Errorf("ip link set up failed: %w", err)
	}
	return f, nil
}
