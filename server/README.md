# FinTrack Server — Skeleton + Device Auth

Server-side foundation for FinTrack synchronization.

Current step contains:

- Go HTTP server (chi)
- PostgreSQL connection pool (pgx)
- SQL migrations (golang-migrate, embedded)
- `/healthz` and `/readyz`
- Device auth with CLI-created pairing codes and opaque bearer tokens
- Docker Compose for `postgres + api`
- Structured JSON logs, request IDs, panic recovery, graceful shutdown

> Domain entities and sync are not implemented yet. Android code is not touched.

---

## Requirements

- Linux (or any Docker host)
- Docker Engine 24+
- Docker Compose v2 (`docker compose`)
- Optional for local development: Go 1.23+

For an old laptop, 2 GB RAM is enough for this skeleton. The API binary is small; PostgreSQL is the main memory consumer.

---

## Quick start (5 minutes)

```bash
cd server
cp .env.example .env
```

Open `.env` and set a password. **The password must match in two places:**

```dotenv
POSTGRES_PASSWORD=your_strong_password
DATABASE_URL=postgres://fintrack:your_strong_password@db:5432/fintrack?sslmode=disable
```

If the password contains `@`, `:`, `/`, or other URL-special characters, URL-encode it inside `DATABASE_URL`.

Start:

```bash
docker compose up -d --build
docker compose ps
```

Expected: `db` is `healthy`, `api` is `running`.

Check endpoints:

```bash
curl -fsS http://127.0.0.1:8080/healthz
# {"status":"ok"}

curl -fsS http://127.0.0.1:8080/readyz
# {"status":"ok"}
```

Check migrations:

```bash
docker compose exec db psql -U fintrack -d fintrack -c '\dt'
```

Or from the host, if `psql` is installed and `DATABASE_URL` points to `127.0.0.1`:

```bash
psql "$DATABASE_URL" -c '\dt'
```

You should see `app_meta`, `schema_migrations`, `users`, `devices`, `pairing_codes`, and `audit_log`.

Check logs:

```bash
docker compose logs -f api
```

Logs are structured JSON. `DATABASE_URL` and passwords are not logged.

---

## Configuration

All configuration comes from environment variables. There are no hardcoded secrets.

| Variable | Required | Default | Description |
|---|---:|---|---|
| `APP_ENV` | no | `development` | Environment name for logs |
| `HTTP_ADDR` | no | `:8080` | HTTP listen address |
| `DATABASE_URL` | **yes** | — | PostgreSQL URL (`postgres://` or `postgresql://`) |
| `LOG_LEVEL` | no | `info` | `debug`, `info`, `warn`, `error` |
| `AUTO_MIGRATE` | no | `false` | Run `migrate up` on server start |
| `ENABLE_RECURRING_SCHEDULER` | no | `true` | Start the background recurring generator |
| `RECURRING_TICKER_MINUTES` | no | `5` | Recurring scheduler interval in minutes |
| `PAIRING_TTL_MINUTES` | no | `10` | Pairing code lifetime, minutes |
| `DB_CONNECT_TIMEOUT` | no | `5s` | Initial DB connect/ping timeout |
| `DB_QUERY_TIMEOUT` | no | `3s` | Per-request DB ping timeout |
| `HTTP_READ_TIMEOUT` | no | `5s` | HTTP read timeout |
| `HTTP_WRITE_TIMEOUT` | no | `10s` | HTTP write timeout |
| `HTTP_IDLE_TIMEOUT` | no | `60s` | HTTP keep-alive idle timeout |
| `SHUTDOWN_TIMEOUT` | no | `10s` | Graceful shutdown timeout |

Compose reads `.env` automatically for `${POSTGRES_PASSWORD}` and passes the file to the `api` container via `env_file`.

### Local run without Docker

PostgreSQL must be running and reachable. Use a localhost URL:

```bash
export APP_ENV=development
export HTTP_ADDR=:8080
export DATABASE_URL='postgres://fintrack:your_strong_password@127.0.0.1:5432/fintrack?sslmode=disable'
export LOG_LEVEL=info
export AUTO_MIGRATE=true
export PAIRING_TTL_MINUTES=10

go run ./cmd/fintrack-server
```

`go.sum` is committed. If you update dependencies, run `go mod tidy` and commit the updated `go.mod`/`go.sum`.

To run migrations from the host against the Compose database:

```bash
export DATABASE_URL='postgres://fintrack:your_strong_password@127.0.0.1:5432/fintrack?sslmode=disable'
go run ./cmd/fintrack-server migrate up
```

---

## Migrations

Migrations are embedded into the binary and run with `golang-migrate`.

```bash
# Apply all migrations
docker compose run --rm api migrate up

# Roll back exactly one step (destructive)
docker compose run --rm api migrate down
```

`AUTO_MIGRATE=true` runs migrations on startup. The migration is idempotent: restarting the container does not reapply it.

Current migrations:

- `0001_init` — creates infrastructure table `app_meta` and seeds `schema_epoch=1`.
- `0002_auth` — creates `users`, `devices`, `pairing_codes`, `audit_log`, seeds the single user, and indexes `pairing_codes.expires_at`.
- `0003_accounts` — creates `accounts` and `balance_adjustments`, with user/sort/account indexes.
- `0004_transactions` — creates `tx` for expense/income, soft delete, void, and idempotency.
- `0005_transfer_op_group` — replaces the unique `op_group_id` index with a non-unique lookup index for composite operations.
- `0006_debts` — creates `debts` and `debt_repayments`.
- `0007_goals` — creates `goals` for savings goals and goal_initial/deposit/withdraw flows.
- `0008_reference_entities` — creates `budgets`, `recurring_tx`, `favorite_tx`, and `user_classification_rules` (CRUD only, no balance side effects).
- `0009_sync_state` — creates `device_sync_state` for per-device pull cursors and resync flags.
- `0010_sync_operations` — creates `sync_operations` (push idempotency log).

`migrate down` removes exactly one migration (sync operations, sync state, reference entities, goals, debts, op_group index, transactions, accounts, auth, `app_meta`). Use it only in development.

---

## Makefile

```bash
make build          # build ./bin/fintrack-server
make run            # go run ./cmd/fintrack-server
make test           # go test ./...
make fmt            # go fmt ./...
make tidy           # go mod tidy
make clean          # remove ./bin

make migrate-up     # docker compose run --rm api migrate up
make migrate-down   # docker compose run --rm api migrate down

make docker-up      # docker compose up -d --build
make docker-down    # docker compose down
make docker-logs    # docker compose logs -f api
```

---

## Data persistence

PostgreSQL data is stored in the named volume `fintrack_pgdata`.

```bash
# Stop containers, keep data
docker compose down

# Start again, data remains
docker compose up -d
```

To verify persistence:

```bash
docker compose exec db psql -U fintrack -d fintrack -c 'select * from app_meta;'
docker compose down
docker compose up -d
docker compose exec db psql -U fintrack -d fintrack -c 'select * from app_meta;'
```

To wipe all data (dangerous):

```bash
docker compose down -v
```

---

## Health endpoints

### `GET /healthz`

Liveness. Does **not** touch the database. Always returns `200`:

```json
{"status":"ok"}
```

### `GET /readyz`

Readiness. Executes `SELECT 1` against PostgreSQL.

- `200` when the database is reachable:

```json
{"status":"ok"}
```

- `503` when unavailable:

```json
{"status":"unavailable","reason":"database unavailable"}
```

The actual database error is logged server-side, not returned to the client.

---

## Device authentication

Pairing codes are created **only via CLI**. There is intentionally no HTTP endpoint for creating them.

### Create a pairing code

```bash
docker compose run --rm api admin create-pairing-code \
  --device-name="Pixel 8" \
  --platform=android
```

Example output:

```text
code: ABCD2345
expires_at: 2026-11-22T10:10:00Z
```

- Code length: 8
- Alphabet: `ABCDEFGHJKMNPQRSTUVWXYZ23456789` (no `0`, `O`, `1`, `I`, `L`)
- TTL: `PAIRING_TTL_MINUTES` (default 10 minutes)
- One-time use

### Pair a device

```bash
curl -sS -X POST http://127.0.0.1:8080/api/v1/auth/pair \
  -H 'Content-Type: application/json' \
  -d '{"code":"ABCD2345","device_name":"Pixel 8","platform":"android"}'
```

Response `200`:

```json
{
  "device_id": "…",
  "user_id": "00000000-0000-0000-0000-000000000001",
  "token": "opaque-bearer-token"
}
```

The raw token is returned **once**. The server stores only its SHA-256 hash.

Possible errors:

- `400 {"error":"invalid_request"}` — malformed body or invalid `platform`
- `401 {"error":"invalid_pairing_code"}` — missing, expired, or already used code

### Get current identity

```bash
curl -sS http://127.0.0.1:8080/api/v1/me \
  -H "Authorization: Bearer $TOKEN"
```

Response `200`:

```json
{
  "user_id": "00000000-0000-0000-0000-000000000001",
  "device_id": "…",
  "device_name": "Pixel 8",
  "platform": "android"
}
```

### Logout

```bash
curl -sS -X POST http://127.0.0.1:8080/api/v1/auth/logout \
  -H "Authorization: Bearer $TOKEN" \
  -o /dev/null -w '%{http_code}\n'
```

Response `204`. After logout, the token is rejected with `401 {"error":"unauthorized"}`.

Authentication middleware checks `Authorization: Bearer <token>` for every `/api/v1/*` route except `/api/v1/auth/pair`. It updates `devices.last_seen_at` at most once per minute per device.

### Integration tests

Unit tests use an in-memory fake and run with:

```bash
go test ./...
```

Real-database tests are skipped by default. To run them against a dedicated test database:

```bash
export TEST_DATABASE_URL='postgres://fintrack:password@127.0.0.1:5432/fintrack_test?sslmode=disable'
go test ./internal/auth -run TestAuthServiceIntegration -count=1
```

The test applies migrations and cleans up created devices/pairing codes.

---

## Goals (6)

| Method | Path | Description |
|---|---|---|
| `GET` | `/api/v1/goals` | List active goals (`status` optional) |
| `POST` | `/api/v1/goals` | Create goal (optional initial savings) |
| `GET` | `/api/v1/goals/{id}` | Get goal |
| `PATCH` | `/api/v1/goals/{id}` | Update metadata/target |
| `DELETE` | `/api/v1/goals/{id}` | Soft delete; rejected if savings remain |
| `POST` | `/api/v1/goals/{id}/deposits` | Add savings from an account |
| `POST` | `/api/v1/goals/{id}/withdrawals` | Return savings to an account |

Goal operations atomically update `goals.saved_amount_minor` and the account balance. `goal_initial`, `goal_deposit`, and `goal_withdraw` transactions are excluded from income/expense analytics. Status auto-transitions between `active` and `completed`.

Deposit example:

```bash
curl -sS -X POST http://127.0.0.1:8080/api/v1/goals/$GOAL_ID/deposits \
  -H "Authorization: Bearer $TOKEN" \
  -H 'Content-Type: application/json' \
  -d '{"account_id":"'$ACCOUNT_ID'","amount_minor":50000,"occurred_on":"2026-11-22","operation_id":"00000000-0000-4000-8000-000000000030"}'
```

Errors include `insufficient_funds`, `insufficient_saved`, `goal_has_savings`, `account_not_found`, `operation_conflict`.

---

## Reference entities (7)

Budgets, recurring templates, favorites, and classification rules are pure CRUD. They do not create transactions and do not change balances.

| Method | Path | Description |
|---|---|---|
| `GET` | `/api/v1/budgets` | List budgets |
| `POST` | `/api/v1/budgets` | Create budget |
| `GET` | `/api/v1/budgets/{id}` | Get budget |
| `PATCH` | `/api/v1/budgets/{id}` | Update budget |
| `DELETE` | `/api/v1/budgets/{id}` | Soft delete |
| `GET` | `/api/v1/recurring` | List recurring templates (`is_active` optional) |
| `POST` | `/api/v1/recurring` | Create recurring template |
| `GET` | `/api/v1/recurring/{id}` | Get recurring template |
| `PATCH` | `/api/v1/recurring/{id}` | Update recurring template |
| `DELETE` | `/api/v1/recurring/{id}` | Soft delete |
| `GET` | `/api/v1/favorites` | List favorite templates |
| `POST` | `/api/v1/favorites` | Create favorite template |
| `GET` | `/api/v1/favorites/{id}` | Get favorite template |
| `PATCH` | `/api/v1/favorites/{id}` | Update favorite template |
| `DELETE` | `/api/v1/favorites/{id}` | Soft delete |
| `GET` | `/api/v1/classification-rules` | List classification rules |
| `POST` | `/api/v1/classification-rules` | Create classification rule |
| `GET` | `/api/v1/classification-rules/{id}` | Get classification rule |
| `PATCH` | `/api/v1/classification-rules/{id}` | Update classification rule |
| `DELETE` | `/api/v1/classification-rules/{id}` | Soft delete |

Rules:

- `limit_minor` and `amount_minor` must be positive; `warning_threshold_percent` is `1..100`.
- `account_id` must reference an active account of the current user (`404 account_not_found`).
- Recurring `next_run_on` starts equal to `start_on`; changing `frequency` or `start_on` moves it forward to `start_on` if it would fall behind. No transactions are generated.
- Favorite names are unique per user among non-deleted rows (`409 name_exists`).
- `spending_type` is `necessary`, `wants`, `impulsive`, or `regular`.
- Dates use `YYYY-MM-DD`; `end_on >= start_on`.

---

## Sync pull (8a)

| Method | Path | Description |
|---|---|---|
| `GET` | `/api/v1/sync/pull` | Changes newer than the `(updated_at, id)` cursor |

Query parameters:

| Parameter | Required | Description |
|---|---:|---|
| `since` | no | RFC3339 timestamp; empty means a full pull from 1970-01-01 |
| `since_id` | no | UUID tie-breaker for `since`; defaults to the zero UUID |
| `limit` | no | Page size, default 500, maximum 2000 |

The response contains `changes` grouped by entity, `next_cursor`, `has_more`, `requires_full_resync`, and `server_time`:

```json
{
  "changes": {
    "accounts": [],
    "transactions": [],
    "debts": [],
    "debt_repayments": [],
    "goals": [],
    "budgets": [],
    "recurring_tx": [],
    "favorite_tx": [],
    "user_classification_rules": [],
    "balance_adjustments": []
  },
  "next_cursor": {"updated_at": "2026-11-23T10:00:00Z", "id": "00000000-0000-0000-0000-000000000000"},
  "has_more": false,
  "requires_full_resync": false,
  "server_time": "2026-11-23T10:00:01Z"
}
```

Rules:

- Rows are ordered by `(updated_at, id)` ascending across all entities; when `has_more` is true, repeat with `next_cursor`.
- Soft-deleted rows are included as tombstones with `deleted_at` set.
- `debt_repayments` and `balance_adjustments` have no `updated_at`/`revision`; the server uses `created_at` and `revision = 1`.
- A cursor older than 180 days returns `requires_full_resync: true` and no changes. An empty `since` (or 1970-01-01) performs a full pull.
- Every successful pull updates `device_sync_state` for the current device. If `full_resync_required` is set, it is returned once and then cleared.
- Push, outbox, and server-side recurring generation are not implemented yet.

---

## Sync push (8b)

| Method | Path | Description |
|---|---|---|
| `POST` | `/api/v1/sync/push` | Apply a batch of client CRUD operations |

Request:

```json
{
  "device_id": "optional-for-check",
  "operations": [
    {
      "operation_id": "00000000-0000-4000-8000-000000000001",
      "entity": "account",
      "action": "create",
      "base_revision": null,
      "client_updated_at": "2026-11-23T10:00:00Z",
      "data": {"id": "00000000-0000-4000-8000-000000000010", "name": "Cash", "type": "cash"}
    }
  ]
}
```

Response:

```json
{
  "results": [
    {
      "operation_id": "00000000-0000-4000-8000-000000000001",
      "status": "applied",
      "server_entity": {"...": "..."},
      "error": null,
      "message": null,
      "server_revision": 1
    }
  ],
  "server_time": "2026-11-23T10:00:01Z"
}
```

Rules:

- Operations are applied in array order, each in its own transaction.
- Supported entities: `account`, `transaction`, `budget`, `recurring_tx`, `favorite_tx`, `goal`, `debt`, `classification_rule`.
- `operation_id` is idempotent via `sync_operations`; a repeated operation returns `already_applied`.
- `create` accepts an optional client `id`; an existing id returns `conflict`.
- `update`/`delete` require `base_revision`; a mismatch returns `conflict` unless only cosmetic fields changed (`note` for transactions, `name`/`description`/`color` for accounts, `description` for goals/debts), which apply LWW.
- Client timestamps older than 30 days are applied and audited as `stale_client_update`.
- Composite operations are supported with `action=create` only: `transfer`, `credit_payment`, `debt_repayment`, `goal_initial`, `goal_deposit`, `goal_withdraw`, `balance_adjustment`. They call the existing domain services, require matching `operation_id` in the envelope and `data`, and reject `base_revision` with `base_revision_not_allowed`. Service errors are mapped to `rejected` codes such as `insufficient_funds`, `overpayment`, `insufficient_savings`, `goal_initial_exists`.
- Unknown entities return `rejected` with `unknown_entity`.

---

## Recurring scheduler (8c)

Background generation runs every `RECURRING_TICKER_MINUTES` (default 5) when `ENABLE_RECURRING_SCHEDULER=true` (default). Each tick processes active, non-deleted templates with `next_run_on <= today` and generates at most one occurrence per template:

- one atomic transaction per template: insert `tx`, update the account balance, advance `last_run_on`/`next_run_on`;
- deterministic UUIDv5 `operation_id` from `recurring_id + ":" + occurred_on`; an existing `operation_id` is skipped;
- monthly/yearly dates are anchored to `start_on` (Jan 31 → Feb 28 → Mar 31, leap-day yearly dates restore on leap years);
- `is_active` becomes false when the next date would exceed `end_on`.

Manual trigger:

| Method | Path | Description |
|---|---|---|
| `POST` | `/api/v1/admin/run-recurring` | Run one generation pass and return `{"generated":N,"skipped":M}` |

```bash
curl -sS -X POST http://127.0.0.1:8080/api/v1/admin/run-recurring \
  -H "Authorization: Bearer $TOKEN"
```

---

## Debts (5)

| Method | Path | Description |
|---|---|---|
| `GET` | `/api/v1/debts` | List active debts (`direction` optional) |
| `POST` | `/api/v1/debts` | Create debt |
| `GET` | `/api/v1/debts/{id}` | Get debt |
| `PATCH` | `/api/v1/debts/{id}` | Update counterparty/description/due_on |
| `DELETE` | `/api/v1/debts/{id}` | Soft delete; rejected if repayments exist |
| `GET` | `/api/v1/debts/{id}/repayments` | List repayments |
| `POST` | `/api/v1/debts/{id}/repayments` | Create repayment (idempotent) |

Directions are `i_owe` and `owed_to_me`. A repayment atomically creates one `debt_repayment` tx, one `debt_repayments` row, decrements `remaining_amount_minor`, and changes the account balance.

Repayment example:

```bash
curl -sS -X POST http://127.0.0.1:8080/api/v1/debts/$DEBT_ID/repayments \
  -H "Authorization: Bearer $TOKEN" \
  -H 'Content-Type: application/json' \
  -d '{"account_id":"'$ACCOUNT_ID'","amount_minor":3000,"occurred_on":"2026-11-22","operation_id":"00000000-0000-4000-8000-000000000020"}'
```

Errors include `overpayment`, `has_repayments`, `account_not_found`, `operation_conflict`.

---

## Transfers (4b)

| Method | Path | Description |
|---|---|---|
| `POST` | `/api/v1/transfers` | Transfer between non-credit accounts |
| `POST` | `/api/v1/credit-card-repayments` | Repay a credit card from a non-credit account |

Transfers create two `tx` rows with one `op_group_id` and deterministic UUIDv5 operation IDs. Credit-card repayments create one `credit_payment` row. Both are idempotent by `operation_id`.

Transfer example:

```bash
curl -sS -X POST http://127.0.0.1:8080/api/v1/transfers \
  -H "Authorization: Bearer $TOKEN" \
  -H 'Content-Type: application/json' \
  -d '{"from_account_id":"'$CASH_ID'","to_account_id":"'$BANK_ID'","amount_minor":5000,"occurred_on":"2026-11-22","operation_id":"00000000-0000-4000-8000-000000000010"}'
```

Credit-card repayment example:

```bash
curl -sS -X POST http://127.0.0.1:8080/api/v1/credit-card-repayments \
  -H "Authorization: Bearer $TOKEN" \
  -H 'Content-Type: application/json' \
  -d '{"from_account_id":"'$CASH_ID'","credit_account_id":"'$CARD_ID'","amount_minor":3000,"occurred_on":"2026-11-22","operation_id":"00000000-0000-4000-8000-000000000011"}'
```

Errors include `same_account`, `transfer_from_credit_card`, `insufficient_funds`, `use_credit_card_repayment_endpoint`, `overpayment`, `account_not_found`, `operation_conflict`.

---

## Transactions (4a)

Only `expense` and `income` are supported. `amount_minor` is always positive; the type defines the balance effect. `balance_minor` is never accepted from the client.

| Method | Path | Description |
|---|---|---|
| `GET` | `/api/v1/transactions` | List (`from`, `to`, `account_id`, `type`, `limit`, `offset`) |
| `POST` | `/api/v1/transactions` | Create expense/income; idempotent by `operation_id` |
| `GET` | `/api/v1/transactions/{id}` | Get active transaction |
| `PATCH` | `/api/v1/transactions/{id}` | Update only `note` |
| `DELETE` | `/api/v1/transactions/{id}` | Soft delete and revert account balance |
| `POST` | `/api/v1/transactions/{id}/void` | Create reversal; idempotent by `operation_id` |

Create example:

```bash
curl -sS -X POST http://127.0.0.1:8080/api/v1/transactions \
  -H "Authorization: Bearer $TOKEN" \
  -H 'Content-Type: application/json' \
  -d '{"type":"expense","amount_minor":10000,"account_id":"'$ACCOUNT_ID'","category":"Food","occurred_on":"2026-11-22","operation_id":"00000000-0000-4000-8000-000000000001"}'
```

Void example:

```bash
curl -sS -X POST http://127.0.0.1:8080/api/v1/transactions/$TX_ID/void \
  -H "Authorization: Bearer $TOKEN" \
  -H 'Content-Type: application/json' \
  -d '{"operation_id":"00000000-0000-4000-8000-000000000002"}'
```

`DELETE` returns `204`; `void` returns `201` with `{original, reversal}` on first call and `200` on idempotent repeat.

---

## Accounts

All accounts endpoints require `Authorization: Bearer <token>`. `balance_minor` is read-only; balance changes go through adjustments.

| Method | Path | Description |
|---|---|---|
| `GET` | `/api/v1/accounts` | List active accounts (`{items: Account[]}`) |
| `POST` | `/api/v1/accounts` | Create account |
| `GET` | `/api/v1/accounts/{id}` | Get account |
| `PATCH` | `/api/v1/accounts/{id}` | Update metadata (`balance_minor` is rejected) |
| `DELETE` | `/api/v1/accounts/{id}` | Soft delete; last active account is rejected |
| `GET` | `/api/v1/accounts/{id}/adjustments` | List balance adjustments |
| `POST` | `/api/v1/accounts/{id}/adjustments` | Create idempotent balance adjustment |

Create example:

```bash
curl -sS -X POST http://127.0.0.1:8080/api/v1/accounts \
  -H "Authorization: Bearer $TOKEN" \
  -H 'Content-Type: application/json' \
  -d '{"name":"Cash","type":"cash","initial_balance_minor":10000}'
```

Adjustment example:

```bash
curl -sS -X POST http://127.0.0.1:8080/api/v1/accounts/$ACCOUNT_ID/adjustments \
  -H "Authorization: Bearer $TOKEN" \
  -H 'Content-Type: application/json' \
  -d '{"amount_minor":5000,"reason":"test","operation_id":"00000000-0000-4000-8000-000000000001"}'
```

`operation_id` is unique. Repeating the same request returns `200` with the existing adjustment and does not change the balance again. `credit_card` accounts store debt as a positive `balance_minor`.

---

## Project structure

```
server/
├── cmd/fintrack-server/main.go     # serve, migrate up|down, admin, version
├── internal/accounts/              # accounts and balance adjustments
├── internal/auth/                  # pairing, token hashing, device identity
├── internal/config/                # env parsing and validation
├── internal/db/
│   ├── db.go                       # pgxpool, ping, timeouts
│   ├── migrate.go                  # embedded migrations
│   └── migrations/                 # SQL migrations
├── internal/httpapi/               # router, health, auth, accounts, transactions, transfers, debts, goals, reference entities
├── internal/transactions/          # expense/income, soft delete, void
├── internal/transfers/             # transfers and credit-card repayments
├── internal/debts/                 # debts and debt repayments
├── internal/goals/                 # savings goals
├── internal/budgets/               # category budgets
├── internal/recurring/             # recurring templates and background generation
├── internal/favorites/             # favorite transaction templates
├── internal/classrules/            # spending classification rules
├── internal/sync/                  # sync pull/push cursor service
├── internal/version/               # version/commit via ldflags
├── Dockerfile
├── docker-compose.yml
├── Makefile
├── .env.example
└── README.md
```

---

## Security notes

- No secrets are stored in source code.
- `.env` is ignored by Git and Docker build context.
- Logs never include `DATABASE_URL`; only `database_host` is logged.
- Raw bearer tokens, pairing codes, token hashes, and `Authorization` headers are never logged.
- Pairing codes are stored as text for one-time consumption but are never written to `audit_log`. Tokens are stored only as SHA-256 hashes.
- The API binds to `127.0.0.1:8080` and PostgreSQL to `127.0.0.1:5432`.
- The final image is `scratch`, runs as numeric non-root user `65532:65532`, and is read-only in Compose.
- For access from other devices, use **Tailscale** (recommended). Because the API listens on `127.0.0.1`, use `tailscale serve` or explicitly bind to the tailnet interface with firewall rules. TLS/reverse proxy is a later step.
- Never expose port `8080` or `5432` directly to the internet.

---

## Troubleshooting

### `db` is not healthy

```bash
docker compose logs db
```

Common causes:

- `POSTGRES_PASSWORD` is missing in `.env`.
- Port `5432` is already used by a local PostgreSQL.
- Old volume was created with a different password. For development, remove it:
  ```bash
  docker compose down -v
  docker compose up -d --build
  ```

### `api` exits with `configuration error: DATABASE_URL is required`

`.env` is missing or `DATABASE_URL` is empty.

### `api` cannot connect to PostgreSQL

Ensure `DATABASE_URL` uses host `db` and the same password as `POSTGRES_PASSWORD`:

```dotenv
POSTGRES_PASSWORD=change_me
DATABASE_URL=postgres://fintrack:change_me@db:5432/fintrack?sslmode=disable
```

### `readyz` returns 503

```bash
docker compose ps
docker compose logs api
docker compose logs db
```

`healthz` should remain `200` while `readyz` is `503` if only the database is down.

### Port already in use

Change the host-side port in `docker-compose.yml`:

```yaml
ports:
  - "127.0.0.1:18080:8080"
```

---

## What is intentionally missing

- JWT/OAuth and multi-user registration; current auth is single-user + opaque device tokens
- Outbox and tombstones purge
- Server-side analytics
- Push notifications
- TLS/reverse proxy, CI/CD, automated backups
- Android and desktop client changes

The `admin purge-tombstones --older-than=180d` CLI will be added together with the remaining outbox work; pull already includes tombstones.

---

## Next step

After the recurring scheduler is verified:

1. Add outbox handling and tombstone purge.
2. Add server-side analytics.

See `../SYNC_DESIGN.md` for the full design.
