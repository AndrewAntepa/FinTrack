package config

import (
	"log/slog"
	"strings"
	"testing"
	"time"
)

func getenv(values map[string]string) func(string) string {
	return func(key string) string {
		return values[key]
	}
}

func baseEnv() map[string]string {
	return map[string]string{
		"DATABASE_URL": "postgres://fintrack:secret@localhost:5432/fintrack?sslmode=disable",
	}
}

func TestLoadDefaults(t *testing.T) {
	cfg, err := load(getenv(baseEnv()))
	if err != nil {
		t.Fatalf("load() error = %v", err)
	}

	if cfg.AppEnv != "development" {
		t.Fatalf("AppEnv = %q, want development", cfg.AppEnv)
	}
	if cfg.HTTPAddr != ":8080" {
		t.Fatalf("HTTPAddr = %q, want :8080", cfg.HTTPAddr)
	}
	if cfg.LogLevel != slog.LevelInfo {
		t.Fatalf("LogLevel = %v, want info", cfg.LogLevel)
	}
	if cfg.AutoMigrate {
		t.Fatal("AutoMigrate = true, want false by default")
	}
	if cfg.PairingTTL != 10*time.Minute {
		t.Fatalf("PairingTTL = %v, want 10m", cfg.PairingTTL)
	}
	if cfg.DBConnectTimeout != 5*time.Second {
		t.Fatalf("DBConnectTimeout = %v, want 5s", cfg.DBConnectTimeout)
	}
	if cfg.DBQueryTimeout != 3*time.Second {
		t.Fatalf("DBQueryTimeout = %v, want 3s", cfg.DBQueryTimeout)
	}
	if cfg.HTTPReadTimeout != 5*time.Second {
		t.Fatalf("HTTPReadTimeout = %v, want 5s", cfg.HTTPReadTimeout)
	}
	if cfg.HTTPWriteTimeout != 10*time.Second {
		t.Fatalf("HTTPWriteTimeout = %v, want 10s", cfg.HTTPWriteTimeout)
	}
	if cfg.HTTPIdleTimeout != 60*time.Second {
		t.Fatalf("HTTPIdleTimeout = %v, want 60s", cfg.HTTPIdleTimeout)
	}
	if cfg.ShutdownTimeout != 10*time.Second {
		t.Fatalf("ShutdownTimeout = %v, want 10s", cfg.ShutdownTimeout)
	}
	if cfg.EnableAI {
		t.Fatal("EnableAI = true, want false by default")
	}
	if cfg.OllamaBaseURL != "http://172.17.0.1:11434" {
		t.Fatalf("OllamaBaseURL = %q, want http://172.17.0.1:11434", cfg.OllamaBaseURL)
	}
	if cfg.OllamaModel != "gemma3:1b" {
		t.Fatalf("OllamaModel = %q, want gemma3:1b", cfg.OllamaModel)
	}
	if cfg.AITimeout != 240*time.Second {
		t.Fatalf("AITimeout = %v, want 240s", cfg.AITimeout)
	}
	if cfg.AIAnalysisTimeout != 300*time.Second {
		t.Fatalf("AIAnalysisTimeout = %v, want 300s", cfg.AIAnalysisTimeout)
	}
	if cfg.AIDBTimeout != 5*time.Second {
		t.Fatalf("AIDBTimeout = %v, want 5s", cfg.AIDBTimeout)
	}
	if cfg.AIMaxConcurrency != 1 {
		t.Fatalf("AIMaxConcurrency = %d, want 1", cfg.AIMaxConcurrency)
	}
}

func TestLoadCustomValues(t *testing.T) {
	env := baseEnv()
	env["APP_ENV"] = "production"
	env["HTTP_ADDR"] = "127.0.0.1:9090"
	env["LOG_LEVEL"] = "debug"
	env["AUTO_MIGRATE"] = "true"
	env["PAIRING_TTL_MINUTES"] = "15"
	env["DB_CONNECT_TIMEOUT"] = "7s"
	env["DB_QUERY_TIMEOUT"] = "2s"
	env["HTTP_READ_TIMEOUT"] = "8s"
	env["HTTP_WRITE_TIMEOUT"] = "12s"
	env["HTTP_IDLE_TIMEOUT"] = "90s"
	env["SHUTDOWN_TIMEOUT"] = "15s"
	env["ENABLE_AI"] = "true"
	env["OLLAMA_BASE_URL"] = "http://host.docker.internal:11434"
	env["OLLAMA_MODEL"] = "qwen2.5:1.5b"
	env["AI_TIMEOUT"] = "60s"
	env["AI_ANALYSIS_TIMEOUT"] = "90s"
	env["AI_DB_TIMEOUT"] = "7s"
	env["AI_MAX_CONCURRENCY"] = "2"

	cfg, err := load(getenv(env))
	if err != nil {
		t.Fatalf("load() error = %v", err)
	}

	if cfg.AppEnv != "production" || cfg.HTTPAddr != "127.0.0.1:9090" {
		t.Fatalf("unexpected app/http config: %+v", cfg)
	}
	if cfg.LogLevel != slog.LevelDebug {
		t.Fatalf("LogLevel = %v, want debug", cfg.LogLevel)
	}
	if !cfg.AutoMigrate {
		t.Fatal("AutoMigrate = false, want true")
	}
	if cfg.PairingTTL != 15*time.Minute {
		t.Fatalf("PairingTTL = %v, want 15m", cfg.PairingTTL)
	}
	if cfg.DBConnectTimeout != 7*time.Second || cfg.DBQueryTimeout != 2*time.Second {
		t.Fatalf("unexpected DB timeouts: %+v", cfg)
	}
	if cfg.HTTPReadTimeout != 8*time.Second || cfg.HTTPWriteTimeout != 12*time.Second {
		t.Fatalf("unexpected HTTP timeouts: %+v", cfg)
	}
	if cfg.HTTPIdleTimeout != 90*time.Second || cfg.ShutdownTimeout != 15*time.Second {
		t.Fatalf("unexpected idle/shutdown timeouts: %+v", cfg)
	}
	if !cfg.EnableAI {
		t.Fatal("EnableAI = false, want true")
	}
	if cfg.OllamaBaseURL != "http://host.docker.internal:11434" ||
		cfg.OllamaModel != "qwen2.5:1.5b" {
		t.Fatalf("unexpected AI target: %+v", cfg)
	}
	if cfg.AITimeout != 60*time.Second || cfg.AIMaxConcurrency != 2 {
		t.Fatalf("unexpected AI limits: %+v", cfg)
	}
	if cfg.AIAnalysisTimeout != 90*time.Second {
		t.Fatalf("AIAnalysisTimeout = %v, want 90s", cfg.AIAnalysisTimeout)
	}
	if cfg.AIDBTimeout != 7*time.Second {
		t.Fatalf("AIDBTimeout = %v, want 7s", cfg.AIDBTimeout)
	}
}

func TestLoadErrors(t *testing.T) {
	tests := []struct {
		name string
		env  map[string]string
		want string
	}{
		{
			name: "missing database url",
			env:  map[string]string{},
			want: "DATABASE_URL is required",
		},
		{
			name: "invalid database url",
			env:  map[string]string{"DATABASE_URL": "not-a-url"},
			want: "DATABASE_URL must be a valid PostgreSQL URL",
		},
		{
			name: "wrong scheme",
			env:  map[string]string{"DATABASE_URL": "mysql://user:pass@localhost:3306/db"},
			want: "DATABASE_URL must use postgres:// or postgresql://",
		},
		{
			name: "missing database name",
			env:  map[string]string{"DATABASE_URL": "postgres://user:pass@localhost:5432/"},
			want: "DATABASE_URL must include a database name",
		},
		{
			name: "invalid log level",
			env:  map[string]string{"DATABASE_URL": "postgres://user:pass@localhost:5432/db", "LOG_LEVEL": "verbose"},
			want: "LOG_LEVEL",
		},
		{
			name: "invalid auto migrate",
			env:  map[string]string{"DATABASE_URL": "postgres://user:pass@localhost:5432/db", "AUTO_MIGRATE": "sometimes"},
			want: "AUTO_MIGRATE",
		},
		{
			name: "invalid pairing ttl",
			env:  map[string]string{"DATABASE_URL": "postgres://user:pass@localhost:5432/db", "PAIRING_TTL_MINUTES": "soon"},
			want: "PAIRING_TTL_MINUTES",
		},
		{
			name: "non positive pairing ttl",
			env:  map[string]string{"DATABASE_URL": "postgres://user:pass@localhost:5432/db", "PAIRING_TTL_MINUTES": "0"},
			want: "PAIRING_TTL_MINUTES",
		},
		{
			name: "invalid duration",
			env:  map[string]string{"DATABASE_URL": "postgres://user:pass@localhost:5432/db", "DB_QUERY_TIMEOUT": "soon"},
			want: "DB_QUERY_TIMEOUT",
		},
		{
			name: "non positive duration",
			env:  map[string]string{"DATABASE_URL": "postgres://user:pass@localhost:5432/db", "DB_QUERY_TIMEOUT": "0s"},
			want: "DB_QUERY_TIMEOUT must be greater than zero",
		},
		{
			name: "invalid enable ai",
			env:  map[string]string{"DATABASE_URL": "postgres://user:pass@localhost:5432/db", "ENABLE_AI": "maybe"},
			want: "ENABLE_AI",
		},
		{
			name: "invalid ai timeout",
			env:  map[string]string{"DATABASE_URL": "postgres://user:pass@localhost:5432/db", "AI_TIMEOUT": "soon"},
			want: "AI_TIMEOUT",
		},
		{
			name: "non positive ai timeout",
			env:  map[string]string{"DATABASE_URL": "postgres://user:pass@localhost:5432/db", "AI_TIMEOUT": "0s"},
			want: "AI_TIMEOUT must be greater than zero",
		},
		{
			name: "invalid ai db timeout",
			env:  map[string]string{"DATABASE_URL": "postgres://user:pass@localhost:5432/db", "AI_DB_TIMEOUT": "soon"},
			want: "AI_DB_TIMEOUT",
		},
		{
			name: "invalid ai analysis timeout",
			env:  map[string]string{"DATABASE_URL": "postgres://user:pass@localhost:5432/db", "AI_ANALYSIS_TIMEOUT": "soon"},
			want: "AI_ANALYSIS_TIMEOUT",
		},
		{
			name: "invalid ai concurrency",
			env:  map[string]string{"DATABASE_URL": "postgres://user:pass@localhost:5432/db", "AI_MAX_CONCURRENCY": "many"},
			want: "AI_MAX_CONCURRENCY",
		},
		{
			name: "non positive ai concurrency",
			env:  map[string]string{"DATABASE_URL": "postgres://user:pass@localhost:5432/db", "AI_MAX_CONCURRENCY": "0"},
			want: "AI_MAX_CONCURRENCY",
		},
		{
			name: "invalid ollama base url when enabled",
			env: map[string]string{
				"DATABASE_URL":    "postgres://user:pass@localhost:5432/db",
				"ENABLE_AI":       "true",
				"OLLAMA_BASE_URL": "not-a-url",
			},
			want: "OLLAMA_BASE_URL",
		},
	}

	for _, test := range tests {
		t.Run(test.name, func(t *testing.T) {
			_, err := load(getenv(test.env))
			if err == nil {
				t.Fatal("load() error = nil, want error")
			}
			if !strings.Contains(err.Error(), test.want) {
				t.Fatalf("error = %q, want substring %q", err.Error(), test.want)
			}
		})
	}
}

func TestDatabaseHostAndLogValueDoNotExposePassword(t *testing.T) {
	env := baseEnv()
	cfg, err := load(getenv(env))
	if err != nil {
		t.Fatalf("load() error = %v", err)
	}

	if got := cfg.DatabaseHost(); got != "localhost" {
		t.Fatalf("DatabaseHost() = %q, want localhost", got)
	}

	rendered := cfg.LogValue().Group()
	for _, attr := range rendered {
		if strings.Contains(attr.Value.String(), "secret") {
			t.Fatalf("LogValue() exposes password in attr %q: %q", attr.Key, attr.Value.String())
		}
	}
}
