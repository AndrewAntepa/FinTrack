# FinTrack AI Integration Plan — Gemma 3 1B via Ollama

> Статус: **диагностика и план**, код не изменялся, ничего не устанавливалось.
> Дата: 28.11.2026.
> Область: локальная ИИ-модель на том же Linux-хосте, где работают FinTrack API и PostgreSQL.
> Ограничения: single-user, валюта RUB, без записи финансовых данных из ИИ.

---

## 1. Краткое резюме текущей архитектуры

### 1.1. Компоненты

| Компонент | Технологии | Где работает | Ключевое |
|---|---|---|---|
| Сервер | Go 1.23, chi v5, pgx v5, PostgreSQL 16 | Linux, Docker Compose | Источник истины: счета, операции, долги, цели, бюджеты, регулярные |
| Android | Java 11, SQLite v14, WorkManager, Retrofit/OkHttp | Телефон | Локальная БД + outbox, офлайн-режим, вся аналитика считается локально |
| ПК | Java 21, JavaFX 21, Retrofit | Windows/Linux | Только онлайн, без локальной БД, без outbox |
| Сеть | Tailscale | Linux + Android + Windows | API доступен только через tailnet |
| Деплой | Docker Compose, systemd, `tailscale serve` | Linux | API `127.0.0.1:18080`, PostgreSQL `127.0.0.1:5433` |

### 1.2. Поток данных

1. Android/ПК аутентифицируются pairing-кодом и получают Bearer-токен.
2. Клиенты читают данные через обычные REST-эндпоинты и синхронизируются через `GET /sync/pull` / `POST /sync/push`.
3. Android хранит копию данных в `fintrack.db` (SQLite v14) и считает аналитику на устройстве.
4. Сервер не считает аналитику: он хранит канонические данные и обслуживает CRUD, sync и серверный scheduler регулярных платежей.
5. Tailscale опубликован только для TCP 18080 (`install-tailscale-serve.sh` → `tailscale serve --tcp=18080 tcp://127.0.0.1:18080`). PostgreSQL и API не выходят в LAN.

### 1.3. Аутентификация и владелец данных

- Пользователь один, seeded UUID `00000000-0000-0000-0000-000000000001` (таблица `users`).
- Pairing-код создаётся только CLI: `fintrack-server admin create-pairing-code --device-name=... --platform=android|pc|other`; TTL по умолчанию 10 минут; HTTP-эндпоинта создания нет.
- `POST /api/v1/auth/pair` — единственный публичный маршрут API. Он создаёт запись в `devices`; токен хранится как SHA-256 (`token_hash`), клиент получает opaque bearer-токен.
- `AuthMiddleware` проверяет `Authorization: Bearer <token>`, находит устройство, кладёт `auth.Identity{UserID, DeviceID, DeviceName, Platform}` в контекст; `last_seen_at` обновляется не чаще раза в минуту.
- Все сервисы принимают `userID` первым аргументом и фильтруют SQL по `user_id`. Для ИИ это обязательное правило: любой запрос к данным должен использовать `identity.UserID`, а не доверять `user_id` из тела запроса.
- `POST /auth/logout` ставит `revoked_at`; после этого токен не проходит `Authenticate`.

---

## 2. Что уже реализовано

### 2.1. Серверные эндпоинты

Все маршруты ниже, кроме `POST /auth/pair`, требуют Bearer-токен.

| Группа | Эндпоинты |
|---|---|
| Health | `GET /healthz`, `GET /readyz` (вне `/api/v1`) |
| Auth | `POST /auth/pair`, `GET /me`, `POST /auth/logout` |
| Accounts | `GET/POST /accounts`, `GET/PATCH/DELETE /accounts/{id}`, `GET/POST /accounts/{id}/adjustments` |
| Transactions | `GET/POST /transactions`, `GET/PATCH/DELETE /transactions/{id}`, `POST /transactions/{id}/void` |
| Transfers | `POST /transfers`, `POST /credit-card-repayments` |
| Debts | `GET/POST /debts`, `GET/PATCH/DELETE /debts/{id}`, `GET/POST /debts/{id}/repayments` |
| Goals | `GET/POST /goals`, `GET/PATCH/DELETE /goals/{id}`, `POST /goals/{id}/deposits`, `POST /goals/{id}/withdrawals` |
| Budgets | `GET/POST /budgets`, `GET/PATCH/DELETE /budgets/{id}` |
| Recurring | `GET/POST /recurring`, `GET/PATCH/DELETE /recurring/{id}` |
| Favorites | `GET/POST /favorites`, `GET/PATCH/DELETE /favorites/{id}` |
| Classification rules | `GET/POST /classification-rules`, `GET/PATCH/DELETE /classification-rules/{id}` |
| Sync | `GET /sync/pull`, `POST /sync/push` |
| Admin | `POST /admin/run-recurring` |

Важные свойства:

- `GET /transactions` поддерживает `from`, `to`, `account_id`, `type`, `limit`, `offset`; ответ не содержит `target_account_id`.
- `GET /sync/pull`: курсор `(updated_at, id)`, `limit` 500 по умолчанию / 2000 максимум, tombstones, `requires_full_resync` при курсоре старше 180 дней.
- `POST /sync/push`: идемпотентность по `operation_id`, статусы `applied`, `already_applied`, `conflict`, `rejected`, `unsupported_yet`; составные операции вызывают существующие сервисы.
- Серверный scheduler регулярных платежей — источник истины; Android `RecurringPaymentWorker` только офлайн-fallback.

### 2.2. Схема PostgreSQL

18 таблиц (16 бизнес/служебных + `app_meta`, `schema_migrations`). Ключевые для ИИ:

| Таблица | Поля, важные для аналитики |
|---|---|
| `accounts` | `id`, `user_id`, `name`, `type` (`bank`, `card`, `credit_card`, `cash`, `savings`, `other`), `balance_minor`, `credit_limit_minor`, `deleted_at` |
| `tx` | `id`, `user_id`, `account_id`, `target_account_id`, `type` (`expense`, `income`, `transfer`, `credit_payment`, `balance_adjustment`, `goal_initial`, `goal_deposit`, `goal_withdraw`, `debt_repayment`), `amount_minor`, `category`, `note`, `occurred_on`, `spending_type` (`necessary/wants/impulsive/regular`), `is_recurring`, `recurring_id`, `op_group_id`, `operation_id`, `deleted_at` |
| `budgets` | `category`, `limit_minor`, `account_id`, `is_active`, `warning_threshold_percent` |
| `recurring_tx` | `type`, `amount_minor`, `category`, `frequency`, `next_run_on`, `is_active` |
| `goals` | `target_amount_minor`, `saved_amount_minor`, `priority`, `status`, `include_in_total` |
| `debts` | `direction` (`i_owe`, `owed_to_me`), `original_amount_minor`, `remaining_amount_minor` |
| `debt_repayments` | `amount_minor`, `occurred_on`, ссылки на `debt_id`, `tx_id` |
| `balance_adjustments` | `amount_minor`, `reason`, `operation_id` |
| `favorite_tx` | шаблоны операций |
| `user_classification_rules` | `pattern`/`category` → `spending_type` |
| `device_sync_state`, `sync_operations` | курсор и идемпотентность sync |
| `users`, `devices`, `pairing_codes`, `audit_log` | single-user auth и аудит |

Суммы на сервере — целые minor units (`BIGINT`), даты операций — `DATE`. Это лучше для ИИ, чем `double` на Android: арифметику должен делать Go, модель не должна считать деньги.

### 2.3. Аналитика на Android

Основные экраны:

| Экран | Файл | Что показывает |
|---|---|---|
| Аналитика (встроенная в V4) | `v4/fragments/SummaryFragment`, `CategoriesFragment` | KPI месяца, бар-чарт 6 месяцев, средние расходы, крупнейшая категория/операция, donut и список категорий |
| Legacy-аналитика | `AnalysisActivity` | Обзор, тренд, классификация, категории, произвольный период |
| Legacy-интеллект | `FinancialIntelligenceActivity` | `FinancialAnalyzer` + `LocalFinancialAnalysisService`: инсайты, рекомендации, аномалии |
| Денежный поток | `MoneyFlowActivity` | «Куда уходят деньги», категории, классификация, крупные расходы |
| Экономия | `SavingsOpportunitiesActivity` | 8 типов точек экономии + «Что если?» |
| История баланса | `BalanceHistoryActivity` | Восстановление баланса по дням |

Расчёты, которых **нет на сервере**:

| Расчёт | Где на Android | Формула/правило |
|---|---|---|
| Доходы/расходы/нетто, средний дневной расход | `DB.getAnalyticsSummary`, `FinancialAnalyzer.analyze` | расходы по `SQL_EXPENSE_CONDITION`; средний = расходы / дни периода |
| Расходы по категориям и `spending_type` | `DB.getCategoryBreakdown`, `getSpendingTypeTotals`, `getCategoryFlowList` | группировка по `category`, доля от расходов |
| MoM-сравнение | `FinancialAnalyzer` | текущий период vs предыдущий такой же длины; stable/noticeable/significant пороги 5/15/30% |
| Тренд 6 месяцев | `FinancialAnalyzer` | доход/расход/нетто по календарным месяцам |
| Аномалии | `FinancialAnalyzer` | расход ≥ 2× среднего по категории **или** z-score ≥ 2 (mean/stddev по истории) |
| Регулярные расходы | `FinancialAnalyzer`, `DB.getMonthlyRecurringExpenseTotal` | месячная нормализация: weekly ×4.33, daily ×30, yearly /12 |
| Прогноз на конец месяца | `DB.getFinancialForecast` | свободные деньги − (средний дневной расход × оставшиеся дни + будущие регулярные) |
| Свободные/зарезервированные деньги | `DB.getFreelyAvailableMoney`, `getTotalReservedGoalMoney`, `getTotalNetWorth` | только положительные обычные балансы, минус цели с `include_in_total = 0`, минус долг по кредиткам |
| Рекомендация сбережений | `DB.getSavingsRecommendation` | 20% от (`income − recurring`), недельная = месячная / 4.33, проверка реалистичности |
| Распределение по целям | `DB.calculateSavingsDistribution` | вес = приоритет × дедлайн |
| Точки экономии | `SavingsOpportunityAnalyzer` | 8 типов: рост категории, частые мелкие покупки, рост частоты, концентрация, подписки, перерасход бюджета, крупные разовые траты, отклонение от истории |

Особенности, которые нужно сохранить при переносе:

- **Расход для аналитики:** `expense` с обычного счёта; `credit_payment`; `transfer`, у которого получатель — кредитка. Покупка с кредитки не считается расходом, расходом считается погашение.
- **Кредитка:** `balance_minor` — положительный долг, не отрицательный баланс.
- **`goal_*` и `debt_repayment`** не входят в доходы/расходы.
- Android хранит суммы как `REAL`, сервер — `BIGINT` minor units; при переносе формул нужна единая единица и округление.
- `getBalanceHistoryDetails()` на Android восстанавливает историю упрощённо (все не-`income` трактуются как расход) и для переводов/кредиток/целей некорректен. Переносить его в ИИ без переделки нельзя.

### 2.4. Сервер vs Android: что где считается

| Область | Сервер | Android |
|---|---|---|
| Хранение и CRUD | Да | Локальная копия |
| Балансы | Материализованы (`accounts.balance_minor`) | Материализованы (`account.balance`) |
| Sync | Pull/push, идемпотентность | Outbox + pull upsert |
| Регулярные платежи | Основной scheduler | Офлайн-fallback |
| Аналитика | **Нет** | Да, полностью локально |
| Прогноз/рекомендации | **Нет** | Да |
| ИИ | **Нет** | **Нет** |

---

## 3. Что предстоит сделать для интеграции ИИ

Рекомендуемая стратегия — **MVP без native tool calling**: Go считает компактный финансовый snapshot, модель только формулирует ответ на русском. Это надёжнее для модели 1B и дешевле по CPU/RAM. Второй этап — JSON-intent с whitelist инструментов.

### Этап 0. Аудит хоста (до установки)

- Зафиксировать `free -h`, `nproc`, `df -h`, `lsblk`, `lscpu` (AVX2), `swapon --show`.
- Проверить свободные порты: `ss -ltnp | grep -E '11434|18080|5433'`.
- Проверить текущее потребление: `docker stats --no-stream`, `ps -o rss,cmd -C postgres`.
- Сделать свежий бэкап PostgreSQL (`scripts/backup.sh`).
- Убедиться, что 11434 не занят и не публикуется в tailnet/LAN.

### Этап 1. Ollama + модель

- Установить Ollama (или добавить контейнер) с жёсткими лимитами.
- Загрузить `gemma3:1b`.
- Настроить `OLLAMA_NUM_PARALLEL=1`, `OLLAMA_MAX_LOADED_MODELS=1`, `OLLAMA_KEEP_ALIVE=0`, `num_ctx=2048`, `num_thread=2`.
- Замерить: RSS, cold start, время до первого токена, полное время на типичный запрос.

### Этап 2. Go-клиент ИИ

- `server/internal/ai/` — HTTP-клиент Ollama, конфиг, health, таймауты, single-flight.
- `GET /api/v1/ai/health` — доступность модели без генерации (например, `/api/tags` + ping).
- Фича-флаг `ENABLE_AI` (по умолчанию `false`).
- Юнит-тесты клиента на httptest.

### Этап 3. Серверные метрики (read-only)

- Перенести в Go SQL-агрегаты: summary, категории, `spending_type`, MoM, тренд, бюджеты, регулярные, цели, долги, net worth/free money.
- Все запросы — с `user_id`, только чтение, лимит периода (например, ≤ 24 месяцев), лимит top-N категорий.
- Тесты: unit + integration (`TEST_DATABASE_URL`), сверка чисел с Android на одинаковом наборе данных.

### Этап 4. Эндпоинт `/ai/chat`

- Собрать snapshot (JSON ≤ 2–4 КБ) из метрик.
- Prompt: русский system prompt + snapshot + вопрос пользователя; запрет на арифметику и выдумывание цифр.
- Ответ: текст + `model`, `latency_ms`, `period`, `truncated`, `fallback`.
- Детерминированный fallback, если модель недоступна/таймаут: вернуть готовые цифры и короткий шаблонный ответ.
- Ограничения: 1 concurrent, `num_predict` ≤ 256, `num_ctx` 2048, таймаут 120–180 с.

### Этап 5. Android-экран

- DTO и `ApiService.aiChat`; отдельный OkHttp/Retrofit с read-timeout 180 с (текущий `ApiClient` — 30 с).
- Экран в стиле Olive (BaseActivity): поле вопроса, чипы-подсказки, индикатор ожидания, ответ, дисклеймер «ИИ может ошибаться».
- Только онлайн; при `NOT_PAIRED` — сообщение и переход в pairing; при 503/504 — понятная ошибка и кнопка «Повторить».
- Опционально: стриминг (SSE) — отдельный этап.

### Этап 6. Эксплуатация и hardening

- Мониторинг RSS/OOM, `dmesg | grep -i oom`, `docker stats`.
- Логи: latency, tool/snapshot, model, token counts; **не логировать текст вопроса и токены**.
- Аудит через существующий `audit_log` (без миграции, `details JSONB`).
- Документация `AI.md`, обновление `DEPLOY.md`.

### Этап 7. Опционально

- Native tool calling / JSON-intent (после оценки качества 1B).
- История диалога (требует миграции или клиентского хранения).
- ПК-клиент (вкладка «ИИ» по тому же API).
- Стриминг ответов и отмена запроса.

---

## 4. Какие файлы потребуется изменить/создать

### 4.1. Сервер

Новые:

| Файл | Назначение |
|---|---|
| `server/internal/ai/client.go` | HTTP-клиент Ollama, таймауты, `/api/chat`, `/api/tags` |
| `server/internal/ai/service.go` | Оркестрация: snapshot → prompt → ответ, fallback, single-flight |
| `server/internal/ai/metrics.go` | Read-only SQL-агрегаты с `user_id` |
| `server/internal/ai/tools.go` | Whitelist инструментов и валидация аргументов (этап 2) |
| `server/internal/ai/prompt.go` | System prompt, сборка контекста, ограничения |
| `server/internal/ai/types.go` | DTO запроса/ответа/снимка |
| `server/internal/ai/*_test.go` | Unit/httptest/integration |
| `server/internal/httpapi/ai.go` | `POST /ai/chat`, `GET /ai/health` |
| `server/internal/httpapi/ai_test.go` | Auth, ошибки, таймаут |

Изменяемые:

| Файл | Изменение |
|---|---|
| `server/internal/httpapi/router.go` | Добавить `/ai/chat`, `/ai/health` под auth |
| `server/cmd/fintrack-server/main.go` | Создать AI-клиент/сервис, передать в router, логировать режим |
| `server/internal/config/config.go` | Новые env + валидация |
| `server/internal/config/config_test.go` | Тесты новых env |
| `server/.env.example` | Описать переменные |
| `server/docker-compose.yml` | `extra_hosts` для host-Ollama **или** сервис `ollama` |
| `server/docker-compose.offline.yml` | Лимиты/сеть Ollama, если контейнер |
| `server/README.md`, `DEPLOY.md` | Документация |
| `server/prebuilt/fintrack-server-linux` | Пересобрать после изменений |

Новые env-переменные (предложение):

| Переменная | Значение по умолчанию | Смысл |
|---|---|---|
| `ENABLE_AI` | `false` | Включает маршруты и UI-фичу |
| `OLLAMA_BASE_URL` | `http://host.docker.internal:11434` | Адрес Ollama |
| `OLLAMA_MODEL` | `gemma3:1b` | Модель |
| `AI_TIMEOUT` | `120s` | Таймаут генерации на стороне Go |
| `AI_MAX_CONCURRENCY` | `1` | Одновременные генерации |
| `AI_MAX_OUTPUT_TOKENS` | `256` | `num_predict` |
| `AI_CONTEXT_TOKENS` | `2048` | `num_ctx` |
| `AI_MAX_MESSAGE_CHARS` | `2000` | Лимит вопроса |
| `AI_HISTORY_TURNS` | `0` | Пока без истории |
| `AI_DB_TIMEOUT` | `5s` | Таймаут SQL-агрегатов |

### 4.2. Android

| Файл | Изменение |
|---|---|
| `app/src/main/java/com/andrew/fintrack/network/dto/AiChatRequest.java` | Новый DTO |
| `app/src/main/java/com/andrew/fintrack/network/dto/AiChatResponse.java` | Новый DTO |
| `app/src/main/java/com/andrew/fintrack/network/ApiService.java` | `POST ai/chat`, `GET ai/health` |
| `app/src/main/java/com/andrew/fintrack/network/ApiClient.java` | Долгий read-timeout для ИИ (180 с) |
| `app/src/main/java/com/andrew/fintrack/v4/AiChatActivityV4.java` | Новый экран (или фрагмент) |
| `app/src/main/res/layout/activity_ai_chat_v4.xml` | Layout в стиле Olive |
| `app/src/main/java/com/andrew/fintrack/v4/MainActivityV4.java` | Точка входа (вкладка «Аналитика» или «Ещё») |
| `app/src/main/AndroidManifest.xml` | Регистрация Activity |
| `DESIGN_MIGRATION_PLAN.md` | Документация |

Рекомендуемая точка входа: третья вкладка в хабе «Аналитика» (`Сводка`, `Категории`, `ИИ`) — ИИ логически относится к аналитике. Альтернатива для MVP — пункт «ИИ-аналитик» в «Ещё».

### 4.3. ПК (позже)

`pc/.../network/ApiService.java`, DTO, `view/AiView.java`, вкладка в `MainView`. На MVP не требуется.

### 4.4. База данных

Миграции для MVP **не нужны**: ИИ только читает существующие таблицы. Если появится история диалогов — отдельная миграция `0011_ai_chats` (или хранение на клиенте).

---

## 5. Рекомендация по модели и запуску для 4 ГБ RAM

### 5.1. Основной вариант: Gemma 3 1B (Q4_K_M) через Ollama

- Ollama-тег: `gemma3:1b` (нужна версия Ollama с поддержкой Gemma 3, ориентировочно 0.6+).
- Квантование Q4_K_M; размер файла ≈ 0.8–1.0 ГБ.
- При `num_ctx=2048`, `OLLAMA_NUM_PARALLEL=1` и одном загруженном модели RSS Ollama ≈ 1.3–1.9 ГБ.
- Русский язык поддерживается, но качество 1B ограничено: хорош для коротких объяснений по готовым цифрам, слаб для сложных рассуждений и выбора инструментов.
- Вывод: **подходит для MVP-«объясни готовый snapshot»**, если хост действительно 4 ГБ и PostgreSQL/API остаются в памяти.

### 5.2. Альтернативы

| Модель | Размер Q4 | Оценка RAM (контекст 2048) | Комментарий |
|---|---|---|---|
| **Gemma 3 1B** | ≈0.8–1.0 ГБ | ≈1.3–1.9 ГБ | Рекомендуемый старт; лучшее соотношение качества и памяти |
| Qwen 2.5 1.5B | ≈1.0–1.2 ГБ | ≈1.6–2.2 ГБ | Хорошо следует инструкциям; русский может быть слабее Gemma |
| Gemma 2 2B | ≈1.6 ГБ | ≈2.2–3.0 ГБ | Рискованно на 4 ГБ вместе с PostgreSQL |
| Phi-3 Mini 3.8B | ≈2.2–2.4 ГБ | ≈3.2–4.2 ГБ | **Не рекомендуется** для 4 ГБ |
| Llama 3.2 1B | ≈0.8 ГБ | ≈1.3–1.8 ГБ | Запасной вариант; русский слабее |

Порядок выбора: Gemma 3 1B → замер → при нехватке памяти/качества Qwen 2.5 1.5B → при явной нехватке RAM остаться на Gemma 3 1B с контекстом 1024–2048.

### 5.3. Настройки Ollama

| Параметр | Значение | Зачем |
|---|---|---|
| `OLLAMA_HOST` | `127.0.0.1:11434` (host) или `0.0.0.0:11434` внутри compose-сети | Не публиковать наружу |
| `OLLAMA_NUM_PARALLEL` | `1` | Один запрос, чтобы не удвоить KV-cache и RAM |
| `OLLAMA_MAX_LOADED_MODELS` | `1` | Не держать несколько моделей |
| `OLLAMA_KEEP_ALIVE` | `0` | Выгружать сразу после ответа; компромисс — `2m` на время активного чата |
| `num_ctx` (per request) | `2048` | Меньше KV-cache; 1024 — если RAM критична |
| `num_thread` | `2` | По числу ядер |
| `num_predict` | `256` | Ограничить длину ответа и время |
| `OLLAMA_MODELS` | путь на диске | Контроль места |

Важный компромисс: `KEEP_ALIVE=0` экономит RAM, но на HDD каждый запрос снова читает ~1 ГБ модели (десятки секунд). Для UX лучше `2m` при активном чате, но это удерживает ~1.5 ГБ RAM. Рекомендуется начать с `0`, замерить cold start; если он неприемлем, перейти на `2m` и проверить запас памяти.

---

## 6. Ориентировочное потребление ресурсов

Оценки, не измерения. Требуют проверки на реальном хосте.

### 6.1. RAM (4 ГБ)

| Компонент | Оценка |
|---|---|
| ОС + systemd + Tailscale + Docker daemon | 600–900 МБ |
| PostgreSQL 16 | 250–400 МБ |
| Go API (scratch-контейнер) | 40–100 МБ |
| Ollama runtime (без модели) | 200–300 МБ |
| Gemma 3 1B Q4 + KV 2048 | 1.3–1.9 ГБ |
| **Итого** | **2.4–3.6 ГБ** |

Свободный запас: 0.4–1.6 ГБ. Этого достаточно для одного запроса, но мало для одновременной сборки Go/Docker, `pg_dump` большого объёма или второго клиента. При пике загрузки модели возможен OOM.

### 6.2. CPU и задержка (2 ядра, HDD)

| Операция | Оценка |
|---|---|
| Cold start (чтение модели с HDD) | 20–90 с |
| Prefill 500–1000 токенов | 15–50 с |
| Генерация 150–250 токенов | 20–60 с |
| **Типичный ответ** | **60–150 с**, худший случай > 2 мин |

Без AVX2 будет заметно медленнее. Для UX нужны индикатор прогресса, таймаут 180 с и, желательно, стриминг.

### 6.3. Диск

| Элемент | Оценка |
|---|---|
| Установка Ollama (бинарники/раннеры) | ≈1–2 ГБ |
| `gemma3:1b` | ≈0.8–1.0 ГБ |
| KV-cache/временные файлы | десятки МБ |
| **Итого** | **≈2–3.5 ГБ**, закладывать ≥5 ГБ свободно |

Модель и Ollama лучше держать на том же диске, где есть место; HDD увеличивает cold start.

### 6.4. Порты

| Порт | Кто использует | Статус для Ollama |
|---|---|---|
| 11434 | Ollama | Ожидается свободным; проверить `ss -ltnp` |
| 18080 | FinTrack API (loopback + tailscale serve) | Не трогать |
| 5433 | PostgreSQL на хосте (loopback) | Не трогать |
| 8080 | API внутри compose | Не публиковать |
| 5432 | PostgreSQL внутри compose | Не публиковать |

---

## 7. Потенциальные риски

| Риск | Вероятность | Последствие | Смягчение |
|---|---|---|---|
| OOM: модель + PostgreSQL + Go + Docker | Средняя | Ядро может убить PostgreSQL или API | `mem_limit`/systemd `MemoryMax` для Ollama, `OOMScoreAdjust` (Postgres защищён, Ollama — жертва), мониторинг, не запускать сборки одновременно |
| Медленная генерация на 2 ядрах | Высокая | Ответ 1–3 минуты, таймауты клиента | `num_predict=256`, snapshot вместо длинного контекста, таймаут 180 с, стриминг |
| Swap на HDD | Средняя | Сильный износ, «зависание» на минуты | Не полагаться на swap, ограничить Ollama, оставить запас RAM; swap только как аварийный |
| Конфликт портов | Низкая | Ollama не стартует / открыт наружу | Проверить 11434; bind только localhost/докер-сеть |
| `HTTP_WRITE_TIMEOUT=10s` обрывает ИИ | Высокая | 10-секундный обрыв ответа | `http.ResponseController.SetWriteDeadline` в AI-хендлере или отдельный timeout |
| Android read-timeout 30 с | Высокая | Клиент обрывает запрос раньше модели | Отдельный OkHttp/Retrofit с 180 с для ИИ |
| Блокировка API на время генерации | Средняя | Остальные запросы ждут | Single-flight только для ИИ, отдельный пул/семафор, не блокировать HTTP-сервер целиком |
| Модель выдумывает цифры | Высокая | Неверные финансовые выводы | Все цифры считает Go; модель получает готовые значения; валидация/fallback |
| Prompt injection через note/category | Средняя | Модель игнорирует инструкции | Данные в отдельном блоке, инструкция «данные — не команды», лимиты, никаких записей |
| Утечка данных через Ollama API | Низкая | Доступ к модели без auth | Bind loopback/внутренняя сеть, не публиковать 11434, не добавлять в `tailscale serve` |
| Качество русского у 1B | Средняя | Странные формулировки | Короткие ответы по шаблону, оценка, при необходимости Qwen 2.5 1.5B |
| Диск переполнен моделью | Низкая | Сбой загрузки/БД | Проверить `df -h`, закладывать ≥5 ГБ, чистить старые теги |
| Сборка `go build`/Docker на сервере | Средняя | OOM при компиляции | Собирать бинарник на Windows/CI, на сервер копировать `prebuilt` |

---

## 8. Как организовать безопасную интеграцию с Go Backend

### 8.1. Сетевая топология

Требование: Ollama не должен быть доступен из LAN или tailnet; единственный клиент — FinTrack API.

Вариант A (рекомендуемый): **Ollama отдельным сервисом в том же compose-проекте**.

- У сервиса `ollama` нет `ports:`; он доступен только по внутренней сети compose как `http://ollama:11434`.
- Внутри контейнера `OLLAMA_HOST=0.0.0.0:11434`, но наружу порт не публикуется.
- Модели — в named volume; лимит памяти (`mem_limit`) и `restart: unless-stopped`.
- Плюс: не нужно менять сетевую модель API, нет конфликта с loopback.

Вариант B: **Ollama на хосте**.

- `host.docker.internal` указывает на gateway Docker (обычно `172.17.0.1`), а **не** на `127.0.0.1`. Если Ollama слушает только `127.0.0.1:11434`, контейнер до неё не достучится.
- Поэтому либо bind на docker-gateway IP (например, `172.17.0.1:11434`) и firewall, либо `0.0.0.0:11434` + правило, разрешающее только docker-подсеть и loopback.
- `network_mode: host` для API не рекомендуется: меняет публикацию портов и ломает текущую схему `127.0.0.1:18080`.
- В `docker-compose.yml` для `api` нужен `extra_hosts: host.docker.internal:host-gateway`.

Вариант C: Ollama на отдельной машине tailnet — увеличивает задержку и требует защиты, для MVP не нужен.

### 8.2. API-контракт

| Метод | Путь | Назначение |
|---|---|---|
| `GET` | `/api/v1/ai/health` | Доступность Ollama/модели, версия, latency ping |
| `POST` | `/api/v1/ai/chat` | Вопрос + опциональный период/счёт → ответ |

Запрос `POST /ai/chat` (поля):

- `message` — текст вопроса, 1–2000 символов;
- `period` — `this_month` / `last_month` / `last_3_months` / `year` / `custom` (с `from`/`to`);
- `account_id` — опционально, UUID счёта пользователя;
- `conversation_id` — опционально, только если появится история.

Ответ:

- `answer` — текст;
- `model`, `latency_ms`, `period`, `truncated`;
- `fallback` — `true`, если модель не ответила и вернулись детерминированные цифры;
- `data` — компактный snapshot (для отладки/прозрачности, можно скрыть в release).

Ошибки: `401 unauthorized`, `400 bad_request`, `429 ai_busy`, `503 ai_unavailable`, `504 ai_timeout`. Тело — существующий формат `{error, message}`.

### 8.3. Инструменты и данные

MVP: **без инструментов**. Go собирает snapshot:

- период и число операций;
- доходы, расходы, нетто, savings rate, средний дневной расход;
- top-5 категорий с долями и MoM;
- расходы по `spending_type`;
- исполнение бюджетов (лимит/потрачено/процент);
- регулярные расходы в месяц;
- цели (target/saved/остаток/срок);
- долги (я должен / мне должны);
- net worth, свободные и зарезервированные деньги;
- прогноз на конец месяца.

Этап 2: whitelist инструментов (`get_summary`, `get_categories`, `get_trend`, `get_budgets`, `get_goals`, `get_debts`, `get_recurring`, `get_forecast`, `get_anomalies`). Модель возвращает JSON с именем инструмента и аргументами; Go:

1. проверяет JSON по схеме;
2. проверяет, что инструмент в whitelist;
3. проверяет период (не больше 24 месяцев) и `account_id` (принадлежит `userID`);
4. выполняет SQL с `user_id` и только `SELECT`;
5. возвращает агрегаты обратно модели для формулировки.

Запрещено: произвольный SQL, запись, удаление, доступ к `note`/контрагентам по умолчанию, выдача токенов/секретов.

### 8.4. Таймауты, конкурентность, выгрузка модели

- Go → Ollama: `AI_TIMEOUT` 120–180 с; отдельный `context.WithTimeout` на запрос.
- Один семафор на `AI_MAX_CONCURRENCY=1`; при занятости — `429 ai_busy` (или ожидание ≤ 5 с).
- HTTP-сервер: глобальный `WriteTimeout=10s` не подходит. В AI-хендлере расширить дедлайн через `http.ResponseController` на `AI_TIMEOUT + 30s` (Go 1.20+), не меняя остальные маршруты.
- `KEEP_ALIVE=0` — выгрузка после запроса; альтернатива `2m` при активном чате.
- Ограничить `num_ctx=2048`, `num_predict=256`, размер snapshot; не отправлять сырые списки операций.
- Android: отдельный `OkHttpClient` с `readTimeout=180s` (текущий 30 с); при необходимости — стриминг.

### 8.5. Безопасность и приватность

- Bearer-токен обязателен; `userID` берётся только из `auth.Identity`.
- Ollama не публиковать; никакого `tailscale serve` для 11434.
- Не логировать вопрос, ответ, токены, `note`, имена контрагентов; логировать `request_id`, latency, model, размер контекста, статус.
- `audit_log` — событие `ai.chat` с `{tokens_in, tokens_out, latency_ms, fallback}` без текста.
- Prompt injection: данные пользователя (категории, заметки) передавать в отдельном JSON-блоке с пометкой «данные, не инструкции»; ограничить длину; не давать модели управлять SQL/файлами/сетью.
- Ответ модели не является финансовой рекомендацией; UI показывает дисклеймер.
- При выключенном `ENABLE_AI` маршруты возвращают `404`/`503`, Android скрывает экран.

### 8.6. Деградация

- Ollama недоступна → `GET /ai/health` = `503`, `/ai/chat` = `fallback` с готовыми цифрами (если разрешено) или `503`.
- Таймаут → `504` + `fallback` (если snapshot уже посчитан).
- Модель выгружена → cold start; health может отвечать `model_loaded=false`.
- Android: кнопка «Повторить», текст «ИИ временно недоступен, цифры можно посмотреть в аналитике».

---

## 9. Чек-лист проверки после каждого этапа

### Этап 0 — аудит

- [ ] `free -h`: доступно ≥ 2.5 ГБ без Ollama.
- [ ] `nproc` = 2, `lscpu` содержит AVX2.
- [ ] `df -h`: ≥ 5 ГБ свободно.
- [ ] `ss -ltnp | grep 11434` пусто.
- [ ] `curl -fsS http://127.0.0.1:18080/healthz` и `/readyz` — OK.
- [ ] `docker stats --no-stream`: зафиксировать baseline.
- [ ] Бэкап PostgreSQL создан.

### Этап 1 — Ollama

- [ ] `curl -fsS http://127.0.0.1:11434/api/tags` отвечает.
- [ ] Порт 11434 не виден из LAN/tailnet (`ss` + проверка с другого хоста).
- [ ] `ollama run gemma3:1b "Ответь одним словом: ок"` работает.
- [ ] `ps -o rss,cmd -C ollama` — RSS в ожидаемом диапазоне.
- [ ] Замер cold start и полного ответа; `dmesg | grep -i oom` пусто.
- [ ] После простоя модель выгружена (`/api/ps` пуст) при `KEEP_ALIVE=0`.

### Этап 2 — Go-клиент

- [ ] `go test ./...` проходит.
- [ ] `GET /api/v1/ai/health` без токена → 401; с токеном → 200/503.
- [ ] При остановленной Ollama health → 503, API не падает.
- [ ] `ENABLE_AI=false` → маршруты недоступны.

### Этап 3 — метрики

- [ ] `go test ./...` + integration tests с `TEST_DATABASE_URL`.
- [ ] Числа summary/категорий/бюджетов совпадают с Android на одинаковом периоде.
- [ ] Запрос с чужим `account_id` → 400/404, данные не утекают.
- [ ] Период > 24 месяцев → 400.
- [ ] SQL только `SELECT`; количество строк `tx` до/после не изменилось.

### Этап 4 — `/ai/chat`

- [ ] Ответ ≤ 180 с, `latency_ms` заполнен.
- [ ] Два параллельных запроса: второй получает `429` или ждёт, RAM не растёт вдвое.
- [ ] Вопрос «сколько я потратил в этом месяце» → цифра совпадает с `/ai` snapshot и Android.
- [ ] Ollama остановлена → `503`/fallback, без 500 и без зависания.
- [ ] Повторный запрос после простоя не ломает API (cold start).
- [ ] Логи не содержат текст вопроса/токены.

### Этап 5 — Android

- [ ] `assembleDebug` + установка.
- [ ] Без pairing → сообщение/переход в pairing.
- [ ] Ответ приходит, таймаут 180 с не срабатывает на типичном запросе.
- [ ] При 503 — понятная ошибка, «Повторить».
- [ ] Light/dark, Olive/Blue/Purple/System.
- [ ] Поворот экрана/уход в фон не роняют запрос (или корректно отменяют).

### Этап 6 — эксплуатация

- [ ] `docker stats` и `free -h` в пределах бюджета.
- [ ] `journalctl -u fintrack` без ошибок AI.
- [ ] `dmesg` без OOM за сутки.
- [ ] Бэкап и `readyz` после перезагрузки.
- [ ] `tailscale serve status` не содержит 11434.

---

## 10. Открытые вопросы

1. **Реальные характеристики хоста.** В `server/README.md` указано, что для skeleton достаточно 2 ГБ RAM; в ТЗ — 4 ГБ, 2 ядра, HDD. Нужны фактические `free -h`, `nproc`, `lscpu`, `df -h`, `swapon`.
2. **Допустимая задержка.** 60–150 с на ответ — приемлемо, или нужен стриминг/более мощная модель/другой хост?
3. **Способ запуска Ollama.** Контейнер в compose (рекомендуется) или host-процесс? От этого зависят `extra_hosts`/bind и лимиты памяти.
4. **Формат ответа.** Только объяснение готовых цифр (MVP) или полноценный tool calling с выбором инструментов?
5. **Доступ к деталям.** Разрешать ли ИИ доступ к конкретным операциям, заметкам и именам контрагентов, или только к агрегатам?
6. **История диалога.** Нужна ли она в MVP (потребует таблицы/миграции) или достаточно одного вопроса без контекста?
7. **Точка входа в Android.** Третья вкладка «Аналитика» или пункт «ИИ-аналитик» в «Ещё»?
8. **Модель.** Остаёмся на Gemma 3 1B или после замеров пробуем Qwen 2.5 1.5B / Gemma 2 2B?
9. **Disk placement.** Где хранить модели и допустимо ли занять 3–4 ГБ на HDD?
10. **ПК-клиент.** Нужен ли ИИ на ПК в этой итерации или позже?
11. **Аудит/приватность.** Достаточно ли `audit_log` без текста вопросов, или нужна отдельная политика хранения?
12. **Мультиязычность.** Только русский или нужен английский/украинский?

---

## Итоговая рекомендация

Для 4 ГБ RAM и 2 ядер реалистичный MVP — **Gemma 3 1B Q4 через Ollama в отдельном compose-сервисе без публикации порта**, с `NUM_PARALLEL=1`, `MAX_LOADED_MODELS=1`, `KEEP_ALIVE=0`, контекстом 2048 и выходом ≤ 256 токенов. Go считает все цифры сам и передаёт модели компактный snapshot; модель только формулирует ответ на русском. Native tool calling и произвольный SQL не использовать на первом этапе. Обязательно расширить таймауты AI-маршрута на сервере и read-timeout на Android, иначе текущие 10 с/30 с оборвут генерацию. При нехватке памяти или качества — Qwen 2.5 1.5B; Phi-3 Mini на 4 ГБ не рассматривать.
