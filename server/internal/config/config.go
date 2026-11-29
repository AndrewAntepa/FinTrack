package config

import (
	"errors"
	"fmt"
	"log/slog"
	"net/url"
	"os"
	"strconv"
	"strings"
	"time"
)

// Config contains all runtime configuration. Secrets must never be logged.
type Config struct {
	AppEnv      string
	HTTPAddr    string
	DatabaseURL string
	LogLevel    slog.Level
	AutoMigrate bool
	PairingTTL  time.Duration

	RecurringTicker          time.Duration
	EnableRecurringScheduler bool

	EnableAI          bool
	OllamaBaseURL     string
	OllamaModel       string
	AITimeout         time.Duration
	AIAnalysisTimeout time.Duration
	AIDBTimeout       time.Duration
	AIMaxConcurrency  int

	DBConnectTimeout time.Duration
	DBQueryTimeout   time.Duration
	HTTPReadTimeout  time.Duration
	HTTPWriteTimeout time.Duration
	HTTPIdleTimeout  time.Duration
	ShutdownTimeout  time.Duration
}

// Load reads configuration from the process environment.
func Load() (Config, error) {
	return load(os.Getenv)
}

func load(getenv func(string) string) (Config, error) {
	cfg := Config{
		AppEnv:                   envOrDefault(getenv, "APP_ENV", "development"),
		HTTPAddr:                 envOrDefault(getenv, "HTTP_ADDR", ":8080"),
		DatabaseURL:              strings.TrimSpace(getenv("DATABASE_URL")),
		LogLevel:                 slog.LevelInfo,
		AutoMigrate:              false,
		PairingTTL:               10 * time.Minute,
		RecurringTicker:          5 * time.Minute,
		EnableRecurringScheduler: true,
		EnableAI:                 false,
		OllamaBaseURL:            "http://172.17.0.1:11434",
		OllamaModel:              "gemma3:1b",
		AITimeout:                240 * time.Second,
		AIAnalysisTimeout:        300 * time.Second,
		AIDBTimeout:              5 * time.Second,
		AIMaxConcurrency:         1,
		DBConnectTimeout:         5 * time.Second,
		DBQueryTimeout:           3 * time.Second,
		HTTPReadTimeout:          5 * time.Second,
		HTTPWriteTimeout:         10 * time.Second,
		HTTPIdleTimeout:          60 * time.Second,
		ShutdownTimeout:          10 * time.Second,
	}

	if cfg.DatabaseURL == "" {
		return Config{}, errors.New("DATABASE_URL is required")
	}

	parsed, err := url.Parse(cfg.DatabaseURL)
	if err != nil || parsed.Scheme == "" || parsed.Host == "" {
		return Config{}, errors.New("DATABASE_URL must be a valid PostgreSQL URL")
	}
	if parsed.Scheme != "postgres" && parsed.Scheme != "postgresql" {
		return Config{}, errors.New("DATABASE_URL must use postgres:// or postgresql://")
	}
	if parsed.Path == "" || parsed.Path == "/" {
		return Config{}, errors.New("DATABASE_URL must include a database name")
	}

	if value := strings.TrimSpace(getenv("AUTO_MIGRATE")); value != "" {
		parsedBool, err := strconv.ParseBool(value)
		if err != nil {
			return Config{}, errors.New("AUTO_MIGRATE must be true or false")
		}
		cfg.AutoMigrate = parsedBool
	}

	if value := strings.TrimSpace(getenv("LOG_LEVEL")); value != "" {
		level, err := parseLogLevel(value)
		if err != nil {
			return Config{}, err
		}
		cfg.LogLevel = level
	}

	if value := strings.TrimSpace(getenv("PAIRING_TTL_MINUTES")); value != "" {
		minutes, err := strconv.Atoi(value)
		if err != nil || minutes <= 0 {
			return Config{}, errors.New("PAIRING_TTL_MINUTES must be a positive integer")
		}
		cfg.PairingTTL = time.Duration(minutes) * time.Minute
	}

	if value := strings.TrimSpace(getenv("ENABLE_RECURRING_SCHEDULER")); value != "" {
		parsedBool, err := strconv.ParseBool(value)
		if err != nil {
			return Config{}, errors.New("ENABLE_RECURRING_SCHEDULER must be true or false")
		}
		cfg.EnableRecurringScheduler = parsedBool
	}

	if value := strings.TrimSpace(getenv("RECURRING_TICKER_MINUTES")); value != "" {
		minutes, err := strconv.Atoi(value)
		if err != nil || minutes <= 0 {
			return Config{}, errors.New("RECURRING_TICKER_MINUTES must be a positive integer")
		}
		cfg.RecurringTicker = time.Duration(minutes) * time.Minute
	}

	if value := strings.TrimSpace(getenv("ENABLE_AI")); value != "" {
		parsedBool, err := strconv.ParseBool(value)
		if err != nil {
			return Config{}, errors.New("ENABLE_AI must be true or false")
		}
		cfg.EnableAI = parsedBool
	}

	cfg.OllamaBaseURL = envOrDefault(getenv, "OLLAMA_BASE_URL", cfg.OllamaBaseURL)
	cfg.OllamaModel = envOrDefault(getenv, "OLLAMA_MODEL", cfg.OllamaModel)

	if value := strings.TrimSpace(getenv("AI_MAX_CONCURRENCY")); value != "" {
		concurrency, err := strconv.Atoi(value)
		if err != nil || concurrency <= 0 {
			return Config{}, errors.New("AI_MAX_CONCURRENCY must be a positive integer")
		}
		cfg.AIMaxConcurrency = concurrency
	}

	if cfg.EnableAI {
		if strings.TrimSpace(cfg.OllamaBaseURL) == "" {
			return Config{}, errors.New("OLLAMA_BASE_URL is required when ENABLE_AI is true")
		}
		if strings.TrimSpace(cfg.OllamaModel) == "" {
			return Config{}, errors.New("OLLAMA_MODEL is required when ENABLE_AI is true")
		}

		parsedBaseURL, err := url.Parse(cfg.OllamaBaseURL)
		if err != nil || parsedBaseURL.Host == "" ||
			(parsedBaseURL.Scheme != "http" && parsedBaseURL.Scheme != "https") {
			return Config{}, errors.New("OLLAMA_BASE_URL must be a valid http(s) URL")
		}
	}

	durations := []struct {
		key     string
		target  *time.Duration
		example string
	}{
		{"DB_CONNECT_TIMEOUT", &cfg.DBConnectTimeout, "5s"},
		{"DB_QUERY_TIMEOUT", &cfg.DBQueryTimeout, "3s"},
		{"HTTP_READ_TIMEOUT", &cfg.HTTPReadTimeout, "5s"},
		{"HTTP_WRITE_TIMEOUT", &cfg.HTTPWriteTimeout, "10s"},
		{"HTTP_IDLE_TIMEOUT", &cfg.HTTPIdleTimeout, "60s"},
		{"SHUTDOWN_TIMEOUT", &cfg.ShutdownTimeout, "10s"},
		{"AI_TIMEOUT", &cfg.AITimeout, "240s"},
		{"AI_ANALYSIS_TIMEOUT", &cfg.AIAnalysisTimeout, "300s"},
		{"AI_DB_TIMEOUT", &cfg.AIDBTimeout, "5s"},
	}

	for _, item := range durations {
		value, err := parseDuration(getenv, item.key, *item.target, item.example)
		if err != nil {
			return Config{}, err
		}
		*item.target = value
	}

	return cfg, nil
}

func parseLogLevel(value string) (slog.Level, error) {
	switch strings.ToLower(strings.TrimSpace(value)) {
	case "debug":
		return slog.LevelDebug, nil
	case "info":
		return slog.LevelInfo, nil
	case "warn", "warning":
		return slog.LevelWarn, nil
	case "error":
		return slog.LevelError, nil
	default:
		return 0, errors.New("LOG_LEVEL must be one of debug, info, warn, error")
	}
}

func parseDuration(getenv func(string) string, key string, fallback time.Duration, example string) (time.Duration, error) {
	value := strings.TrimSpace(getenv(key))
	if value == "" {
		return fallback, nil
	}

	duration, err := time.ParseDuration(value)
	if err != nil {
		return 0, fmt.Errorf("%s must be a valid duration (e.g. %s)", key, example)
	}
	if duration <= 0 {
		return 0, fmt.Errorf("%s must be greater than zero", key)
	}
	return duration, nil
}

func envOrDefault(getenv func(string) string, key string, fallback string) string {
	value := strings.TrimSpace(getenv(key))
	if value == "" {
		return fallback
	}
	return value
}

// DatabaseHost returns only the host part of DATABASE_URL, safe for logs.
func (c Config) DatabaseHost() string {
	parsed, err := url.Parse(c.DatabaseURL)
	if err != nil {
		return ""
	}
	return parsed.Hostname()
}

// LogValue implements slog.LogValuer and prevents accidental secret logging.
func (c Config) LogValue() slog.Value {
	return slog.GroupValue(
		slog.String("app_env", c.AppEnv),
		slog.String("http_addr", c.HTTPAddr),
		slog.String("database_host", c.DatabaseHost()),
		slog.Bool("auto_migrate", c.AutoMigrate),
		slog.Duration("pairing_ttl", c.PairingTTL),
		slog.Duration("recurring_ticker", c.RecurringTicker),
		slog.Bool("recurring_scheduler_enabled", c.EnableRecurringScheduler),
		slog.Bool("ai_enabled", c.EnableAI),
		slog.String("ai_model", c.OllamaModel),
		slog.Duration("ai_timeout", c.AITimeout),
		slog.Duration("ai_analysis_timeout", c.AIAnalysisTimeout),
		slog.Duration("ai_db_timeout", c.AIDBTimeout),
		slog.Int("ai_max_concurrency", c.AIMaxConcurrency),
		slog.String("log_level", c.LogLevel.String()),
	)
}
