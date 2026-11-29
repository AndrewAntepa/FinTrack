package httpapi

import (
	"math"
	"net"
	"net/http"
	"strconv"
	"strings"
	"sync"
	"time"
)

// pairingRateLimiter is an in-memory sliding-window limiter used only for
// POST /api/v1/auth/pair. It intentionally has no external dependencies.
type pairingRateLimiter struct {
	mu          sync.Mutex
	attempts    map[string][]time.Time
	limit       int
	window      time.Duration
	lastCleanup time.Time
	now         func() time.Time
}

func newPairingRateLimiter(limit int, window time.Duration) *pairingRateLimiter {
	if limit <= 0 {
		limit = 5
	}
	if window <= 0 {
		window = 5 * time.Minute
	}
	return &pairingRateLimiter{
		attempts: make(map[string][]time.Time),
		limit:    limit,
		window:   window,
		now:      time.Now,
	}
}

// allow records an attempt for ip and reports whether it is within the limit.
// When rejected, retryAfter is the time until the oldest attempt leaves the
// sliding window.
func (l *pairingRateLimiter) allow(ip string) (bool, time.Duration) {
	l.mu.Lock()
	defer l.mu.Unlock()

	now := l.now()
	cutoff := now.Add(-l.window)

	if l.lastCleanup.IsZero() || now.Sub(l.lastCleanup) >= l.window {
		l.cleanupLocked(cutoff)
		l.lastCleanup = now
	}

	recent := l.attempts[ip]
	pruned := recent[:0]
	for _, attempt := range recent {
		if attempt.After(cutoff) {
			pruned = append(pruned, attempt)
		}
	}
	recent = pruned
	l.attempts[ip] = recent

	if len(recent) >= l.limit {
		retryAfter := l.window - now.Sub(recent[0])
		if retryAfter < 0 {
			retryAfter = 0
		}
		return false, retryAfter
	}

	l.attempts[ip] = append(recent, now)
	return true, 0
}

// cleanupLocked drops empty and fully expired keys. Caller holds l.mu.
func (l *pairingRateLimiter) cleanupLocked(cutoff time.Time) {
	for ip, attempts := range l.attempts {
		pruned := attempts[:0]
		for _, attempt := range attempts {
			if attempt.After(cutoff) {
				pruned = append(pruned, attempt)
			}
		}
		if len(pruned) == 0 {
			delete(l.attempts, ip)
			continue
		}
		l.attempts[ip] = pruned
	}
}

// Middleware rejects requests above the pairing limit with 429 and Retry-After.
func (l *pairingRateLimiter) Middleware() func(http.Handler) http.Handler {
	return func(next http.Handler) http.Handler {
		return http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
			allowed, retryAfter := l.allow(clientIP(r))
			if !allowed {
				seconds := int(math.Ceil(retryAfter.Seconds()))
				if seconds < 1 {
					seconds = 1
				}
				w.Header().Set("Retry-After", strconv.Itoa(seconds))
				writeJSON(w, http.StatusTooManyRequests, map[string]string{
					"error":   "rate_limited",
					"message": "too many pairing attempts, try again later",
				})
				return
			}
			next.ServeHTTP(w, r)
		})
	}
}

// clientIP resolves the real client address. Requests coming from loopback or
// a private network (local Docker / tailscaled proxy) may carry the original
// client in X-Forwarded-For; otherwise RemoteAddr is used.
func clientIP(r *http.Request) string {
	host := r.RemoteAddr
	if h, _, err := net.SplitHostPort(r.RemoteAddr); err == nil {
		host = h
	}

	ip := parseIP(host)
	if ip != nil && (ip.IsLoopback() || ip.IsPrivate()) {
		forwarded := r.Header.Get("X-Forwarded-For")
		if forwarded != "" {
			first := strings.TrimSpace(strings.Split(forwarded, ",")[0])
			if candidate := parseIP(first); candidate != nil {
				return candidate.String()
			}
		}
	}

	if ip != nil {
		return ip.String()
	}
	return strings.TrimSpace(host)
}

func parseIP(value string) net.IP {
	value = strings.TrimSpace(value)
	value = strings.TrimPrefix(value, "[")
	value = strings.TrimSuffix(value, "]")
	if value == "" {
		return nil
	}
	return net.ParseIP(value)
}
