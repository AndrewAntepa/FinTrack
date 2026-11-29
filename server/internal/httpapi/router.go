package httpapi

import (
	"log/slog"
	"net/http"
	"time"

	"github.com/go-chi/chi/v5"
)

// NewRouter builds the HTTP router.
func NewRouter(
	logger *slog.Logger,
	health *HealthHandler,
	authHandler *AuthHandler,
	authService AuthService,
	accountsHandler *AccountsHandler,
	transactionsHandler *TransactionsHandler,
	transfersHandler *TransfersHandler,
	debtsHandler *DebtsHandler,
	goalsHandler *GoalsHandler,
	budgetsHandler *BudgetsHandler,
	recurringHandler *RecurringHandler,
	favoritesHandler *FavoritesHandler,
	classRulesHandler *ClassRulesHandler,
	categoriesHandler *CategoriesHandler,
	syncHandler *SyncHandler,
	adminHandler *AdminHandler,
	aiHandler *AIHandler,
) http.Handler {
	router := chi.NewRouter()

	router.Use(RequestID)
	router.Use(RequestLogger(logger))
	router.Use(Recoverer(logger))

	router.Get("/healthz", health.Healthz)
	router.Get("/readyz", health.Readyz)

	router.Route("/api/v1", func(api chi.Router) {
		// Auth applies to every /api/v1 route except POST /api/v1/auth/pair.
		api.Use(func(next http.Handler) http.Handler {
			protected := AuthMiddleware(authService, logger)(next)
			return http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
				if r.Method == http.MethodPost && r.URL.Path == "/api/v1/auth/pair" {
					next.ServeHTTP(w, r)
					return
				}
				protected.ServeHTTP(w, r)
			})
		})

		// Pairing is intentionally public; pairing codes are created only via CLI.
		// The route-level limiter protects it when the API is exposed through
		// Tailscale Funnel or another public proxy.
		pairingLimiter := newPairingRateLimiter(5, 5*time.Minute)
		api.With(pairingLimiter.Middleware()).Post("/auth/pair", authHandler.Pair)
		api.Get("/me", authHandler.Me)
		api.Post("/auth/logout", authHandler.Logout)

		api.Get("/accounts", accountsHandler.List)
		api.Post("/accounts", accountsHandler.Create)
		api.Get("/accounts/{id}", accountsHandler.Get)
		api.Patch("/accounts/{id}", accountsHandler.Patch)
		api.Delete("/accounts/{id}", accountsHandler.Delete)
		api.Get("/accounts/{id}/adjustments", accountsHandler.ListAdjustments)
		api.Post("/accounts/{id}/adjustments", accountsHandler.CreateAdjustment)

		api.Get("/transactions", transactionsHandler.List)
		api.Post("/transactions", transactionsHandler.Create)
		api.Get("/transactions/{id}", transactionsHandler.Get)
		api.Patch("/transactions/{id}", transactionsHandler.Patch)
		api.Delete("/transactions/{id}", transactionsHandler.Delete)
		api.Post("/transactions/{id}/void", transactionsHandler.Void)

		api.Post("/transfers", transfersHandler.Transfer)
		api.Post("/credit-card-repayments", transfersHandler.CreditCardRepayment)

		api.Get("/debts", debtsHandler.List)
		api.Post("/debts", debtsHandler.Create)
		api.Get("/debts/{id}", debtsHandler.Get)
		api.Patch("/debts/{id}", debtsHandler.Patch)
		api.Delete("/debts/{id}", debtsHandler.Delete)
		api.Get("/debts/{id}/repayments", debtsHandler.ListRepayments)
		api.Post("/debts/{id}/repayments", debtsHandler.CreateRepayment)

		api.Get("/goals", goalsHandler.List)
		api.Post("/goals", goalsHandler.Create)
		api.Get("/goals/{id}", goalsHandler.Get)
		api.Patch("/goals/{id}", goalsHandler.Patch)
		api.Delete("/goals/{id}", goalsHandler.Delete)
		api.Post("/goals/{id}/deposits", goalsHandler.Deposit)
		api.Post("/goals/{id}/withdrawals", goalsHandler.Withdraw)

		api.Get("/budgets", budgetsHandler.List)
		api.Post("/budgets", budgetsHandler.Create)
		api.Get("/budgets/{id}", budgetsHandler.Get)
		api.Patch("/budgets/{id}", budgetsHandler.Patch)
		api.Delete("/budgets/{id}", budgetsHandler.Delete)

		api.Get("/recurring", recurringHandler.List)
		api.Post("/recurring", recurringHandler.Create)
		api.Get("/recurring/{id}", recurringHandler.Get)
		api.Patch("/recurring/{id}", recurringHandler.Patch)
		api.Delete("/recurring/{id}", recurringHandler.Delete)

		api.Get("/favorites", favoritesHandler.List)
		api.Post("/favorites", favoritesHandler.Create)
		api.Get("/favorites/{id}", favoritesHandler.Get)
		api.Patch("/favorites/{id}", favoritesHandler.Patch)
		api.Delete("/favorites/{id}", favoritesHandler.Delete)

		api.Get("/classification-rules", classRulesHandler.List)
		api.Post("/classification-rules", classRulesHandler.Create)
		api.Get("/classification-rules/{id}", classRulesHandler.Get)
		api.Patch("/classification-rules/{id}", classRulesHandler.Patch)
		api.Delete("/classification-rules/{id}", classRulesHandler.Delete)

		api.Get("/categories", categoriesHandler.List)
		api.Post("/categories", categoriesHandler.Create)
		api.Patch("/categories/{id}", categoriesHandler.Patch)
		api.Delete("/categories/{id}", categoriesHandler.Delete)

		api.Get("/sync/pull", syncHandler.Pull)
		api.Post("/sync/push", syncHandler.Push)

		api.Post("/admin/run-recurring", adminHandler.RunRecurring)

		api.Get("/ai/health", aiHandler.Health)
		api.Get("/ai/snapshot", aiHandler.Snapshot)
		api.Post("/ai/chat", aiHandler.Chat)
		api.Post("/ai/analysis", aiHandler.Analysis)
	})

	router.NotFound(func(w http.ResponseWriter, _ *http.Request) {
		writeJSON(w, http.StatusNotFound, map[string]string{"status": "not_found"})
	})
	router.MethodNotAllowed(func(w http.ResponseWriter, _ *http.Request) {
		writeJSON(w, http.StatusMethodNotAllowed, map[string]string{"status": "method_not_allowed"})
	})

	return router
}
