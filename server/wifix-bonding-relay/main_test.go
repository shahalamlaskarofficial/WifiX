package main

import (
	"bytes"
	"testing"
)

func TestCodecEncodeDecodeAndHMACValidation(t *testing.T) {
	token := "wifix-unit-test-token-2026"
	orig := Frame{
		Flags:     FlagData,
		PathID:    PathWiFi,
		SessionID: 0xAABBCCDD,
		SeqNum:    99,
		Payload:   []byte("hello-bonded-tunnel"),
	}

	encoded, err := EncodeFrame(orig, token)
	if err != nil {
		t.Fatalf("EncodeFrame failed: %v", err)
	}

	decoded, err := DecodeAndVerifyFrame(encoded, token)
	if err != nil {
		t.Fatalf("DecodeAndVerifyFrame failed: %v", err)
	}

	if decoded.Flags != orig.Flags || decoded.PathID != orig.PathID || decoded.SessionID != orig.SessionID || decoded.SeqNum != orig.SeqNum {
		t.Fatalf("Header mismatch: got %+v want %+v", decoded, orig)
	}
	if !bytes.Equal(decoded.Payload, orig.Payload) {
		t.Fatalf("Payload mismatch: got %q want %q", decoded.Payload, orig.Payload)
	}

	// Wrong token must fail
	if _, err := DecodeAndVerifyFrame(encoded, "wrong-token-value"); err != ErrAuthFailed {
		t.Fatalf("Expected ErrAuthFailed, got %v", err)
	}

	// Tampered packet must fail
	tampered := append([]byte(nil), encoded...)
	tampered[HeaderSize] ^= 0xFF
	if _, err := DecodeAndVerifyFrame(tampered, token); err != ErrAuthFailed {
		t.Fatalf("Expected ErrAuthFailed for tampered packet, got %v", err)
	}
}
