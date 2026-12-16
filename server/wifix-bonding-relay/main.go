package main

import (
	"flag"
	"log"
	"net"
	"os"
	"sync"
	"sync/atomic"
	"time"
)

type pathEndpoint struct {
	addr     *net.UDPAddr
	lastSeen time.Time
	packets  uint64
}

type clientSession struct {
	mu          sync.RWMutex
	sessionID   uint32
	wifi        *pathEndpoint
	cellular    *pathEndpoint
	downlinkSeq atomic.Uint32
}

func (s *clientSession) updatePath(pathID byte, addr *net.UDPAddr) {
	s.mu.Lock()
	defer s.mu.Unlock()
	ep := &pathEndpoint{addr: addr, lastSeen: time.Now()}
	if pathID == PathWiFi {
		if s.wifi != nil {
			ep.packets = s.wifi.packets + 1
		} else {
			ep.packets = 1
		}
		s.wifi = ep
	} else if pathID == PathCellular {
		if s.cellular != nil {
			ep.packets = s.cellular.packets + 1
		} else {
			ep.packets = 1
		}
		s.cellular = ep
	}
}

func (s *clientSession) pickDownlinkEndpoint(seq uint32) (*net.UDPAddr, byte) {
	s.mu.RLock()
	defer s.mu.RUnlock()

	now := time.Now()
	const staleAfter = 15 * time.Second
	wifiOK := s.wifi != nil && now.Sub(s.wifi.lastSeen) <= staleAfter
	cellOK := s.cellular != nil && now.Sub(s.cellular.lastSeen) <= staleAfter

	if wifiOK && !cellOK {
		return s.wifi.addr, PathWiFi
	}
	if cellOK && !wifiOK {
		return s.cellular.addr, PathCellular
	}
	if !wifiOK && !cellOK {
		return nil, 0
	}

	// Distribute downlink proportional to observed uplink activity (clamped 20%-80%)
	total := s.wifi.packets + s.cellular.packets
	wifiWeight := uint32(60)
	if total > 0 {
		w := uint32((s.wifi.packets * 100) / total)
		if w < 20 {
			w = 20
		} else if w > 80 {
			w = 80
		}
		wifiWeight = w
	}

	if (seq % 100) < wifiWeight {
		return s.wifi.addr, PathWiFi
	}
	return s.cellular.addr, PathCellular
}

func main() {
	listenAddr := flag.String("listen", ":51880", "UDP bind address")
	tunName := flag.String("tun", "tun0", "Linux TUN interface name")
	tunCIDR := flag.String("cidr", "10.88.0.1/24", "TUN interface IPv4 CIDR")
	mtu := flag.Int("mtu", 1380, "TUN MTU")
	flag.Parse()

	token := os.Getenv("WIFIX_RELAY_TOKEN")
	if len(token) < 12 {
		log.Fatal("WIFIX_RELAY_TOKEN environment variable must be set (minimum 12 characters)")
	}

	tunFile, err := openTunDevice(*tunName, *tunCIDR, *mtu)
	if err != nil {
		log.Fatalf("Failed to initialize TUN device: %v", err)
	}
	defer tunFile.Close()

	udpAddr, err := net.ResolveUDPAddr("udp4", *listenAddr)
	if err != nil {
		log.Fatalf("Invalid listen address: %v", err)
	}
	conn, err := net.ListenUDP("udp4", udpAddr)
	if err != nil {
		log.Fatalf("Failed to bind UDP %s: %v", *listenAddr, err)
	}
	defer conn.Close()

	log.Printf("WiFiX Bonding Relay listening on UDP %s (TUN %s %s, MTU %d)", *listenAddr, *tunName, *tunCIDR, *mtu)

	var activeSessionMu sync.RWMutex
	var activeSession *clientSession

	// Downlink: Read IPv4 packets from Linux TUN and multiplex across active Wi-Fi + Cellular UDP endpoints
	go func() {
		buf := make([]byte, 2048)
		for {
			n, err := tunFile.Read(buf)
			if err != nil {
				log.Printf("TUN read error: %v", err)
				time.Sleep(100 * time.Millisecond)
				continue
			}
			if n <= 0 {
				continue
			}

			activeSessionMu.RLock()
			sess := activeSession
			activeSessionMu.RUnlock()
			if sess == nil {
				continue
			}

			seq := sess.downlinkSeq.Add(1)
			dstAddr, pathID := sess.pickDownlinkEndpoint(seq)
			if dstAddr == nil {
				continue
			}

			encoded, err := EncodeFrame(Frame{
				Flags:     FlagData,
				PathID:    pathID,
				SessionID: sess.sessionID,
				SeqNum:    seq,
				Payload:   buf[:n],
			}, token)
			if err != nil {
				continue
			}
			_, _ = conn.WriteToUDP(encoded, dstAddr)
		}
	}()

	// Uplink: Read authenticated UDP frames from Wi-Fi & Cellular paths and inject into Linux TUN
	udpBuf := make([]byte, 2048)
	for {
		n, remoteAddr, err := conn.ReadFromUDP(udpBuf)
		if err != nil {
			log.Printf("UDP read error: %v", err)
			continue
		}

		frame, err := DecodeAndVerifyFrame(udpBuf[:n], token)
		if err != nil {
			continue
		}

		switch frame.Flags {
		case FlagPing:
			pong, err := EncodeFrame(Frame{
				Flags:     FlagPong,
				PathID:    frame.PathID,
				SessionID: frame.SessionID,
				SeqNum:    frame.SeqNum,
				Payload:   frame.Payload,
			}, token)
			if err == nil {
				_, _ = conn.WriteToUDP(pong, remoteAddr)
			}

		case FlagKeepalive, FlagData:
			activeSessionMu.Lock()
			if activeSession == nil || activeSession.sessionID != frame.SessionID {
				activeSession = &clientSession{sessionID: frame.SessionID}
				log.Printf("New authenticated bonding session: 0x%08x", frame.SessionID)
			}
			sess := activeSession
			activeSessionMu.Unlock()

			sess.updatePath(frame.PathID, remoteAddr)

			if frame.Flags == FlagData && len(frame.Payload) > 0 {
				if _, err := tunFile.Write(frame.Payload); err != nil {
					log.Printf("TUN write error: %v", err)
				}
			}
		}
	}
}
