package httpapi

import (
	"net/http/httptest"
	"testing"
	"time"
)

func TestPairingRateLimiterBoundsIPTable(t *testing.T) {
	limiter := newPairingRateLimiterWithCapacity(5, time.Minute, 3)
	for _, ip := range []string{"198.51.100.1", "198.51.100.2", "198.51.100.3", "198.51.100.4"} {
		limiter.allow(ip)
	}
	if len(limiter.attempts) > 3 {
		t.Fatalf("rate limiter table grew to %d entries, want <= 3", len(limiter.attempts))
	}
}

func TestClientIPUsesForwardedForOnlyFromTrustedProxy(t *testing.T) {
	request := httptest.NewRequest("GET", "/", nil)
	request.RemoteAddr = "203.0.113.5:1234"
	request.Header.Set("X-Forwarded-For", "198.51.100.7")
	if got := clientIP(request); got != "203.0.113.5" {
		t.Fatalf("public remote client ip = %q, want RemoteAddr", got)
	}

	request.RemoteAddr = "127.0.0.1:1234"
	request.Header.Set("X-Forwarded-For", "198.51.100.7, 192.0.2.9")
	if got := clientIP(request); got != "192.0.2.9" {
		t.Fatalf("trusted proxy client ip = %q, want last valid XFF entry", got)
	}

	request.RemoteAddr = "10.1.2.3:1234"
	request.Header.Set("X-Forwarded-For", "not-an-ip, 203.0.113.8")
	if got := clientIP(request); got != "203.0.113.8" {
		t.Fatalf("private proxy client ip = %q, want valid XFF entry", got)
	}
}
