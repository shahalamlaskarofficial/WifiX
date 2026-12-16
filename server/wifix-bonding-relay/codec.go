package main

import (
	"crypto/hmac"
	"crypto/sha256"
	"encoding/binary"
	"errors"
)

const (
	Magic0          = byte(0x57) // 'W'
	Magic1          = byte(0x58) // 'X'
	ProtocolVersion = byte(0x01)
	HeaderSize      = 16
	MacSize         = 16

	FlagData      = byte(0x01)
	FlagPing      = byte(0x02)
	FlagPong      = byte(0x03)
	FlagKeepalive = byte(0x04)

	PathWiFi     = byte(0x01)
	PathCellular = byte(0x02)
)

type Frame struct {
	Flags     byte
	PathID    byte
	SessionID uint32
	SeqNum    uint32
	Payload   []byte
}

var (
	ErrMalformedPacket = errors.New("malformed packet")
	ErrAuthFailed      = errors.New("hmac authentication failed")
)

func computeTruncatedHMAC(data []byte, token string) []byte {
	mac := hmac.New(sha256.New, []byte(token))
	mac.Write(data)
	sum := mac.Sum(nil)
	return sum[:MacSize]
}

func EncodeFrame(f Frame, token string) ([]byte, error) {
	if len(f.Payload) > 65535 {
		return nil, ErrMalformedPacket
	}
	total := HeaderSize + len(f.Payload) + MacSize
	buf := make([]byte, total)
	buf[0] = Magic0
	buf[1] = Magic1
	buf[2] = ProtocolVersion
	buf[3] = f.Flags
	buf[4] = f.PathID
	buf[5] = 0
	binary.BigEndian.PutUint32(buf[6:10], f.SessionID)
	binary.BigEndian.PutUint32(buf[10:14], f.SeqNum)
	binary.BigEndian.PutUint16(buf[14:16], uint16(len(f.Payload)))
	copy(buf[HeaderSize:HeaderSize+len(f.Payload)], f.Payload)

	tag := computeTruncatedHMAC(buf[:HeaderSize+len(f.Payload)], token)
	copy(buf[HeaderSize+len(f.Payload):], tag)
	return buf, nil
}

func DecodeAndVerifyFrame(pkt []byte, token string) (Frame, error) {
	if len(pkt) < HeaderSize+MacSize {
		return Frame{}, ErrMalformedPacket
	}
	if pkt[0] != Magic0 || pkt[1] != Magic1 || pkt[2] != ProtocolVersion {
		return Frame{}, ErrMalformedPacket
	}

	payloadLen := int(binary.BigEndian.Uint16(pkt[14:16]))
	expectedLen := HeaderSize + payloadLen + MacSize
	if len(pkt) != expectedLen {
		return Frame{}, ErrMalformedPacket
	}

	expectedMAC := computeTruncatedHMAC(pkt[:HeaderSize+payloadLen], token)
	actualMAC := pkt[HeaderSize+payloadLen : expectedLen]
	if !hmac.Equal(expectedMAC, actualMAC) {
		return Frame{}, ErrAuthFailed
	}

	payload := make([]byte, payloadLen)
	copy(payload, pkt[HeaderSize:HeaderSize+payloadLen])

	return Frame{
		Flags:     pkt[3],
		PathID:    pkt[4],
		SessionID: binary.BigEndian.Uint32(pkt[6:10]),
		SeqNum:    binary.BigEndian.Uint32(pkt[10:14]),
		Payload:   payload,
	}, nil
}
