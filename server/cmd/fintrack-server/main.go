package main

import (
	"context"
	"errors"
	"flag"
	"fmt"
	"log/slog"
	"net/http"
	"net/url"
	"os"
	"os/signal"
	"strings"
	"syscall"
	"time"

	"github.com/andrew/fintrack/server/internal/accounts"
	"github.com/andrew/fintrack/server/internal/ai"
	"github.com/andrew/fintrack/server/internal/auth"
	"github.com/andrew/fintrack/server/internal/budgets"
	"github.com/andrew/fintrack/server/internal/categories"
	"github.com/andrew/fintrack/server/internal/classrules"
	"github.com/andrew/fintrack/server/internal/config"
	"github.com/andrew/fintrack/server/internal/db"
	"github.com/andrew/fintrack/server/internal/debts"
	"github.com/andrew/fintrack/server/internal/favorites"
	"github.com/andrew/fintrack/server/internal/goals"
	"github.com/andrew/fintrack/server/internal/httpapi"
	"github.com/andrew/fintrack/server/internal/recurring"
	"github.com/andrew/fintrack/server/internal/sync"
	"github.com/andrew/fintrack/server/internal/transactions"
	"github.com/andrew/fintrack/server/internal/transfers"
	"github.com/andrew/fintrack/server/internal/version"
)

func main() {
	os.Exit(run())
}

func run() int {
	args := os.Args[1:]

	// version must work without DATABASE_URL.
	if len(args) > 0 && args[0] == "version" {
		fmt.Fprintf(os.Stdout, "fintrack-server %s (%s)\n", version.Version, version.Commit)
		return 0
	}

	cfg, err := config.Load()
	if err != nil {
		fmt.Fprintf(os.Stderr, "configuration error: %v\n", err)
		return 1
	}

	logger := newLogger(cfg.LogLevel)

	if err := execute(cfg, logger, args); err != nil {
		logger.Error("fatal error", "error", redactError(err, cfg.DatabaseURL))
		return 1
	}
	return 0
}

func redactError(err error, databaseURL string) string {
	if err == nil {
		return ""
	}

	message := err.Error()
	if databaseURL == "" {
		return message
	}

	message = strings.ReplaceAll(message, databaseURL, "***")

	if parsed, parseErr := url.Parse(databaseURL); parseErr == nil {
		if parsed.User != nil {
			if password, ok := parsed.User.Password(); ok && password != "" {
				message = strings.ReplaceAll(message, password, "***")
			}
		}
	}
	return message
}

func execute(cfg config.Config, logger *slog.Logger, args []string) error {
	if len(args) == 0 {
		return serve(cfg, logger)
	}

	switch args[0] {
	case "serve":
		return serve(cfg, logger)
	case "migrate":
		return runMigrate(cfg, logger, args[1:])
	case "admin":
		return runAdmin(cfg, logger, args[1:])
	default:
		return fmt.Errorf("unknown command %q (expected: serve, migrate up|down, admin, version)", args[0])
	}
}

func runMigrate(cfg config.Config, logger *slog.Logger, args []string) error {
	if len(args) != 1 {
		return errors.New("usage: fintrack-server migrate up|down")
	}

	direction := args[0]
	if direction != "up" && direction != "down" {
		return fmt.Errorf("unknown migration direction %q (expected: up or down)", direction)
	}

	if err := db.RunMigrations(cfg.DatabaseURL, direction); err != nil {
		return err
	}

	logger.Info("migrations completed", "direction", direction)
	return nil
}

func runAdmin(cfg config.Config, logger *slog.Logger, args []string) error {
	if len(args) == 0 {
		return errors.New("usage: fintrack-server admin create-pairing-code --device-name=NAME --platform=android|pc|other")
	}

	switch args[0] {
	case "create-pairing-code":
		return runCreatePairingCode(cfg, logger, args[1:])
	default:
		return fmt.Errorf("unknown admin command %q", args[0])
	}
}

func runCreatePairingCode(cfg config.Config, logger *slog.Logger, args []string) error {
	flags := flag.NewFlagSet("admin create-pairing-code", flag.ContinueOnError)
	flags.SetOutput(os.Stderr)
	deviceName := flags.String("device-name", "", "device name (required)")
	platform := flags.String("platform", "", "android, pc, or other (required)")

	if err := flags.Parse(args); err != nil {
		return err
	}

	name := strings.TrimSpace(*deviceName)
	normalizedPlatform := strings.ToLower(strings.TrimSpace(*platform))
	if name == "" {
		return errors.New("--device-name is required")
	}
	if !auth.ValidPlatform(normalizedPlatform) {
		return errors.New("--platform must be android, pc, or other")
	}

	ctx := context.Background()
	database, err := db.Open(ctx, cfg.DatabaseURL, cfg.DBConnectTimeout, cfg.DBQueryTimeout)
	if err != nil {
		return err
	}
	defer database.Close()

	service := auth.NewService(database.Pool(), cfg.PairingTTL, logger)
	result, err := service.CreatePairingCode(ctx, name, normalizedPlatform)
	if err != nil {
		return err
	}

	fmt.Fprintf(os.Stdout, "code: %s\nexpires_at: %s\n", result.Code, result.ExpiresAt.UTC().Format(time.RFC3339))
	return nil
}

func serve(cfg config.Config, logger *slog.Logger) error {
	if cfg.AutoMigrate {
		if err := db.RunMigrations(cfg.DatabaseURL, "up"); err != nil {
			return fmt.Errorf("automatic migration failed: %w", err)
		}
		logger.Info("automatic migrations applied")
	}

	ctx, stop := signal.NotifyContext(context.Background(), os.Interrupt, syscall.SIGTERM)
	defer stop()

	database, err := db.Open(ctx, cfg.DatabaseURL, cfg.DBConnectTimeout, cfg.DBQueryTimeout)
	if err != nil {
		return err
	}
	defer database.Close()

	health := httpapi.NewHealthHandler(database, logger, cfg.DBQueryTimeout)
	authService := auth.NewService(database.Pool(), cfg.PairingTTL, logger)
	authHandler := httpapi.NewAuthHandler(authService, logger)
	accountsService := accounts.NewService(database.Pool())
	accountsHandler := httpapi.NewAccountsHandler(accountsService, logger)
	transactionsService := transactions.NewService(database.Pool())
	transactionsHandler := httpapi.NewTransactionsHandler(transactionsService, logger)
	transfersService := transfers.NewService(database.Pool())
	transfersHandler := httpapi.NewTransfersHandler(transfersService, logger)
	debtsService := debts.NewService(database.Pool())
	debtsHandler := httpapi.NewDebtsHandler(debtsService, logger)
	goalsService := goals.NewService(database.Pool())
	goalsHandler := httpapi.NewGoalsHandler(goalsService, logger)
	budgetsService := budgets.NewService(database.Pool())
	budgetsHandler := httpapi.NewBudgetsHandler(budgetsService, logger)
	recurringService := recurring.NewService(database.Pool())
	recurringHandler := httpapi.NewRecurringHandler(recurringService, logger)
	favoritesService := favorites.NewService(database.Pool())
	favoritesHandler := httpapi.NewFavoritesHandler(favoritesService, logger)
	categoriesService := categories.NewService(database.Pool())
	categoriesHandler := httpapi.NewCategoriesHandler(categoriesService, logger)
	classRulesService := classrules.NewService(database.Pool())
	classRulesHandler := httpapi.NewClassRulesHandler(classRulesService, logger)
	syncService := sync.NewService(database.Pool())
	syncHandler := httpapi.NewSyncHandler(syncService, logger)
	recurringGenerator := recurring.NewGenerator(database.Pool(), logger)
	adminHandler := httpapi.NewAdminHandler(recurringGenerator, logger)

	var aiClient *ai.Client
	aiMetrics := ai.NewMetrics(database.Pool(), cfg.AIDBTimeout)
	var chatService *ai.ChatService
	if cfg.EnableAI {
		httpTimeout := cfg.AITimeout
		if cfg.AIAnalysisTimeout > httpTimeout {
			httpTimeout = cfg.AIAnalysisTimeout
		}
		aiClient = ai.NewClient(ai.Options{
			BaseURL:        cfg.OllamaBaseURL,
			Model:          cfg.OllamaModel,
			Timeout:        httpTimeout,
			MaxConcurrency: cfg.AIMaxConcurrency,
		}, logger)
		chatService = ai.NewChatService(aiClient, aiMetrics, cfg.AITimeout, cfg.AIAnalysisTimeout)
		logger.Info("AI enabled", "model", cfg.OllamaModel)
	} else {
		logger.Info("AI disabled")
	}
	aiHandler := httpapi.NewAIHandler(aiClient, aiMetrics, chatService, cfg.EnableAI, logger)

	handler := httpapi.NewRouter(
		logger,
		health,
		authHandler,
		authService,
		accountsHandler,
		transactionsHandler,
		transfersHandler,
		debtsHandler,
		goalsHandler,
		budgetsHandler,
		recurringHandler,
		favoritesHandler,
		classRulesHandler,
		categoriesHandler,
		syncHandler,
		adminHandler,
		aiHandler,
	)

	var scheduler *recurring.Scheduler
	if cfg.EnableRecurringScheduler {
		scheduler = recurring.NewScheduler(recurringGenerator, cfg.RecurringTicker, logger)
		go scheduler.Run(ctx)
		defer func() {
			stop()
			scheduler.Wait()
		}()
		logger.Info("recurring scheduler started", "interval", cfg.RecurringTicker)
	}

	server := &http.Server{
		Addr:              cfg.HTTPAddr,
		Handler:           handler,
		ReadHeaderTimeout: 5 * time.Second,
		ReadTimeout:       cfg.HTTPReadTimeout,
		WriteTimeout:      cfg.HTTPWriteTimeout,
		IdleTimeout:       cfg.HTTPIdleTimeout,
	}

	serverErr := make(chan error, 1)
	go func() {
		if err := server.ListenAndServe(); err != nil && !errors.Is(err, http.ErrServerClosed) {
			serverErr <- err
		}
	}()

	logger.Info("http server started",
		"app_env", cfg.AppEnv,
		"http_addr", cfg.HTTPAddr,
		"database_host", cfg.DatabaseHost(),
		"auto_migrate", cfg.AutoMigrate,
		"version", version.Version,
		"commit", version.Commit,
	)

	select {
	case err := <-serverErr:
		return fmt.Errorf("http server failed: %w", err)
	case <-ctx.Done():
		logger.Info("shutdown signal received")
	}

	shutdownCtx, cancel := context.WithTimeout(context.Background(), cfg.ShutdownTimeout)
	defer cancel()

	if err := server.Shutdown(shutdownCtx); err != nil {
		_ = server.Close()
		return fmt.Errorf("http server shutdown failed: %w", err)
	}

	logger.Info("http server stopped")
	return nil
}

func newLogger(level slog.Level) *slog.Logger {
	return slog.New(slog.NewJSONHandler(os.Stdout, &slog.HandlerOptions{
		Level: level,
	}))
}
