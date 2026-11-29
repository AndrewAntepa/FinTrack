# SYNC_DESIGN.md — FinTrack: синхронизация и API-контракт

> Техническое задание на синхронизацию Android-приложения FinTrack с удалённым сервером и на единый API-контракт для Android- и будущего ПК-клиента.
>
> Документ опирается на фактический код (`DB.java`, модели, Activity). Существующая финансовая логика сохраняется; предлагаются минимально инвазивные изменения с последующим выделением сервисного слоя.
>
> Текущее состояние: `DB_VERSION = 12`, `fintrack.db`, деньги — `REAL/double`, даты — epoch millis, локальные `AUTOINCREMENT id`, сети и аутентификации нет, `BackupManager` не является протоколом синхронизации.

---

## 0. Утверждённые решения по открытым вопросам

Решения ниже обязательны для MVP. При расхождении с более ранними формулировками документа приоритет имеет этот раздел.

1. **Модель пользователей — single-user.** Один пользователь и несколько доверенных устройств (Android и ПК). Многопользовательская регистрация — в будущем.
2. **Регулярные платежи генерирует сервер.** Это основной режим. Клиентский `RecurringPaymentWorker` переводится в резервный режим только для офлайна и обязан использовать тот же детерминированный `operation_id`; дубли отсекаются на сервере уникальным индексом.
3. **Редактирование/удаление операций — сторно/reversal.** Для всех финансовых полей операции (сумма, счёт, дата, категория, тип) in-place LWW запрещён. In-place LWW допускается только для «косметики»: заметка/комментарий и чисто display-поля. `spending_type` влияет на аналитику, поэтому в MVP также меняется через сторно + новую операцию.
4. **Конфликты — автоматический LWW для метаданных + HTTP 409/422 для финансовых операций.** Ручное разрешение конфликтов в MVP не делаем. Для финансовых команд сервер либо применяет операцию атомарно, либо отклоняет её.
5. **Корректировка баланса — явная операция `BALANCE_ADJUSTMENT` с `operation_id`.** Прямое редактирование `account.balance` в `AddEditAccountActivity` убирается; поле становится read-only. Корректировка хранится отдельно от `tx`, чтобы не попадать в аналитику расходов.
6. **Начальная сумма цели — `initial_saved_minor` при создании.** Фиксируется операцией `GOAL_INITIAL` с `operation_id`. Альтернативный вариант «создавать с нулём и пополнять отдельно» не используем в MVP.
7. **Валюта — только RUB в v1.** Мультивалютность — отдельная будущая задача.
8. **Серверный стек — PostgreSQL + REST.** Без GraphQL и NoSQL.
9. **Tombstones и operations хранятся 180 дней.** Если устройство было офлайн дольше, `sync/pull` возвращает `requires_full_resync: true`; клиент очищает локальный кэш и загружает данные заново.
10. **Аналитика на ПК считается локально из pull-данных.** Серверные аналитические эндпоинты в MVP не реализуются.
11. **ПК-клиент имеет полный доступ на запись** с теми же правилами, что Android; основной упор — чтение и аналитика.
12. **Аутентификация — pairing code** для подключения второго устройства (Android или ПК). Email/password/OAuth — в будущем.
13. **Backup — полный формат v2** с UUID и новыми полями. При включённой синхронизации явно предупреждаем, что восстановление из v1 не поддерживается.
14. **Push-уведомления в MVP не делаем.** Только локальные Android-уведомления о бюджетах и регулярных платежах.
15. **Pairing code — текстовый код** с TTL 10 минут, создаётся только через CLI `admin create-pairing-code`; HTTP-эндпоинта создания нет. QR-код — в будущем.
16. **`client_updated_at`:** LWW применяем всегда. Если `client_updated_at` старше 30 дней, изменение всё равно принимаем, но пишем warning в лог и запись в `audit_log` для ручной проверки.
17. **Tombstones:** административный CLI `fintrack-server admin purge-tombstones --older-than=180d`. HTTP-эндпоинт очистки в MVP не делаем.
18. **Backup v2:** только бизнес-данные + UUID. Sync-поля (`revision`, `updated_at`, `device_id`) не включаем — они назначаются сервером при восстановлении.
19. **`spending_type`:** меняется только через сторно + новую операцию, без исключений.
20. **Сетевой доступ:** Tailscale. TLS/reverse proxy — позже.
21. **Legacy-данные с отрицательными балансами:** импортируем как есть. При первой синхронизации сервер автоматически создаёт `BALANCE_ADJUSTMENT` на разницу; пользователь видит это как «Начальная корректировка баланса».
22. **ПК-клиент:** технология выбирается позже, предварительно JavaFX. На API не влияет.

---

## 1. Цели и границы синхронизации

### 1.1. Цели

1. Дать пользователю **одни и те же финансовые данные на Android и ПК**.
2. Поддержать **несколько Android-устройств** одного пользователя в модели **single-user + доверенные устройства**.
3. Обеспечить **офлайн-работу**: все операции доступны без сети, изменения уходят на сервер при появлении связи.
4. Не допустить **задвоения денежных эффектов** при повторных отправках, перезапусках и работе с нескольких устройств.
5. Сохранить текущие финансовые правила:
   - покупка по кредитке не является расходом;
   - погашение кредитки является расходом;
   - перевод между своими счетами не доход/расход;
   - пополнение/снятие цели не доход/расход;
   - баланс кредитки — положительный долг;
   - `account.balance` — материализованное значение, но на клиенте не должно быть источником истины.
6. Дать ПК-клиенту тот же контракт, чтобы не дублировать бизнес-правила в двух реализациях.
7. В v1 поддерживать **только RUB**; мультивалютность — отдельная будущая задача.
8. Аналитику на Android и ПК считать **локально из синхронизированных данных**; серверные аналитические эндпоинты в MVP не делать.

### 1.2. Что синхронизируется

| Сущность | Таблица | Синхронизируется | Примечание |
|---|---|---|---|
| Счета | `account` | Да | Метаданные + начальный баланс; текущий баланс — read-only с сервера |
| Операции | `tx` | Да | Главный журнал; составные операции — через команды |
| Цели | `goals` | Да | `saved_amount` — производное от операций пополнения/снятия |
| Бюджеты | `budget` | Да | `account_id = 0` в API заменяется на `null` |
| Регулярные платежи | `recurring_tx` | Да | Шаблон синхронизируется; `next_on/last_on` — серверные |
| Избранные шаблоны | `favorite_tx` | Да | Обычные справочные данные |
| Долги | `debts` | Да | `remaining_amount` — производное от погашений |
| Погашения долгов | `debt_repayments` | Да | Создаются только командой погашения |
| Правила классификации | `user_classification_rules` | Да | Ключ — категория + UUID |

### 1.3. Что НЕ синхронизируется

| Данные | Почему |
|---|---|
| PIN-код, его хэш, биометрия, таймаут автоблокировки (`SecurityManager`, `fintrack_security_prefs`) | Привязаны к устройству; передача PIN-хэша/биометрии на сервер не нужна и небезопасна |
| Порядок/видимость виджетов (`fintrack_dashboard_prefs`) | Локальная персонализация; при желании можно синхронизировать отдельным каналом настроек, но не в v1 |
| Legacy-таблица `goal` | Устаревшая одиночная цель; источник истины — `goals` |
| Локальные `AUTOINCREMENT id` | Не уникальны между устройствами; синхронизируются UUID |
| Материализованные значения `account.balance`, `goals.saved_amount`, `debts.remaining_amount` | Передаются как read-only snapshot; клиент не должен их «пушить» как пользовательские поля |
| Файлы JSON/CSV backup | Это экспорт для пользователя, а не протокол синхронизации |

### 1.4. Сценарии

**A. Одно Android-устройство + ПК**
- Оба клиента работают с одним `user_id`.
- Android пишет локально и отправляет команды на сервер; ПК читает через `sync/pull` и пишет через те же команды.
- Сервер — арбитр балансов и составных операций.

**B. Несколько Android-устройств**
- У каждого устройства свой `device_id`, локальная БД и outbox.
- Регулярные платежи генерируются на сервере, чтобы не было дублей.
- После pull каждое устройство получает изменения других устройств.

**C. Офлайн-работа**
- Пользователь создаёт операции без сети; локальная БД обновляется оптимистично, outbox хранит намерения.
- При появлении сети `SyncWorker` отправляет outbox и выполняет pull.
- Сервер может отклонить операцию (например, недостаточно средств после изменений с другого устройства). Клиент показывает конфликт и откатывает/корректирует оптимистичное состояние.

**D. Конфликты**
- Справочные сущности (счета, бюджеты, цели, шаблоны) — **автоматический LWW для метаданных**. Ручной выбор версии в MVP не делаем.
- Денежные операции — не LWW: сервер применяет их атомарно или возвращает `409`/`422`. Редактирование/удаление исторической операции моделируется как сторно/reversal, а не «перезапись суммы».
- Tombstones и `operations` хранятся 180 дней; при более длительном офлайне сервер требует полный resync.

---

## 2. Модель данных для синхронизации

### 2.1. Универсальные sync-поля

Для всех синхронизируемых сущностей вводятся одинаковые поля.

| Поле | Тип в API | Тип на сервере | Смысл |
|---|---|---|---|
| `id` | string (UUID v4) | `UUID` / `uuid` | Глобально уникальный идентификатор сущности. Генерируется клиентом при создании |
| `created_at` | string RFC3339 UTC | `TIMESTAMPTZ` | Момент создания; для офлайн-создания — клиентское время, сервер может сохранить как `client_created_at` |
| `updated_at` | string RFC3339 UTC | `TIMESTAMPTZ` | **Серверное** время последнего изменения; клиент не задаёт его при update |
| `client_updated_at` | string RFC3339 UTC \| null | `TIMESTAMPTZ` | Клиентское время изменения для автоматического LWW метаданных; сервер использует как подсказку и сглаживает расхождение часов |
| `deleted_at` | string RFC3339 UTC \| null | `TIMESTAMPTZ` | Tombstone; `null` — запись активна |
| `device_id` | string (UUID) | `UUID` | Устройство, которое создало/последним изменило запись |
| `revision` | integer | `BIGINT` | Серверная версия сущности; увеличивается на каждом изменении |
| `client_mutation_id` | string (UUID) \| null | `UUID` | Необязательный идентификатор конкретной мутации для диагностики |
| `operation_id` | string (UUID) \| null | `UUID` | Идемпотентный ключ денежной операции/команды |
| `op_group_id` | string (UUID) \| null | `UUID` | Группа строк `tx`, порождённых одной составной операцией |

Правила:

1. `id` — UUID, а не локальный autoincrement. Локальный `id` остаётся для совместимости и связей внутри SQLite.
2. `updated_at` и `revision` назначает **только сервер**. Клиентский `updated_at` — черновой, до успешного push.
3. `deleted_at` — soft delete. Физическое удаление на сервере допустимо только после истечения срока хранения tombstones (180 дней) и только для устройств, которые уже синхронизировались. Устройствам, офлайн дольше 180 дней, сервер возвращает `requires_full_resync: true`.
4. `device_id` нужен для диагностики и разрешения конфликтов, но не является ключом сущности.
5. `revision` увеличивается сервером на каждом изменении. Для метаданных сервер применяет автоматический LWW (по `client_updated_at` и времени получения); для финансовых команд `revision`/`base_revision` — диагностическая подсказка, а решение принимается по бизнес-правилам.

### 2.2. Деньги: целые копейки

**Решение: в API и на сервере — целые копейки (`amount_minor`, `balance_minor`, `credit_limit_minor`, `BIGINT`).**

Почему:

- `REAL/double` не подходит для денег: `0.1 + 0.2`, повторные сложения и разные платформы дают расхождения.
- Копейки — точное целое, легко сравнивать, суммировать и передавать JSON-числом без потери точности.
- В текущем UI деньги вводятся и отображаются с двумя знаками; копейки полностью покрывают этот сценарий.
- Сервер и ПК-клиент могут использовать `BIGINT`/`long` или `BigDecimal` с фиксированной шкалой 2; API всё равно передаёт целое число.

Формат в JSON:

```json
{
  "amount_minor": 125050,
  "currency": "RUB"
}
```

`125050` = 1 250,50 ₽.

На Android временно оставляем `REAL` в `DB.java`, но на границе API используем точную конвертацию:

```java
long toMinor(double value) {
    return BigDecimal.valueOf(value)
            .setScale(2, RoundingMode.HALF_UP)
            .movePointRight(2)
            .longValueExact();
}

double fromMinor(long minor) {
    return BigDecimal.valueOf(minor, 2).doubleValue();
}
```

Важно: **нельзя** использовать `(long) (value * 100)` — из-за двоичного представления `1.15 * 100` может дать `114.999...`.

Двухфазный переход:

1. **Фаза 1 (минимально инвазивная):** локально остаются `REAL`, API использует `*_minor`, конвертация — в `MoneyMapper`.
2. **Фаза 2:** добавить локальные `amount_minor`, `balance_minor`, `credit_limit_minor`, заполнить их из `REAL`, перевести финансовые расчёты на `long`. Старые `REAL`-колонки можно оставить для отображения/совместимости или удалить после миграции.

Миграция `REAL → копейки`:

```sql
-- Пример для tx
ALTER TABLE tx ADD COLUMN amount_minor INTEGER;
UPDATE tx
SET amount_minor = CAST(ROUND(amount * 100) AS INTEGER)
WHERE amount_minor IS NULL;
```

На практике лучше делать backfill в Java через `BigDecimal.valueOf(amount)`, а не SQL `ROUND`, чтобы поведение совпадало с API-конвертером.

### 2.3. Даты: календарные даты vs моменты времени

**Правило:**

| Тип поля | Формат | Пример | Где используется |
|---|---|---|---|
| Календарный факт (когда произошла операция, дедлайн, дата платежа) | `DATE`, `yyyy-MM-dd` | `2026-11-22` | `tx.occurred_on`, `goals.target_on`, `recurring.start_on/end_on/next_on/last_on`, `debts.opened_on`, `debt_repayments.paid_on` |
| Системный момент (аудит, sync-курсор) | RFC3339 UTC | `2026-11-22T10:15:30.123Z` | `created_at`, `updated_at`, `deleted_at`, `server_time` |
| Таймзона пользователя | IANA | `Europe/Moscow` | Профиль пользователя, серверный планировщик регулярных платежей |

Почему:

- Текущие `tx.date`, `start_date`, `next_date` — epoch millis локальной таймзоны. При передаче на ПК/сервер это даёт сдвиги и разные «дни» в аналитике.
- Приложение в основном показывает только дату (`DB.date`), а аналитика группирует по локальным дням/месяцам. Поэтому календарная дата — правильный канонический тип.
- Для сортировки внутри дня используем `created_at` (UTC) и/или локальный `id`.

Правило конвертации на Android:

```java
LocalDate occurredOn = Instant.ofEpochMilli(tx.date)
        .atZone(ZoneId.systemDefault())
        .toLocalDate();
String apiDate = occurredOn.format(DateTimeFormatter.ISO_LOCAL_DATE);
```

Обратно:

```java
long millis = LocalDate.parse(apiDate)
        .atStartOfDay(ZoneId.systemDefault())
        .toInstant()
        .toEpochMilli();
```

Для отображения в текущем UI можно оставлять полночь/полдень, так как время не показывается. Если в будущем появится время операции, добавить отдельное `occurred_at` (UTC) и сохранить `occurred_on` как вычисляемое поле.

### 2.4. Составные операции: `operation_id` и `op_group_id`

**Проблема:** одна бизнес-операция меняет несколько строк/сущностей:

| Операция | Что меняется |
|---|---|
| Перевод между счетами | 1 строка `tx` + 2 баланса |
| Погашение кредитки | 1 строка `tx` + 2 баланса |
| Пополнение/снятие цели | 1 строка `tx` + баланс + `goals.saved_amount` |
| Погашение долга | 1 строка `tx` + `debt_repayments` + баланс + `debts.remaining_amount` |
| Корректировка баланса (`BALANCE_ADJUSTMENT`) | `balance_adjustments` + баланс; без строки `tx` и без влияния на аналитику |
| Начальная сумма цели (`GOAL_INITIAL`) | `goals.initial_saved_minor` + `goals.saved_amount_minor`; без движения денег по счёту |
| Удаление/сторно операции (`REVERSAL`) | reversal-строка `tx` + обратные эффекты |

**Решение:**

- `operation_id` — UUID, генерируется клиентом в момент нажатия «Сохранить». Это ключ идемпотентности всей команды.
- `op_group_id` — UUID, который проставляется на все строки `tx`, порождённые этой операцией. В простом случае `op_group_id = operation_id`; если в будущем появится двойная запись (double-entry), все строки группы получат один `op_group_id`.
- Сервер хранит `operations` с уникальным `(user_id, operation_id)`. Повторный запрос с тем же `operation_id` возвращает сохранённый результат и **не применяет эффекты повторно**.
- Для составных операций клиент вызывает **командный эндпоинт** (`/transfers`, `/credit-card-repayments`, `/goal-transfers`, `/debt-repayments`), а не пытается синхронизировать отдельные строки `tx` и балансы.
- `BALANCE_ADJUSTMENT` и `GOAL_INITIAL` — отдельные типы операций. Они не создают `tx` и не попадают в аналитику расходов/доходов; для аудита используются `operations` и профильные таблицы (`balance_adjustments`, `goals.initial_saved_minor`).

Пример:

```json
{
  "operation_id": "5d1f0f6e-7d7a-4e2d-9c2c-2f6f3a1b9c11",
  "from_account_id": "0f0b6f0e-...",
  "to_account_id": "8a7c1d2e-...",
  "amount_minor": 1000000,
  "occurred_on": "2026-11-22",
  "note": "Перевод на накопительный"
}
```

Сервер в одной транзакции:

1. Проверяет/создаёт `operations` по `operation_id`.
2. Блокирует строки счетов (`SELECT ... FOR UPDATE`).
3. Проверяет бизнес-правила.
4. Вставляет `tx` с `operation_id` и `op_group_id`.
5. Меняет балансы.
6. Сохраняет результат операции.
7. Коммитит.

### 2.5. Полиморфный `tx.target_account_id`

Сейчас поле означает:

- для `transfer`/`credit_payment` — id счёта-получателя;
- для `goal_deposit`/`goal_withdraw` — id цели.

В API это нельзя оставлять одним полем. Предлагается:

```json
{
  "type": "GOAL_DEPOSIT",
  "account_id": "uuid-счёта",
  "target_type": "GOAL",
  "target_id": "uuid-цели"
}
```

или:

```json
{
  "type": "TRANSFER",
  "account_id": "uuid-источника",
  "target_type": "ACCOUNT",
  "target_id": "uuid-получателя"
}
```

Правила:

| `type` | `target_type` | `target_id` |
|---|---|---|
| `EXPENSE`, `INCOME` | `null` | `null` |
| `TRANSFER`, `CREDIT_PAYMENT` | `ACCOUNT` | UUID счёта |
| `GOAL_DEPOSIT`, `GOAL_WITHDRAW` | `GOAL` | UUID цели |

На Android локально можно сохранить обратную совместимость:
- оставить `target_account_id` для старых запросов;
- добавить `target_type TEXT` и `target_id TEXT` (UUID) для синхронизации;
- при чтении API писать оба представления, при отправке — использовать `target_type/target_id`.

Это позволяет не ломать существующие SQL-запросы и постепенно перейти на новое представление.

### 2.6. Маппинг локальных значений в API-энумы

Чтобы не связывать API с русскими строками и локализацией, в API используются стабильные enum-коды. На Android — маппинг.

| Поле | Локально | API |
|---|---|---|
| `tx.type` | `expense`, `income`, `transfer`, `credit_payment`, `goal_deposit`, `goal_withdraw` | `EXPENSE`, `INCOME`, `TRANSFER`, `CREDIT_PAYMENT`, `GOAL_DEPOSIT`, `GOAL_WITHDRAW` |
| `account.type` | `Банковский счёт`, `Карта`, `Кредитная карта`, `Наличные`, `Сбережения`, `Другое` | `BANK_ACCOUNT`, `CARD`, `CREDIT_CARD`, `CASH`, `SAVINGS`, `OTHER` |
| `spending_type` | `Необходимые`, `Желания`, `Импульсивные`, `Регулярные` (и legacy `necessary`) | `NECESSARY`, `WANTS`, `IMPULSIVE`, `REGULAR` |
| `recurring_tx.frequency` | `Ежемесячно`, `Еженедельно`, `Ежедневно`, `Ежегодно` | `MONTHLY`, `WEEKLY`, `DAILY`, `YEARLY` |
| `goals.priority` | `high`, `medium`, `low` | `HIGH`, `MEDIUM`, `LOW` |
| `goals.status` | `active`, `paused`, `completed`, `archived` | `ACTIVE`, `PAUSED`, `COMPLETED`, `ARCHIVED` |
| `debts.type` | `OWED_TO_ME`, `I_OWE` | `OWED_TO_ME`, `I_OWE` |
| `debts.status` | `active`, `repaid` | `ACTIVE`, `REPAID` |

Категории (`tx.category`, `budget.category`, `favorite.category`, `recurring.category`) пока остаются строками: в приложении они жёстко заданы массивами `DB.EXPENSES`/`DB.INCOMES`, но пользовательских категорий нет. В будущем можно добавить `category_code`, не ломая контракт.

---

## 3. Стратегия синхронизации

### 3.1. Общая модель: local-first + outbox + pull/push

```
Android UI
  │
  ▼
FinanceService (валидация, атомарность)
  │
  ├── SQLite: локальные данные + sync_outbox   (одна транзакция)
  │
  ▼
SyncWorker (WorkManager)
  │  1) push outbox
  │  2) pull changes since cursor
  │  3) apply server snapshots + cursor
  ▼
Remote API
```

Ключевые принципы:

1. **UI всегда работает с локальной БД.** Сеть не блокирует ввод.
2. **Локальная запись и запись в outbox — одна SQLite-транзакция.** Иначе можно потерять намерение или применить его дважды.
3. **Push идёт до pull.** Сначала отправляем свои изменения, затем забираем чужие, чтобы уменьшить конфликты.
4. **Сервер — источник истины для балансов, `saved_amount`, `remaining_amount`, `revision`, `updated_at`.**
5. **Повторная доставка безопасна.** Каждая мутация имеет `operation_id`; сервер её дедуплицирует.

### 3.2. Pull по курсору

Курсор — **opaque-строка**, которую клиент не интерпретирует. Внутри — `(updated_at, id)`:

```
cursor = base64({"updated_at":"2026-11-22T10:30:00.123Z","id":"uuid"})
```

Запрос:

```
GET /api/v1/sync/pull?cursor=...&limit=500
```

Сервер:

```sql
SELECT * FROM transactions
WHERE user_id = :user_id
  AND deleted_at IS NOT DISTINCT FROM deleted_at  -- не фильтруем tombstones
  AND (updated_at, id) > (:cursor_updated_at, :cursor_id)
ORDER BY updated_at, id
LIMIT :limit;
```

Особенности:

- `updated_at` в ответе — **серверное**, с микросекундной точностью; `id` — tie-breaker.
- Tombstones (`deleted_at != null`) возвращаются как обычные изменения.
- Курсор сохраняется **после успешного применения страницы** в локальную БД.
- `has_more = true` означает, что нужно продолжить с `next_cursor`.
- При первом pull `cursor = null` — сервер отдаёт всё (или предлагает bootstrap-режим).
- Если клиент был офлайн дольше срока хранения tombstones, сервер возвращает `requires_full_resync: true`; клиент очищает локальный кэш и делает полный pull.

Альтернатива для больших объёмов: монотонный `change_seq BIGINT` на пользователя. Он устраняет проблемы одинаковых timestamp. В v1 можно начать с `(updated_at, id)`, но заложить поле `change_seq` в схему как опциональное расширение.

### 3.3. Push outbox

Outbox-запись:

```json
{
  "mutation_id": "uuid",
  "operation_id": "uuid",
  "entity": "transaction",
  "action": "create",
  "client_updated_at": "2026-11-22T10:15:00Z",
  "payload": { "...": "..." },
  "created_at": "2026-11-22T10:15:00Z",
  "attempts": 0
}
```

Порядок:

1. Клиент отправляет пачку до 100–500 мутаций.
2. Сервер обрабатывает **по порядку**; каждая мутация атомарна.
3. Результат по каждой мутации:

| Статус | Значение |
|---|---|
| `applied` | Применено; в ответе — актуальная сущность и `revision` |
| `duplicate` | `operation_id` уже был; эффекты не применены повторно |
| `conflict` | Финансовая операция не может быть применена к текущему состоянию (например, `409 REVISION_MISMATCH` для команды); в ответе — серверное состояние |
| `rejected` | Нарушены бизнес-правила (`422`); в ответе — код и детали |

4. Клиент помечает outbox-записи `SYNCED`, `CONFLICT` или `FAILED`.
5. Для `conflict`/`rejected` клиент откатывает оптимистичное локальное изменение и показывает уведомление. Ручной диалог выбора версии в MVP не делаем.

Важно: пачка не обязана быть полностью атомарной. Если третья мутация отклонена, первые две остаются применёнными. Клиент должен уметь обработать частичный успех. Зависимые мутации (например, создать счёт, затем перевод) отправляются в порядке создания; при отклонении зависимой клиент останавливает цепочку.

### 3.4. Где генерируются регулярные платежи

**Решение: на сервере. Это основной режим (утверждено).**

Причины:

1. Несколько Android-устройств + ПК не должны генерировать один и тот же платёж.
2. Сервер может гарантировать уникальность `(recurring_id, occurred_on)` на уровне БД.
3. Сервер знает таймзону пользователя и может запускать планировщик раз в день.
4. Клиенты могут быть выключены/офлайн; сервер сгенерирует платёж вовремя.
5. Клиентский `RecurringPaymentWorker` переводится в **резервный режим** и включается только для офлайна, когда сервер недоступен.

Схема:

- Серверный планировщик раз в сутки (по таймзоне пользователя) выбирает активные `recurring_transactions` с `next_on <= today`.
- Для каждого создаёт операцию `RECURRING_EXECUTION` с детерминированным `operation_id`.
- Детерминированный идентификатор:
  ```
  operation_id = UUIDv5(
      namespace = FINTRACK_RECURRING_NAMESPACE,
      name      = recurring_id + ":" + occurred_on
  )
  ```
  Тот же алгоритм обязан использовать Android-клиент в резервном режиме.
- Сервер обновляет `last_on`, `next_on`, при выходе за `end_on` ставит `is_active = false`.
- Клиенты получают результат обычным pull.

Резервный клиентский режим:

- `RecurringPaymentWorker` не запускается, если `SyncManager` знает, что сервер доступен и последняя успешная синхронизация свежая.
- Если сервер недоступен дольше заданного порога (например, 24 часа), воркер может сгенерировать платёж локально.
- Он обязан использовать тот же UUIDv5 `operation_id` и `occurred_on`.
- При следующей синхронизации сервер увидит уже применённый `operation_id` или уникальный индекс `(recurring_id, occurred_on)` и не создаст дубль.
- После восстановления связи серверные `next_on/last_on` побеждают локальные оценки.

### 3.5. Атомарность составных операций на сервере

Каждая команда выполняется в одной транзакции БД:

```sql
BEGIN;

-- 1. Идемпотентность
INSERT INTO operations (id, user_id, device_id, type, request_hash, status, created_at)
VALUES (:operation_id, :user_id, :device_id, :type, :hash, 'PROCESSING', now())
ON CONFLICT (user_id, id) DO NOTHING;

-- Если строка уже была — вернуть сохранённый result_json и COMMIT/ROLLBACK.

-- 2. Блокировки
SELECT * FROM accounts WHERE id IN (...) AND user_id = :user_id FOR UPDATE;
SELECT * FROM goals WHERE id = :goal_id AND user_id = :user_id FOR UPDATE;
SELECT * FROM debts WHERE id = :debt_id AND user_id = :user_id FOR UPDATE;

-- 3. Валидация бизнес-правил
-- 4. INSERT tx (operation_id, op_group_id)
-- 5. UPDATE balances
-- 6. UPDATE operation status/result_json

COMMIT;
```

Правила:

- При ошибке — `ROLLBACK`, `operations.status = 'FAILED'` (или отдельная таблица), клиент получает `rejected`.
- Повторный запрос с тем же `operation_id` возвращает тот же результат (включая ошибку) без повторного применения.
- `request_hash` защищает от ситуации «тот же operation_id, но другой payload»; в этом случае — `409 OPERATION_ID_REUSED`.
- Все проверки должны повторять текущую логику `DB.java`:
  - запрет перевода из кредитки;
  - недостаточно средств;
  - погашение кредитки не больше долга;
  - снятие с цели не больше `saved_amount`;
  - погашение долга не больше `remaining_amount`;
  - допустимость кредитного лимита.

### 3.6. Обработка конфликтов

**Утверждённая политика:** автоматический LWW для метаданных + `409/422` для финансовых операций. Ручное разрешение конфликтов в MVP не делаем.

| Сущность | Правило |
|---|---|
| `account` (метаданные: имя, тип, описание, цвет, лимит) | Автоматический LWW по `client_updated_at` и времени получения. `revision` увеличивается, клиент получает итоговую версию в ответе/pull. `409` для метаданных не используется |
| `account.balance` / `opening_balance` | **Не принимается от клиента при update.** Баланс меняется только операциями; корректировка — через `BALANCE_ADJUSTMENT` |
| `tx` (сумма, счёт, дата, категория, тип) | Не LWW. Только сторно/reversal + новая операция. Ошибка бизнес-правил — `409`/`422` |
| `tx.note` | Единственное поле, которое можно менять in-place через `PATCH` (LWW) |
| `tx.spending_type` | Влияет на аналитику, поэтому в MVP меняется только через сторно + новую операцию |
| `goals` (метаданные) | LWW; `saved_amount` — read-only |
| `budget` | LWW |
| `recurring_tx` | LWW для шаблона; `next_on/last_on` — только сервер |
| `favorite_tx`, `classification_rules` | LWW |
| `debts` (метаданные) | LWW; `remaining_amount` — read-only |
| `debt_repayments` | Не редактируются; только создание командой и сторно |

Правила:

1. **Метаданные:** сервер применяет последнюю версию автоматически. Если `client_updated_at` отсутствует или выглядит недостоверным, используется время получения запроса. Клиент не показывает диалог конфликта; он просто принимает серверный ответ.
2. **Финансовые операции:** LWW не применяется. Сервер блокирует счета/цели/долги, проверяет правила и либо применяет команду, либо возвращает `409 REVISION_MISMATCH` (состояние изменилось) / `422` (нарушено бизнес-правило).
3. **Офлайн-конфликт:** если сервер отклонил операцию, клиент откатывает оптимистичный локальный эффект и показывает уведомление. Ручного merge-экрана в MVP нет.
4. **Балансы:** сервер обновляет `balance_minor` атомарно в той же транзакции, что и команда. Клиент никогда не отправляет `balance_minor`; после pull/push он заменяет локальное значение серверным.
5. **Pending outbox:** пока операции не отправлены, клиент может показывать «проектный» баланс = серверный snapshot + эффекты pending outbox. После успешного push — заменить на серверный.
6. **Сверка:** раз в сутки сервер может пересчитывать `balance_minor` из `opening_balance_minor + SUM(effects)` и сравнивать с материализованным; расхождение — алерт.
7. **Старые офлайн-правки метаданных:** если `client_updated_at` старше 30 дней, сервер всё равно применяет LWW, но пишет warning в лог и запись в `audit_log` для ручной проверки.

### 3.7. `account.balance`: производная или материализованное поле?

**Ответ:**

- На **сервере** — материализованное поле `balance_minor`, обновляемое атомарно командами; дополнительно хранятся `opening_balance_minor`, `balance_adjustments` и журнал `transactions`. Это даёт быстрые выборки и контроль.
- На **клиенте** — кэш/производная величина. Она может храниться в `account.balance` для скорости UI, но:
  - не является пользовательским полем;
  - не отправляется в API как источник истины;
  - не редактируется напрямую в `AddEditAccountActivity`;
  - пересчитывается из локального журнала + `opening_balance` + `balance_adjustments` при необходимости;
  - после pull/push заменяется серверным snapshot.

Как избежать расхождений:

1. Все денежные изменения — только через команды.
2. Сервер валидирует и применяет в одной транзакции.
3. Клиент не редактирует баланс напрямую; корректировка — только `BALANCE_ADJUSTMENT` с `operation_id`.
4. В API `balance_minor` помечен `readOnly`.
5. Добавить сверку: `GET /accounts/{id}/recompute` или внутренний job, который сравнивает `balance_minor` с `opening_balance + SUM(effects) + SUM(balance_adjustments)`.
6. При расхождении — серверный баланс побеждает; клиент получает его при следующем pull.

---

## 4. API-контракт (REST, JSON)

### 4.1. Базовые принципы

- Base URL: `https://api.fintrack.example/api/v1`
- Формат: JSON UTF-8, `Content-Type: application/json`.
- Версионирование: `/api/v1`; breaking changes — `/api/v2`.
- Аутентификация: `Authorization: Bearer <device_token>` (opaque token).
- Идемпотентность: заголовок `Idempotency-Key` и/или поле `operation_id` (рекомендуется и то, и другое; сервер использует `operation_id` как основной ключ).
- Все денежные суммы — `*_minor` (integer, копейки), `currency: "RUB"`.
- Все календарные даты — `yyyy-MM-dd`.
- Все системные моменты — RFC3339 UTC.
- Ошибки — единый формат:

```json
{
  "error": {
    "code": "INSUFFICIENT_FUNDS",
    "message": "Недостаточно средств на счёте",
    "details": {
      "account_id": "0f0b6f0e-...",
      "available_minor": 50000
    },
    "request_id": "req_01J..."
  }
}
```

- Коды ошибок:

| HTTP | Код | Когда |
|---|---|---|
| 400 | `VALIDATION_ERROR` | Неверные поля/формат |
| 401 | `UNAUTHORIZED` | Нет/неверный токен |
| 401 | `TOKEN_EXPIRED` | Истёк access token |
| 403 | `FORBIDDEN` | Чужой ресурс |
| 404 | `NOT_FOUND` | Сущность не найдена |
| 409 | `REVISION_MISMATCH` | Конфликт версий |
| 409 | `OPERATION_ID_REUSED` | Тот же operation_id с другим payload |
| 409 | `ACCOUNT_IN_USE` | Нельзя удалить счёт без переназначения |
| 422 | `INSUFFICIENT_FUNDS` | Недостаточно средств |
| 422 | `CREDIT_LIMIT_EXCEEDED` | Превышен кредитный лимит |
| 422 | `OVERPAYMENT` | Погашение больше долга |
| 422 | `TRANSFER_FROM_CREDIT_CARD_FORBIDDEN` | Перевод из кредитки |
| 422 | `GOAL_WITHDRAW_EXCEEDS_SAVED` | Снятие больше накопленного |
| 422 | `DEBT_OVERPAYMENT` | Погашение больше остатка долга |
| 429 | `RATE_LIMITED` | Слишком много запросов |
| 500 | `INTERNAL_ERROR` | Внутренняя ошибка |

### 4.2. Аутентификация и устройства

**Модель MVP:** single-user, несколько устройств. Pairing codes создаются **только через CLI на сервере**; HTTP-эндпоинта создания кода нет.

#### CLI: `admin create-pairing-code`

```bash
fintrack-server admin create-pairing-code --device-name="Pixel 8" --platform=android
# или внутри Compose:
docker compose run --rm api admin create-pairing-code --device-name="Pixel 8" --platform=android
```

Печатает в stdout:

```text
code: ABCD2345
expires_at: 2026-11-22T10:10:00Z
```

Параметры:
- `--device-name` — обязательный;
- `--platform` — `android`, `pc`, `other`;
- TTL — `PAIRING_TTL_MINUTES` (по умолчанию 10 минут);
- алфавит — `ABCDEFGHJKMNPQRSTUVWXYZ23456789`, длина 8;
- код одноразовый, хранится в БД как текст, но никогда не пишется в `audit_log` и не логируется.

#### `POST /auth/pair` (без auth)

Запрос:

```json
{
  "code": "ABCD2345",
  "device_name": "Pixel 8",
  "platform": "android"
}
```

Проверки:
- код существует;
- `used_at IS NULL`;
- `expires_at > now()`;
- `platform` — `android`, `pc` или `other`;
- `device_name` не пустой.

Иначе — `401 {"error":"invalid_pairing_code"}`. При неверном теле/платформе — `400 {"error":"invalid_request"}`.

Успех `200`:

```json
{
  "device_id": "…",
  "user_id": "00000000-0000-0000-0000-000000000001",
  "token": "opaque-bearer-token"
}
```

Токен — 32 байта `crypto/rand`, base64url без padding. В БД хранится только `SHA-256(token)` в `devices.token_hash`. Raw token возвращается один раз.

#### `GET /me` (auth)

```json
{
  "user_id": "00000000-0000-0000-0000-000000000001",
  "device_id": "…",
  "device_name": "Pixel 8",
  "platform": "android"
}
```

#### `POST /auth/logout` (auth)

Ставит `devices.revoked_at = now()`, обновляет `updated_at`. Ответ `204` без тела. После этого токен отклоняется.

#### Auth-middleware

- Применяется ко всем `/api/v1/*`, кроме `/api/v1/auth/pair`.
- Ожидает `Authorization: Bearer <token>`.
- Ищет устройство по `SHA-256(token)`, проверяет `revoked_at IS NULL`.
- Обновляет `last_seen_at` не чаще раза в минуту (in-memory throttle).
- При ошибке — `401 {"error":"unauthorized"}`.
- Raw token, pairing code, token hash и `Authorization` не логируются.

#### Reconciliation с `devices`

`devices` содержит `id`, `user_id`, `name`, `platform`, `token_hash`, `last_seen_at`, `created_at`, `updated_at`, `revoked_at`. JWT/refresh tokens в MVP не используются; это opaque device tokens.

`GET /devices`, `DELETE /devices/{id}`, `POST /auth/refresh` — будущие шаги, в текущем MVP их нет.

### 4.3. Синхронизация (фактический контракт, шаги 8a–8d)

Ниже зафиксировано то, что реально реализовано в `server/internal/sync` и HTTP-слое. Планируемые поля (`mutation_id`, opaque-курсор, `entities`-фильтр, `payload`, `duplicate`) не используются.

#### `GET /api/v1/sync/pull`

Query params:

| Параметр | Обязателен | Описание |
|---|---:|---|
| `since` | нет | RFC3339 timestamp. Пусто или `1970-01-01` — полный pull |
| `since_id` | нет | UUID tie-breaker; по умолчанию `00000000-0000-0000-0000-000000000000` |
| `limit` | нет | Размер страницы, default `500`, max `2000` |

Курсор — составной `(updated_at, id)`. Сервер возвращает строки, у которых `(updated_at, id) > (since, since_id)`, сортировка `updated_at ASC, id ASC`. Пагинация общая по всем сущностям: если строк больше `limit`, в ответе `has_more: true` и `next_cursor`; клиент повторяет запрос с этим курсором.

Ответ `200`:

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

Правила:

- Каждая запись содержит поля сущности, `revision` и `updated_at`; tombstone дополнительно содержит `deleted_at`.
- `debt_repayments` и `balance_adjustments` не имеют `updated_at/revision` в схеме; сервер отдаёт `updated_at = created_at`, `revision = 1`.
- Курсор старше 180 дней (но не пустой и не 1970) → `requires_full_resync: true`, `changes` пустой, `next_cursor` = текущее время. Клиент выполняет полный pull с `since` пустым или `1970-01-01`.
- Флаг `full_resync_required` в `device_sync_state` отдаётся один раз и затем сбрасывается сервером.
- Успешный pull обновляет `device_sync_state.last_pulled_at/last_pulled_id` для текущего `device_id`.
- `server_time` — текущее UTC-время сервера.

#### `POST /api/v1/sync/push`

Запрос:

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

Ответ `200`:

```json
{
  "results": [
    {
      "operation_id": "00000000-0000-4000-8000-000000000001",
      "status": "applied",
      "server_entity": {"id": "00000000-0000-4000-8000-000000000010", "revision": 1},
      "error": null,
      "message": null,
      "server_revision": 1
    }
  ],
  "server_time": "2026-11-23T10:00:01Z"
}
```

Статусы операции:

| Статус | Значение |
|---|---|
| `applied` | Операция применена |
| `already_applied` | `operation_id` уже есть в `sync_operations`; данные не изменялись |
| `conflict` | Несовпадение `base_revision` для финансового/некосметического изменения, либо `create` с существующим `id` |
| `rejected` | Валидация, ссылка на чужой/несуществующий объект или ошибка доменного сервиса |
| `unsupported_yet` | Зарезервировано; в текущей реализации все перечисленные ниже entity поддержаны |

Статусы/коды:

- `last_account`, `insufficient_funds`, `overpayment`, `insufficient_savings`, `goal_has_savings`, `goal_initial_exists`, `has_repayments`, `name_exists`, `account_not_found`, `not_found`, `revision_conflict`, `already_exists`, `operation_conflict`, `validation_error`, `unknown_entity`, `operation_id_mismatch`, `base_revision_not_allowed`;
- `stale_client_update` — не статус, а событие `audit_log`, если `client_updated_at` старше 30 дней;
- `requires_full_resync` — поле ответа pull, не push.

Простые CRUD entity: `account`, `transaction`, `budget`, `recurring_tx`, `favorite_tx`, `goal`, `debt`, `classification_rule`; действия `create`/`update`/`delete`.

Составные entity (только `action=create`): `transfer`, `credit_payment`, `debt_repayment`, `goal_initial`, `goal_deposit`, `goal_withdraw`, `balance_adjustment`. Они вызывают существующие доменные сервисы, требуют совпадения `operation_id` в обёртке и `data`, запрещают `base_revision` (`base_revision_not_allowed`) и не используют LWW.

Правила:

- `create` принимает клиентский `id`; существующий `id` → `conflict already_exists`.
- `update`/`delete` требуют `base_revision`; несовпадение → `conflict revision_conflict`, кроме чисто косметических полей (`transaction.note`; `account.name/description/color`; `goal.description`; `debt.description`), которые применяются по LWW.
- `delete` — soft delete; повторный delete уже удалённой сущности → `already_applied` (если операция новая) или `already_applied` по `operation_id`.
- Идемпотентность: `operation_id` уникален в `sync_operations`; повторная операция возвращает `already_applied` и не меняет данные.
- Каждая операция применяется отдельно; простые операции — в одной транзакции с записью `sync_operations`, составные — в транзакции соответствующего доменного сервиса.
- `device_id` в body опционален; если указан и не совпадает с авторизованным устройством → `400 invalid_request`.

Обработка конфликтов на клиенте:

1. Получить `conflict` в `results`.
2. Сделать `GET /sync/pull` с последнего курсора.
3. Применить серверную версию записи к локальной модели (по `id`).
4. При необходимости повторить пользовательскую правку с новым `base_revision` и **новым** `operation_id`.
5. Ручной merge-UI в MVP не предусмотрен.

#### Регулярные платежи и pull

Серверный scheduler (шаг 8c) сам создаёт `tx` для регулярных платежей с детерминированным `operation_id`. Эти `tx` попадают в обычный pull (`transactions`) вместе с `is_recurring=true` и `recurring_id`. Клиент не должен генерировать их повторно. Ручной запуск: `POST /api/v1/admin/run-recurring`, ответ `{"generated": N, "skipped": M}`.

### 4.4. Счета

| Метод | Путь | Назначение |
|---|---|---|
| `GET` | `/accounts` | Список счетов с балансами |
| `POST` | `/accounts` | Создать счёт (`opening_balance_minor`) |
| `PATCH` | `/accounts/{id}` | Изменить только метаданные (LWW); `balance_minor` read-only |
| `DELETE` | `/accounts/{id}` | Soft delete; body: `operation_id`, `reassign_to_account_id` |
| `POST` | `/accounts/{id}/adjustments` | Явная корректировка `BALANCE_ADJUSTMENT` |

`POST /accounts`:

```json
{
  "id": "uuid",
  "name": "Кредитная карта",
  "type": "CREDIT_CARD",
  "currency": "RUB",
  "opening_balance_minor": 0,
  "credit_limit_minor": 10000000,
  "description": "",
  "color": "#E11D48",
  "sort_order": 1
}
```

`balance_minor` в запросе игнорируется; сервер вычисляет его из `opening_balance_minor` и операций. В `PATCH /accounts/{id}` `balance_minor` и `opening_balance_minor` запрещены (`400 VALIDATION_ERROR`); для изменения баланса используйте `/accounts/{id}/adjustments`.

`POST /accounts/{id}/adjustments`:

```json
{
  "operation_id": "f1e2d3c4-b5a6-4978-8c9d-0e1f2a3b4c5d",
  "delta_minor": -50000,
  "reason": "Сверка с банком",
  "occurred_on": "2026-11-22"
}
```

Сервер:
- создаёт операцию `BALANCE_ADJUSTMENT`;
- пишет строку в `balance_adjustments`;
- меняет `balance_minor` на `delta_minor` (может быть отрицательным);
- **не создаёт** `tx`, поэтому корректировка не попадает в расходы/доходы;
- возвращает новый `balance_minor`.

`opening_balance_minor` задаётся только при создании счёта. Если нужен «стартовый» баланс для существующего счёта, это также оформляется через `BALANCE_ADJUSTMENT`.

`DELETE /accounts/{id}`:

```json
{
  "operation_id": "uuid",
  "reassign_to_account_id": "uuid"
}
```

Сервер обязан:
- запретить удаление единственного счёта;
- запретить удаление кредитки с непогашенным долгом;
- переназначить `transactions.account_id`, `transactions.target_id` (если target ACCOUNT), `recurring_transactions.account_id`, `budgets.account_id`, `favorite_transactions.account_id`, `debt_repayments.account_id`;
- пометить счёт `deleted_at`.

Это расширяет текущее поведение Android (которое не переназначает `favorite_tx` и `debt_repayments`).

### 4.5. Операции (простые доходы/расходы)

| Метод | Путь | Назначение |
|---|---|---|
| `GET` | `/transactions` | Список с фильтрами и курсором |
| `POST` | `/transactions` | Создать расход/доход |
| `GET` | `/transactions/{id}` | Получить операцию |
| `PATCH` | `/transactions/{id}` | Изменить только `note` (LWW); финансовые поля — только сторно |
| `POST` | `/transactions/{id}/void` | Сторно операции |
| `GET` | `/transactions/{id}/history` | История исправлений/сторно (опционально) |

Для `type = TRANSFER`, `CREDIT_PAYMENT`, `GOAL_DEPOSIT`, `GOAL_WITHDRAW` эндпоинт `POST /transactions` возвращает `400 USE_COMMAND_ENDPOINT` — используйте соответствующие командные эндпоинты.

**Правило изменения операции:** `PATCH /transactions/{id}` допускает только `note`. Изменение `amount_minor`, `account_id`, `occurred_on`, `category`, `type` и `spending_type` выполняется как `POST /transactions/{id}/void` + создание новой операции. Это сохраняет аудит и не расходится с политикой «финансовые/аналитические поля не LWW».

`POST /transactions`:

```json
{
  "id": "uuid",
  "operation_id": "uuid",
  "type": "EXPENSE",
  "amount_minor": 125050,
  "currency": "RUB",
  "category": "Продукты",
  "note": "Пятёрочка",
  "occurred_on": "2026-11-22",
  "account_id": "0f0b6f0e-...",
  "spending_type": "NECESSARY"
}
```

Ответ `201`:

```json
{
  "transaction": {
    "id": "8d2c0b1a-...",
    "type": "EXPENSE",
    "amount_minor": 125050,
    "account_id": "0f0b6f0e-...",
    "occurred_on": "2026-11-22",
    "revision": 1,
    "updated_at": "2026-11-22T10:15:01Z"
  },
  "affected": {
    "accounts": [
      { "id": "0f0b6f0e-...", "balance_minor": 12374950, "revision": 13 }
    ]
  }
}
```

`POST /transactions/{id}/void`:

```json
{
  "operation_id": "uuid",
  "occurred_on": "2026-11-23",
  "note": "Ошибочная операция"
}
```

Сервер создаёт сторнирующую операцию с `type = REVERSAL`, связывает её с исходной через `reverses_transaction_id`, помечает исходную `deleted_at`/`voided_at` и возвращает затронутые счета. Для составных операций используйте их собственные `/void`.

Сторно — единственный способ «удалить» финансовую операцию. Физическое удаление строки `tx` на сервере не выполняется; tombstones чистятся только по истечении 180 дней.

Для всех командных эндпоинтов ниже (`/transfers`, `/credit-card-repayments`, `/goal-transfers`, `/debt-repayments`) изменение параметров после создания не поддерживается: только создание и `/void`. Это соответствует утверждённой политике сторно/reversal.

### 4.6. Переводы

| Метод | Путь | Назначение |
|---|---|---|
| `POST` | `/transfers` | Перевод между обычными счетами |
| `GET` | `/transfers/{id}` | Детали |
| `POST` | `/transfers/{id}/void` | Сторно перевода |

`POST /transfers`:

```json
{
  "operation_id": "5d1f0f6e-...",
  "from_account_id": "0f0b6f0e-...",
  "to_account_id": "8a7c1d2e-...",
  "amount_minor": 1000000,
  "occurred_on": "2026-11-22",
  "note": "На накопительный"
}
```

Правила:
- `from_account.type != CREDIT_CARD`;
- `amount_minor <= available_balance(from_account)`;
- `from_account_id != to_account_id`;
- если получатель — кредитка, использовать `/credit-card-repayments`, а не `/transfers` (или сервер сам превращает в `CREDIT_PAYMENT`, но лучше явно).

Ответ `201`: `transaction` + `affected.accounts`.

### 4.7. Погашение кредитной карты

| Метод | Путь | Назначение |
|---|---|---|
| `POST` | `/credit-card-repayments` | Погашение долга |
| `POST` | `/credit-card-repayments/{id}/void` | Сторно |

Запрос:

```json
{
  "operation_id": "a1b2...",
  "from_account_id": "0f0b6f0e-...",
  "credit_card_id": "c3d4...",
  "amount_minor": 2500000,
  "occurred_on": "2026-11-22",
  "note": "Погашение задолженности по карте"
}
```

Правила:
- `from_account` не кредитка;
- `amount_minor <= used_credit(credit_card)`;
- `amount_minor <= available_balance(from_account)`;
- `type = CREDIT_PAYMENT`, `target_type = ACCOUNT`, `target_id = credit_card_id`.

Ответ: `transaction`, `affected.accounts` с новым `balance_minor` карты (долг) и источника.

### 4.8. Пополнение/снятие цели

| Метод | Путь | Назначение |
|---|---|---|
| `POST` | `/goal-transfers` | Пополнение или снятие |
| `POST` | `/goal-transfers/{id}/void` | Сторно |

Запрос:

```json
{
  "operation_id": "b2c3...",
  "goal_id": "d4e5...",
  "account_id": "0f0b6f0e-...",
  "direction": "DEPOSIT",
  "amount_minor": 500000,
  "occurred_on": "2026-11-22",
  "note": "Пополнение цели «Отпуск»"
}
```

`direction`: `DEPOSIT` или `WITHDRAW`.

Правила:
- `DEPOSIT`: `amount_minor <= available_balance(account)`; увеличить `goals.saved_amount_minor`; если достигнута цель — `is_completed = true`, `status = COMPLETED`;
- `WITHDRAW`: `amount_minor <= goals.saved_amount_minor`; уменьшить; если была завершена и стало меньше цели — `status = ACTIVE`;
- `type = GOAL_DEPOSIT` / `GOAL_WITHDRAW`, `target_type = GOAL`, `target_id = goal_id`;
- операция **не** входит в расходы/доходы.

Ответ: `transaction`, `affected.goals`, `affected.accounts`.

### 4.9. Долги и погашения

| Метод | Путь | Назначение |
|---|---|---|
| `GET` | `/debts` | Список долгов |
| `POST` | `/debts` | Создать запись |
| `PATCH` | `/debts/{id}` | Метаданные |
| `DELETE` | `/debts/{id}` | Soft delete; при наличии погашений — атомарное сторно или отказ |
| `GET` | `/debts/{id}/repayments` | История |
| `POST` | `/debts/{id}/repayments` | Погашение/получение возврата |
| `POST` | `/debt-repayments/{id}/void` | Сторно погашения |

`POST /debts/{id}/repayments`:

```json
{
  "operation_id": "c3d4...",
  "account_id": "0f0b6f0e-...",
  "amount_minor": 100000,
  "paid_on": "2026-11-22",
  "note": "Частичное погашение"
}
```

Правила:
- `amount_minor <= remaining_amount_minor`;
- для `I_OWE` — `amount_minor <= available_balance(account)`;
- создать `debt_repayment` + `tx` (`type = TRANSFER`, `target_type = null`, `target_id = null`, `category = "Долги"`);
- обновить `remaining_amount_minor`; при нуле `status = REPAID`;
- скорректировать баланс:
  - `I_OWE`: обычный счёт `-`, кредитка `+`;
  - `OWED_TO_ME`: обычный счёт `+`, кредитка `-`.

`DELETE /debts/{id}` лучше реализовать как отдельную операцию `DEBT_DELETE`, которая в одной транзакции сторнирует все погашения и помечает долг удалённым. Это повторяет текущий `deleteDebt()`.

### 4.10. Цели, бюджеты, регулярные, избранные, правила

CRUD-эндпоинты:

| Метод | Путь | Назначение |
|---|---|---|
| `GET/POST` | `/goals` | Список/создание целей |
| `PATCH/DELETE` | `/goals/{id}` | Метаданные/soft delete |
| `GET/POST` | `/budgets` | Список/создание |
| `PATCH/DELETE` | `/budgets/{id}` | Изменение/soft delete |
| `GET/POST` | `/recurring-transactions` | Список/создание |
| `PATCH/DELETE` | `/recurring-transactions/{id}` | Изменение/soft delete |
| `POST` | `/recurring-transactions/{id}/pause` | Пауза |
| `POST` | `/recurring-transactions/{id}/resume` | Возобновление |
| `GET/POST` | `/favorite-transactions` | Список/создание |
| `PATCH/DELETE` | `/favorite-transactions/{id}` | Изменение/удаление |
| `GET` | `/classification-rules` | Список правил |
| `PUT` | `/classification-rules/{category}` | Upsert правила |

**Создание цели:** разрешён `initial_saved_minor`. Сервер фиксирует операцию `GOAL_INITIAL` с `operation_id`, устанавливает `goals.initial_saved_minor` и `goals.saved_amount_minor = initial_saved_minor`. В `PATCH /goals/{id}` поле `saved_amount_minor` запрещено; изменения — только через `/goal-transfers`.

```json
POST /goals
{
  "id": "d4e5f6a7-...",
  "operation_id": "a9b8c7d6-...",
  "name": "Отпуск",
  "target_amount_minor": 10000000,
  "initial_saved_minor": 500000,
  "target_on": "2027-06-01",
  "priority": "HIGH",
  "status": "ACTIVE",
  "include_in_total": false
}
```

**Регулярные платежи:** создание/изменение шаблона синхронизируется; `next_on` и `last_on` назначает сервер. Серверный планировщик — основной генератор операций. Клиентский резервный режим использует тот же детерминированный `operation_id` (см. 3.4).

Создание регулярного платежа:

```json
{
  "id": "e5f6...",
  "amount_minor": 150000,
  "type": "EXPENSE",
  "category": "Подписки",
  "note": "Музыка",
  "account_id": "0f0b6f0e-...",
  "frequency": "MONTHLY",
  "start_on": "2026-12-01",
  "end_on": null,
  "is_active": true
}
```

Ответ:

```json
{
  "recurring_transaction": {
    "id": "e5f6...",
    "amount_minor": 150000,
    "frequency": "MONTHLY",
    "start_on": "2026-12-01",
    "end_on": null,
    "next_on": "2026-12-01",
    "last_on": null,
    "is_active": true,
    "revision": 1
  }
}
```

`next_on` и `last_on` клиент только читает. Если клиент присылает их в `PATCH`, сервер игнорирует или возвращает `400 VALIDATION_ERROR`.

### 4.11. Аналитика для ПК-клиента

**В MVP серверные аналитические эндпоинты не реализуются (утверждено).** ПК-клиент получает данные через `sync/pull` и считает аналитику **локально** по тем же правилам, что Android:

- `SQL_EXPENSE_CONDITION` / `isExpenseForAnalytics`;
- кредитка — долг, покупка по кредитке не расход;
- `credit_payment` — расход;
- переводы и операции с целями — не доход/расход;
- `occurred_on` — календарная дата;
- суммы — в копейках.

Это даёт максимальный паритет с Android и не требует дублировать аналитические формулы на сервере.

В будущем (не в MVP) возможны серверные эндпоинты:

| Метод | Путь | Назначение |
|---|---|---|
| `GET` | `/analytics/summary` | Доходы, расходы, net |
| `GET` | `/analytics/categories` | Разбивка по категориям |
| `GET` | `/analytics/cashflow` | Денежный поток и классификация |
| `GET` | `/analytics/forecast` | Прогноз на конец месяца |

Их нельзя добавлять в MVP без отдельного решения: они создают второй источник истины для аналитики.

### 4.12. Примеры JSON

#### Создание расхода

```json
POST /api/v1/transactions
Idempotency-Key: 9a1c-...

{
  "id": "8d2c0b1a-4e5f-4a6b-9c7d-1e2f3a4b5c6d",
  "operation_id": "9a1c2b3d-4e5f-6a7b-8c9d-0e1f2a3b4c5d",
  "type": "EXPENSE",
  "amount_minor": 125050,
  "currency": "RUB",
  "category": "Продукты",
  "note": "Пятёрочка",
  "occurred_on": "2026-11-22",
  "account_id": "0f0b6f0e-1a2b-4c3d-8e9f-0a1b2c3d4e5f",
  "spending_type": "NECESSARY"
}
```

#### Перевод между счетами

```json
POST /api/v1/transfers
Idempotency-Key: 5d1f-...

{
  "operation_id": "5d1f0f6e-7d7a-4e2d-9c2c-2f6f3a1b9c11",
  "from_account_id": "0f0b6f0e-1a2b-4c3d-8e9f-0a1b2c3d4e5f",
  "to_account_id": "8a7c1d2e-3b4c-4d5e-9f6a-7b8c9d0e1f2a",
  "amount_minor": 1000000,
  "occurred_on": "2026-11-22",
  "note": "На накопительный"
}
```

#### Погашение кредитки

```json
POST /api/v1/credit-card-repayments
Idempotency-Key: a1b2-...

{
  "operation_id": "a1b2c3d4-e5f6-4a7b-8c9d-0e1f2a3b4c5d",
  "from_account_id": "0f0b6f0e-1a2b-4c3d-8e9f-0a1b2c3d4e5f",
  "credit_card_id": "c3d4e5f6-a7b8-4c9d-8e0f-1a2b3c4d5e6f",
  "amount_minor": 2500000,
  "occurred_on": "2026-11-22",
  "note": "Погашение задолженности"
}
```

#### Пополнение цели

```json
POST /api/v1/goal-transfers
Idempotency-Key: b2c3-...

{
  "operation_id": "b2c3d4e5-f6a7-4b8c-9d0e-1f2a3b4c5d6e",
  "goal_id": "d4e5f6a7-b8c9-4d0e-8f1a-2b3c4d5e6f7a",
  "account_id": "0f0b6f0e-1a2b-4c3d-8e9f-0a1b2c3d4e5f",
  "direction": "DEPOSIT",
  "amount_minor": 500000,
  "occurred_on": "2026-11-22",
  "note": "Пополнение цели «Отпуск»"
}
```

#### Создание регулярного платежа

```json
POST /api/v1/recurring-transactions
Idempotency-Key: e5f6-...

{
  "id": "e5f6a7b8-c9d0-4e1f-8a2b-3c4d5e6f7a8b",
  "amount_minor": 150000,
  "type": "EXPENSE",
  "category": "Подписки",
  "note": "Музыка",
  "account_id": "0f0b6f0e-1a2b-4c3d-8e9f-0a1b2c3d4e5f",
  "frequency": "MONTHLY",
  "start_on": "2026-12-01",
  "end_on": null,
  "is_active": true
}
```

---

## 5. Схема серверной БД (черновик)

Рекомендуемая СУБД — PostgreSQL. Деньги — `BIGINT` в копейках, даты — `DATE`, системные моменты — `TIMESTAMPTZ` (UTC).

Для всех sync-сущностей подразумеваются поля `created_at`, `updated_at`, `client_updated_at`, `deleted_at`, `revision`, `device_id`. В DDL ниже `client_updated_at` местами опущен для краткости; при реализации он добавляется во все синхронизируемые таблицы.

### 5.1. Таблицы

Миграция `0002_auth` создаёт `users`, `devices`, `pairing_codes`, `audit_log` и сидирует единственного пользователя `00000000-0000-0000-0000-000000000001`.

```sql
CREATE TABLE users (
  id              UUID PRIMARY KEY,
  created_at      TIMESTAMPTZ NOT NULL DEFAULT now(),
  updated_at      TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE TABLE devices (
  id              UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  user_id         UUID NOT NULL REFERENCES users(id),
  name            TEXT NOT NULL,
  platform        TEXT NOT NULL CHECK (platform IN ('android', 'pc', 'other')),
  token_hash      BYTEA NOT NULL UNIQUE,
  last_seen_at    TIMESTAMPTZ,
  created_at      TIMESTAMPTZ NOT NULL DEFAULT now(),
  updated_at      TIMESTAMPTZ NOT NULL DEFAULT now(),
  revoked_at      TIMESTAMPTZ
);

CREATE TABLE pairing_codes (
  id              UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  user_id         UUID NOT NULL REFERENCES users(id),
  code            TEXT NOT NULL UNIQUE,
  device_name     TEXT,
  platform        TEXT,
  expires_at      TIMESTAMPTZ NOT NULL,
  used_at         TIMESTAMPTZ,
  created_at      TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE INDEX idx_pairing_codes_expires_at ON pairing_codes (expires_at);

CREATE TABLE accounts (
  id                      UUID PRIMARY KEY,
  user_id                 UUID NOT NULL REFERENCES users(id),
  name                    TEXT NOT NULL,
  type                    TEXT NOT NULL,          -- BANK_ACCOUNT / CARD / CREDIT_CARD / CASH / SAVINGS / OTHER
  currency                CHAR(3) NOT NULL DEFAULT 'RUB',
  opening_balance_minor   BIGINT NOT NULL DEFAULT 0,
  balance_minor           BIGINT NOT NULL DEFAULT 0,
  credit_limit_minor      BIGINT NOT NULL DEFAULT 0,
  description             TEXT,
  color                   TEXT,
  sort_order              INTEGER NOT NULL DEFAULT 0,
  created_at              TIMESTAMPTZ NOT NULL DEFAULT now(),
  updated_at              TIMESTAMPTZ NOT NULL DEFAULT now(),
  deleted_at              TIMESTAMPTZ,
  revision                BIGINT NOT NULL DEFAULT 1,
  device_id               UUID REFERENCES devices(id)
);

CREATE TABLE operations (
  id              UUID PRIMARY KEY,             -- operation_id
  user_id         UUID NOT NULL REFERENCES users(id),
  device_id       UUID REFERENCES devices(id),
  type            TEXT NOT NULL,                 -- EXPENSE_CREATE / INCOME_CREATE / TRANSFER_CREATE / CREDIT_REPAYMENT_CREATE / GOAL_DEPOSIT / GOAL_WITHDRAW / GOAL_INITIAL / DEBT_REPAYMENT_CREATE / BALANCE_ADJUSTMENT / REVERSAL / RECURRING_EXECUTION
  request_hash    TEXT NOT NULL,
  status          TEXT NOT NULL,                 -- PROCESSING / APPLIED / REJECTED / FAILED
  result_json     JSONB,
  error_code      TEXT,
  created_at      TIMESTAMPTZ NOT NULL DEFAULT now(),
  applied_at      TIMESTAMPTZ,
  UNIQUE (user_id, id)
);

CREATE TABLE audit_log (
  id              BIGSERIAL PRIMARY KEY,
  created_at      TIMESTAMPTZ NOT NULL DEFAULT now(),
  event           TEXT NOT NULL,
  details         JSONB
);

CREATE TABLE transactions (
  id              UUID PRIMARY KEY,
  user_id         UUID NOT NULL REFERENCES users(id),
  type            TEXT NOT NULL,                 -- EXPENSE / INCOME / TRANSFER / CREDIT_PAYMENT / GOAL_DEPOSIT / GOAL_WITHDRAW
  amount_minor    BIGINT NOT NULL CHECK (amount_minor > 0),
  currency        CHAR(3) NOT NULL DEFAULT 'RUB',
  category        TEXT NOT NULL,
  note            TEXT,
  occurred_on     DATE NOT NULL,
  account_id      UUID REFERENCES accounts(id),
  target_type     TEXT,                          -- ACCOUNT / GOAL / NULL
  target_id       UUID,                          -- accounts.id или goals.id
  spending_type   TEXT,                          -- NECESSARY / WANTS / IMPULSIVE / REGULAR
  recurring_id    UUID,
  is_recurring    BOOLEAN NOT NULL DEFAULT false,
  operation_id    UUID REFERENCES operations(id),
  op_group_id     UUID,
  reverses_transaction_id UUID REFERENCES transactions(id),  -- для REVERSAL
  created_at      TIMESTAMPTZ NOT NULL DEFAULT now(),
  updated_at      TIMESTAMPTZ NOT NULL DEFAULT now(),
  deleted_at      TIMESTAMPTZ,
  revision        BIGINT NOT NULL DEFAULT 1,
  device_id       UUID REFERENCES devices(id)
);

CREATE TABLE goals (
  id                  UUID PRIMARY KEY,
  user_id             UUID NOT NULL REFERENCES users(id),
  name                TEXT NOT NULL,
  target_amount_minor BIGINT NOT NULL,
  initial_saved_minor BIGINT NOT NULL DEFAULT 0,    -- задаётся операцией GOAL_INITIAL
  saved_amount_minor  BIGINT NOT NULL DEFAULT 0,   -- read-only, initial + goal-transfers
  target_on           DATE,
  description         TEXT,
  icon                TEXT,
  is_enabled          BOOLEAN NOT NULL DEFAULT true,
  include_in_total    BOOLEAN NOT NULL DEFAULT false,
  is_completed        BOOLEAN NOT NULL DEFAULT false,
  priority            TEXT NOT NULL DEFAULT 'MEDIUM',
  status              TEXT NOT NULL DEFAULT 'ACTIVE',
  created_at          TIMESTAMPTZ NOT NULL DEFAULT now(),
  updated_at          TIMESTAMPTZ NOT NULL DEFAULT now(),
  deleted_at          TIMESTAMPTZ,
  revision            BIGINT NOT NULL DEFAULT 1,
  device_id           UUID REFERENCES devices(id)
);

CREATE TABLE budgets (
  id                  UUID PRIMARY KEY,
  user_id             UUID NOT NULL REFERENCES users(id),
  category            TEXT NOT NULL,
  limit_amount_minor  BIGINT NOT NULL,
  account_id          UUID REFERENCES accounts(id),  -- NULL = все счета
  is_enabled          BOOLEAN NOT NULL DEFAULT true,
  alert_threshold     INTEGER NOT NULL DEFAULT 80,
  created_at          TIMESTAMPTZ NOT NULL DEFAULT now(),
  updated_at          TIMESTAMPTZ NOT NULL DEFAULT now(),
  deleted_at          TIMESTAMPTZ,
  revision            BIGINT NOT NULL DEFAULT 1,
  device_id           UUID REFERENCES devices(id)
);

CREATE TABLE recurring_transactions (
  id              UUID PRIMARY KEY,
  user_id         UUID NOT NULL REFERENCES users(id),
  amount_minor    BIGINT NOT NULL,
  type            TEXT NOT NULL,                 -- EXPENSE / INCOME
  category        TEXT NOT NULL,
  note            TEXT,
  account_id      UUID NOT NULL REFERENCES accounts(id),
  frequency       TEXT NOT NULL,                 -- DAILY / WEEKLY / MONTHLY / YEARLY
  start_on        DATE NOT NULL,
  end_on          DATE,
  next_on         DATE NOT NULL,                 -- серверное поле
  last_on         DATE,                          -- серверное поле
  is_active       BOOLEAN NOT NULL DEFAULT true,
  created_at      TIMESTAMPTZ NOT NULL DEFAULT now(),
  updated_at      TIMESTAMPTZ NOT NULL DEFAULT now(),
  deleted_at      TIMESTAMPTZ,
  revision        BIGINT NOT NULL DEFAULT 1,
  device_id       UUID REFERENCES devices(id)
);

CREATE TABLE favorite_transactions (
  id              UUID PRIMARY KEY,
  user_id         UUID NOT NULL REFERENCES users(id),
  name            TEXT NOT NULL,
  amount_minor    BIGINT NOT NULL,
  type            TEXT NOT NULL,                 -- EXPENSE / INCOME
  category        TEXT NOT NULL,
  account_id      UUID NOT NULL REFERENCES accounts(id),
  note            TEXT,
  spending_type   TEXT,
  created_at      TIMESTAMPTZ NOT NULL DEFAULT now(),
  updated_at      TIMESTAMPTZ NOT NULL DEFAULT now(),
  deleted_at      TIMESTAMPTZ,
  revision        BIGINT NOT NULL DEFAULT 1,
  device_id       UUID REFERENCES devices(id)
);

CREATE TABLE debts (
  id                      UUID PRIMARY KEY,
  user_id                 UUID NOT NULL REFERENCES users(id),
  person_name             TEXT NOT NULL,
  type                    TEXT NOT NULL,          -- OWED_TO_ME / I_OWE
  original_amount_minor   BIGINT NOT NULL,
  remaining_amount_minor  BIGINT NOT NULL,        -- read-only, вычисляется погашениями
  description             TEXT,
  opened_on               DATE NOT NULL,
  status                  TEXT NOT NULL DEFAULT 'ACTIVE',
  created_at              TIMESTAMPTZ NOT NULL DEFAULT now(),
  updated_at              TIMESTAMPTZ NOT NULL DEFAULT now(),
  deleted_at              TIMESTAMPTZ,
  revision                BIGINT NOT NULL DEFAULT 1,
  device_id               UUID REFERENCES devices(id)
);

CREATE TABLE debt_repayments (
  id              UUID PRIMARY KEY,
  user_id         UUID NOT NULL REFERENCES users(id),
  debt_id         UUID NOT NULL REFERENCES debts(id),
  amount_minor    BIGINT NOT NULL,
  paid_on         DATE NOT NULL,
  account_id      UUID NOT NULL REFERENCES accounts(id),
  transaction_id  UUID REFERENCES transactions(id),
  operation_id    UUID REFERENCES operations(id),
  created_at      TIMESTAMPTZ NOT NULL DEFAULT now(),
  updated_at      TIMESTAMPTZ NOT NULL DEFAULT now(),
  deleted_at      TIMESTAMPTZ,
  revision        BIGINT NOT NULL DEFAULT 1,
  device_id       UUID REFERENCES devices(id)
);

CREATE TABLE classification_rules (
  id              UUID PRIMARY KEY,
  user_id         UUID NOT NULL REFERENCES users(id),
  category        TEXT NOT NULL,
  spending_type   TEXT NOT NULL,
  created_at      TIMESTAMPTZ NOT NULL DEFAULT now(),
  updated_at      TIMESTAMPTZ NOT NULL DEFAULT now(),
  deleted_at      TIMESTAMPTZ,
  revision        BIGINT NOT NULL DEFAULT 1,
  device_id       UUID REFERENCES devices(id),
  UNIQUE (user_id, category)
);

CREATE TABLE balance_adjustments (
  id              UUID PRIMARY KEY,
  user_id         UUID NOT NULL REFERENCES users(id),
  account_id      UUID NOT NULL REFERENCES accounts(id),
  delta_minor     BIGINT NOT NULL,              -- может быть отрицательным
  reason          TEXT,
  occurred_on     DATE NOT NULL,
  operation_id    UUID NOT NULL REFERENCES operations(id),
  created_at      TIMESTAMPTZ NOT NULL DEFAULT now(),
  updated_at      TIMESTAMPTZ NOT NULL DEFAULT now(),
  deleted_at      TIMESTAMPTZ,
  revision        BIGINT NOT NULL DEFAULT 1,
  device_id       UUID REFERENCES devices(id)
);
```

### 5.2. Индексы для pull и выборок

```sql
CREATE INDEX idx_accounts_pull ON accounts (user_id, updated_at, id);
CREATE INDEX idx_transactions_pull ON transactions (user_id, updated_at, id);
CREATE INDEX idx_goals_pull ON goals (user_id, updated_at, id);
CREATE INDEX idx_budgets_pull ON budgets (user_id, updated_at, id);
CREATE INDEX idx_recurring_pull ON recurring_transactions (user_id, updated_at, id);
CREATE INDEX idx_favorites_pull ON favorite_transactions (user_id, updated_at, id);
CREATE INDEX idx_debts_pull ON debts (user_id, updated_at, id);
CREATE INDEX idx_debt_repayments_pull ON debt_repayments (user_id, updated_at, id);
CREATE INDEX idx_classification_pull ON classification_rules (user_id, updated_at, id);
CREATE INDEX idx_balance_adjustments_pull ON balance_adjustments (user_id, updated_at, id);

CREATE INDEX idx_transactions_account_date ON transactions (user_id, account_id, occurred_on DESC);
CREATE INDEX idx_transactions_type_date ON transactions (user_id, type, occurred_on DESC);
CREATE INDEX idx_debt_repayments_debt ON debt_repayments (debt_id);
CREATE INDEX idx_operations_user ON operations (user_id, created_at);
CREATE UNIQUE INDEX uq_operations_user_id ON operations (user_id, id);

-- Защита от дублей регулярных платежей
CREATE UNIQUE INDEX uq_tx_recurring_date
ON transactions (recurring_id, occurred_on)
WHERE recurring_id IS NOT NULL;
```

### 5.3. Идемпотентность и составные операции

- `operations.id` = `operation_id`.
- Уникальность `(user_id, id)`.
- `request_hash` — SHA-256 от нормализованного JSON; при повторном `operation_id` с другим payload — `409 OPERATION_ID_REUSED`.
- `transactions.operation_id` и `transactions.op_group_id` позволяют найти все строки операции.
- Для команд, создающих несколько строк (в будущем double-entry), все строки получают один `op_group_id`.
- `result_json` хранит снимок ответа, чтобы повторный запрос вернул тот же результат.
- `operations` и tombstones хранятся 180 дней. После очистки старых tombstones сервер обязан увеличить «эпоху» или вернуть устройству `requires_full_resync: true`, если его курсор старше границы хранения.
- Административная очистка выполняется CLI: `fintrack-server admin purge-tombstones --older-than=180d`. HTTP-эндпоинт очистки в MVP не делаем.

### 5.4. Серверная генерация регулярных платежей

- Планировщик запускается раз в сутки по таймзоне пользователя.
- Выбирает `recurring_transactions.is_active = true AND next_on <= current_date`.
- Для каждой записи формирует `operation_id = UUIDv5(FINTRACK_RECURRING_NAMESPACE, recurring_id + ":" + occurred_on)`.
- Вставляет `tx` и обновляет `last_on/next_on` в одной транзакции.
- Уникальный индекс `(recurring_id, occurred_on)` отсекает дубли, даже если клиентский резервный воркер успел создать такую же операцию.
- При выходе `next_on` за `end_on` запись деактивируется.

---

## 6. Влияние на Android-приложение

### 6.1. Изменения в `DB.java`

**Схема (DB_VERSION 12 → 13+):**

Для всех синхронизируемых таблиц добавить:

```sql
ALTER TABLE account ADD COLUMN uuid TEXT;
ALTER TABLE account ADD COLUMN created_at INTEGER;
ALTER TABLE account ADD COLUMN updated_at INTEGER;
ALTER TABLE account ADD COLUMN deleted_at INTEGER;
ALTER TABLE account ADD COLUMN revision INTEGER DEFAULT 0;
ALTER TABLE account ADD COLUMN sync_state INTEGER DEFAULT 0; -- 0 synced, 1 pending, 2 conflict
```

Аналогично для `tx`, `goals`, `budget`, `recurring_tx`, `favorite_tx`, `debts`, `debt_repayments`, `user_classification_rules`.

Для `tx` дополнительно:

```sql
ALTER TABLE tx ADD COLUMN operation_id TEXT;
ALTER TABLE tx ADD COLUMN op_group_id TEXT;
ALTER TABLE tx ADD COLUMN target_type TEXT;       -- ACCOUNT / GOAL
ALTER TABLE tx ADD COLUMN target_id TEXT;         -- UUID
ALTER TABLE tx ADD COLUMN occurred_on TEXT;       -- yyyy-MM-dd
ALTER TABLE tx ADD COLUMN reverses_transaction_id INTEGER; -- локальный id исходной операции
```

Для `account`:

```sql
ALTER TABLE account ADD COLUMN opening_balance REAL DEFAULT 0;
```

Для `goals`:

```sql
ALTER TABLE goals ADD COLUMN initial_saved REAL DEFAULT 0;
```

Для `goals`/`debts` — `saved_amount`/`remaining_amount` остаются, но помечаются как read-only при синхронизации. `goals.saved_amount = initial_saved + сумма goal-переводов`.

Новая локальная таблица корректировок баланса:

```sql
CREATE TABLE balance_adjustments (
  id INTEGER PRIMARY KEY AUTOINCREMENT,
  uuid TEXT NOT NULL UNIQUE,
  account_id INTEGER NOT NULL,
  delta REAL NOT NULL,
  reason TEXT,
  occurred_on TEXT NOT NULL,
  operation_id TEXT NOT NULL,
  created_at INTEGER,
  updated_at INTEGER,
  deleted_at INTEGER,
  revision INTEGER DEFAULT 0
);
```

Новые таблицы:

```sql
CREATE TABLE sync_outbox (
  id INTEGER PRIMARY KEY AUTOINCREMENT,
  mutation_id TEXT NOT NULL UNIQUE,
  operation_id TEXT,
  entity TEXT NOT NULL,
  action TEXT NOT NULL,
  entity_uuid TEXT,
  client_updated_at INTEGER,
  payload_json TEXT NOT NULL,
  status TEXT NOT NULL DEFAULT 'PENDING', -- PENDING / SENDING / SYNCED / CONFLICT / FAILED
  attempts INTEGER DEFAULT 0,
  last_error TEXT,
  created_at INTEGER NOT NULL
);

CREATE TABLE sync_state (
  key TEXT PRIMARY KEY,
  value TEXT
); -- device_id, user_id, last_cursor, last_pull_at, last_push_at

CREATE TABLE sync_conflicts (
  id INTEGER PRIMARY KEY AUTOINCREMENT,
  entity TEXT NOT NULL,
  entity_uuid TEXT NOT NULL,
  local_json TEXT,
  server_json TEXT,
  created_at INTEGER NOT NULL
);

CREATE UNIQUE INDEX idx_account_uuid ON account(uuid);
CREATE UNIQUE INDEX idx_tx_uuid ON tx(uuid);
CREATE UNIQUE INDEX idx_goals_uuid ON goals(uuid);
CREATE UNIQUE INDEX idx_budget_uuid ON budget(uuid);
CREATE UNIQUE INDEX idx_recurring_uuid ON recurring_tx(uuid);
CREATE UNIQUE INDEX idx_favorite_uuid ON favorite_tx(uuid);
CREATE UNIQUE INDEX idx_debts_uuid ON debts(uuid);
CREATE UNIQUE INDEX idx_debt_repayments_uuid ON debt_repayments(uuid);
```

**Методы:**

- Добавить `getChangesSince(cursor)`, `applyRemote...`, `markSynced`, `recordTombstone`, `recomputeBalances`, `validateTransaction`, `validateTransfer`, `applyBalanceAdjustment`.
- В `addTransaction`, `updateTransaction`, `deleteTransaction`, `addTransfer`, `addCreditCardRepayment`, `repayDebt`, `deleteDebt`, `transferGoalMoney`, `processDueRecurringTransactions`, `addGoal/updateGoal/deleteGoal`, `addBudget/updateBudget/deleteBudget`, `addRecurring/updateRecurring/deleteRecurring`, `addFavorite/updateFavorite/deleteFavorite`, `learnUserClassificationRule` — в той же транзакции писать outbox.
- `updateAccount` — запретить менять `balance` при синхронизации; вместо этого `BalanceAdjustment` через отдельный метод/операцию `BALANCE_ADJUSTMENT`.
- `addGoal` — принимать `initial_saved` и писать операцию `GOAL_INITIAL`; `updateGoal` не должен менять `saved_amount` напрямую.
- `processDueRecurringTransactions` — использовать детерминированный `operation_id` (UUIDv5), чтобы резервная генерация на клиенте не создавала дубли с сервером.
- `repairDatabaseState` — не выполнять destructive-UPDATE на каждом `onOpen`; сделать одноразовым по флагу.
- `onUpgrade` — добавить новые колонки/таблицы идемпотентно; `ensureColumnsExist` расширить на все таблицы.

**Важно:** не менять `SQL_EXPENSE_CONDITION`, `isExpenseForAnalytics`, знаки кредитки, формулы целей/долгов/бюджетов. Все новые проверки должны быть совместимы с текущими тестами `CreditCardAccountTest`.

**Импорт legacy-данных:** отрицательные балансы обычных счетов импортируются как есть. При первой синхронизации сервер сравнивает импортированный `balance` с расчётным и создаёт `BALANCE_ADJUSTMENT` на разницу; в UI это отображается как «Начальная корректировка баланса».

### 6.2. Слой `FinanceService`/`SyncRepository`

Рекомендуемая структура:

```
data/local/DB.java              — SQLiteOpenHelper + DAO-методы
data/local/SyncOutboxDao.java
data/remote/ApiClient.java      — Retrofit/OkHttp
data/remote/dto/*.java
data/repository/FinanceRepository.java
data/repository/SyncRepository.java
domain/FinanceService.java      — бизнес-правила, вызовы DB в транзакции
sync/SyncManager.java
sync/SyncWorker.java            — WorkManager
sync/SyncScheduler.java
```

Внедрение:

1. Activity не вызывает `DB` напрямую для записи; вызывает `FinanceService`.
2. `FinanceService` выполняет локальную операцию и пишет outbox в одной транзакции.
3. `SyncRepository` отвечает за push/pull, конфликты и курсор.
4. `SyncWorker` запускается:
   - при старте приложения;
   - после каждой локальной мутации (OneTimeWorkRequest с debounce);
   - периодически (например, каждые 15–30 минут при наличии сети);
   - по pull-to-refresh.

Ограничения WorkManager: `NetworkType.CONNECTED`, exponential backoff, уникальная работа `"fintrack_sync"` с `ExistingWorkPolicy.KEEP`/`APPEND_OR_REPLACE`.

### 6.3. `BackupManager`

- Оставить как **пользовательский экспорт**, не использовать в sync.
- **Решение: выпускаем `BACKUP_VERSION = 2`** с UUID и полным набором сущностей: `accounts` (включая `credit_limit`, `sort_order`), `transactions` (включая `target_type/target_id`, `operation_id`), `goals` (включая `initial_saved`), `budgets`, `recurring_tx`, `favorite_tx`, `debts`, `debt_repayments`, `user_classification_rules`.
- В JSON v2 включаются **только бизнес-данные + UUID**. Sync-поля (`revision`, `updated_at`, `device_id`) не включаются: сервер назначает их при восстановлении.
- При включённой синхронизации показываем предупреждение: **восстановление из v1 не поддерживается**. Восстановление v2:
  - либо создаёт операции через `FinanceService` (тогда они уйдут на сервер),
  - либо запрещено с сообщением «отключите синхронизацию».
- Legacy-таблицу `goal` в v2 либо не включаем, либо помечаем как deprecated и не используем как источник истины.

### 6.4. Какие Activity затрагиваются

| Activity | Влияние |
|---|---|
| `AddTransactionActivity` | Среднее: генерировать `operation_id`, вызывать `FinanceService.createExpense/Income/Transfer/void`; обрабатывать `422`/`409`; для перевода — командный эндпоинт. Изменение суммы/счёта/даты/категории/`spending_type` — только через сторно + новую операцию; `PATCH` — только заметка |
| `AccountsListActivity`, `MainActivity` | Среднее: погашение кредитки — через `FinanceService.repayCreditCard`; баланс — read-only; показывать «синхронизируется» |
| `AddEditAccountActivity` | Заметное: баланс существующего счёта **read-only**; добавить «Корректировка баланса» (`BALANCE_ADJUSTMENT`); при создании — `opening_balance` |
| `GoalActivity`, встроенные цели в `MainActivity` | Среднее: пополнение/снятие — через `FinanceService.goalTransfer`; `saved_amount` read-only; начальная сумма при создании — `GOAL_INITIAL` |
| `DebtsActivity` | Среднее: погашение — через `FinanceService.repayDebt`; `remaining_amount` read-only |
| `BudgetsActivity`, `AddEditBudgetActivity` | Малое: CRUD через репозиторий; `account_id = 0` ↔ `null` |
| `RecurringActivity`, `AddEditRecurringActivity` | Среднее: CRUD через репозиторий; `next_on/last_on` только читать; серверная генерация — основная, локальный воркер — резервный |
| `FavoritesActivity` | Малое: CRUD через репозиторий |
| `AnalysisActivity`, `MoneyFlowActivity`, `BalanceHistoryActivity`, `CalendarActivity`, `SearchTransactionsActivity` | Практически без изменений: читают локальный кэш |
| `BackupActivity` | Среднее: формат v2, предупреждение о несовместимости v1 и о восстановлении при включённой синхронизации |
| `SecurityActivity`, `LockScreenActivity`, `CustomizeDashboardActivity` | Без изменений |
| `AppFeaturesActivity` | Без изменений (текст обновить позже) |

---

## 7. Влияние на ПК-клиент

### 7.1. Приоритетные эндпоинты

**Первая очередь (чтение и локальная аналитика):**

1. `POST /auth/pair` — привязка ПК по pairing code, созданному через CLI.
2. `GET /sync/pull` — полный/инкрементальный кэш.
3. `GET /accounts` — счета и балансы.
4. `GET /transactions` — журнал с фильтрами.
5. `GET /goals`, `GET /budgets`, `GET /debts`, `GET /recurring-transactions`, `GET /favorite-transactions`.
6. Локальный расчёт аналитики на ПК из pull-данных (серверные аналитические эндпоинты в MVP не делаем).
7. `GET /me` — проверка identity; `POST /auth/logout` — отзыв устройства.

**Вторая очередь (запись):**

8. `POST /transactions` — расход/доход.
9. `POST /transfers`.
10. `POST /credit-card-repayments`.
11. `POST /goal-transfers`.
12. `POST /debts/{id}/repayments`.
13. `PATCH /accounts/{id}`, `PATCH /goals/{id}`, `PATCH /budgets/{id}`, `PATCH /recurring-transactions/{id}` — только метаданные, LWW.
14. `PATCH /transactions/{id}` — только `note`; остальное — `/void` + новая операция.
15. `POST /accounts/{id}/adjustments` — `BALANCE_ADJUSTMENT`.
16. `POST /sync/push` — для офлайн-очереди ПК, если она будет.

### 7.2. Единый контракт

ПК-клиент обязан использовать:

- `amount_minor` (integer, копейки), `currency = RUB`;
- `occurred_on` / `target_on` / `paid_on` — `yyyy-MM-dd`;
- `created_at` / `updated_at` / `deleted_at` — RFC3339 UTC;
- те же enum-коды (`EXPENSE`, `CREDIT_PAYMENT`, `MONTHLY`, `NECESSARY`, …);
- `operation_id` для каждой денежной операции;
- `target_type/target_id` вместо полиморфного `target_account_id`;
- `revision`/`client_updated_at` для метаданных; сервер применяет автоматический LWW, клиент принимает итоговую версию;
- `409`/`422` для финансовых команд и `duplicate` для повторного `operation_id`.

### 7.3. Что ПК-клиент НЕ должен делать

1. **Не менять `balance_minor` напрямую.** Только команды или `POST /accounts/{id}/adjustments` (`BALANCE_ADJUSTMENT`).
2. **Не менять `goals.saved_amount_minor` напрямую.** Только `goal-transfers`.
3. **Не менять `debts.remaining_amount_minor` напрямую.** Только `debt-repayments`.
4. **Не отправлять `tx` с типом `TRANSFER`/`CREDIT_PAYMENT` в `POST /transactions`.** Только `/transfers` и `/credit-card-repayments`.
5. **Не редактировать сумму/счёт/дату/категорию/`spending_type` исторической операции через PATCH.** Только `/void` + новая операция. PATCH — только `note`.
6. **Не пытаться вручную разрешать конфликты в MVP.** Метаданные — автоматический LWW; финансовые команды — `409`/`422` с откатом оптимистичного эффекта.
7. **Не считать локальный баланс истиной.** После pull заменять серверным snapshot.
8. **Не генерировать регулярные платежи, если сервер доступен.** Только резервный офлайн-режим с детерминированным `operation_id`.
9. **Не менять `initial_saved_minor` после создания цели.** Только `GOAL_INITIAL` при создании.

Технология ПК-клиента выбирается позже (предварительно JavaFX); на API это не влияет. Основной упор — чтение и локальная аналитика.

---

## 8. Открытые вопросы и риски

### 8.1. Уточнения, не блокирующие MVP

Архитектурные решения зафиксированы в разделе 0. Ниже — только детали, которые можно уточнить по ходу реализации.

1. **QR для pairing code:** в MVP только текстовый код; QR — будущая задача.
2. **Tailscale:** использовать `tailscale serve` или привязывать API к tailnet-интерфейсу? В MVP порт остаётся на `127.0.0.1`.
3. **Backup v2:** точные имена полей JSON и порядок сущностей; состав уже утверждён (бизнес-данные + UUID, без sync-полей).
4. **`audit_log`:** срок хранения и нужен ли административный просмотр (CLI/веб) или достаточно SQL.
5. **Tombstone purge:** как сообщать клиентам о `requires_full_resync` после очистки — через ошибку pull или отдельный флаг в ответе.
6. **ПК-клиент:** JavaFX предварительно; окончательный выбор UI-технологии не влияет на API.

### 8.2. Риски миграции и эксплуатации

| Риск | Последствие | Смягчение |
|---|---|---|
| `REAL → копейки` | Потеря точности/расхождение на копейку | Backfill через `BigDecimal`, сверка сумм до/после, тесты на реальных данных |
| Добавление UUID к существующим записям | Дубли/потеря связей | Генерировать UUID по каждой строке, хранить локальный `id`, миграция в одной транзакции, backup перед миграцией |
| Прямое редактирование `account.balance` | Баланс на устройствах расходится с журналом | Убрать из UI, ввести `BALANCE_ADJUSTMENT`, сверка на сервере |
| Дубли регулярных платежей | Двойное списание | Серверная генерация + уникальный индекс `(recurring_id, occurred_on)` + детерминированный UUIDv5 `operation_id` |
| Резервный клиентский воркер | Дубли/расхождение `next_on` | Включать только при недоступности сервера; тот же UUIDv5; серверные `next_on/last_on` побеждают |
| Конфликт офлайн-операций | Сервер отклоняет операцию после оптимистичного UI | Откатывать локальный эффект, показывать уведомление; ручной merge не делаем в MVP |
| LWW метаданных | Поздняя офлайн-правка может перезаписать более новую | `client_updated_at` + серверное время; ограничение «слишком старых» правок при необходимости |
| `getBalanceHistoryDetails` уже неточен | История на Android и ПК разойдётся | Считать историю из журнала на ПК по тем же правилам; добавить `balance_adjustments` в расчёт |
| `BackupManager` v1 неполный | Восстановление ломает кредитки/переводы/цели | Выпустить v2 с полным набором; v1 при синхронизации не поддерживать |
| Часовые пояса | Операция «переезжает» на другой день | `occurred_on` как календарная дата + таймзона пользователя |
| Удаление счёта с ссылками | «Висячие» `favorite_tx`/`debt_repayments` | Серверная команда удаления с обязательным `reassign_to_account_id` |
| Main-thread SQLite | Подвисания при pull/аналитике | Sync и тяжёлые расчёты — в WorkManager/фоне; Room/DAO в перспективе |
| Pairing code | Подбор кода | TTL 10 минут, одноразовость, rate limit, хэш кода на сервере |
| Старый ноутбук как сервер | Простой/потеря данных | Docker restart policy, регулярный `pg_dump`, UPS/автозапуск, Tailscale для доступа |
| Рост объёма pull | Долгая синхронизация | Пагинация, индексы, `updated_at+id`, ограничение сущностей |
| Версии клиентов | Старый клиент ломает новые поля | Версионирование API, игнорирование неизвестных полей, миграции |

---

## 9. Рекомендуемая последовательность реализации

1. **Зафиксировать финансовые инварианты и тесты.** Добавить интеграционные тесты на `DB.addTransfer`, `addCreditCardRepayment`, `transferGoalMoney`, `repayDebt`, `updateTransaction`, `deleteTransaction`, `processDueRecurringTransactions` (сейчас тесты покрывают только модели).
2. **Шаг 1: каркас сервера.** Go + chi + pgx + PostgreSQL + Docker Compose, health/readiness, конфиг через env, миграции, README. Подробно — раздел 11.
3. **Зафиксировать OpenAPI-контракт.** Энумы, `amount_minor`, `occurred_on`, `target_type/target_id`, `operation_id`, формат ошибок, коды, LWW для метаданных.
4. **Реализовать auth и устройства.** Single-user, CLI-создание pairing code, `POST /auth/pair`, opaque device tokens (SHA-256), `/me`, `/auth/logout`, отзыв устройств.
5. **Реализовать полную серверную схему.** Все sync-сущности, `operations`, `balance_adjustments`, `pairing_codes`, `audit_log`, индексы, tombstones.
6. **Реализовать серверные команды с идемпотентностью.** `/transactions`, `/transfers`, `/credit-card-repayments`, `/goal-transfers`, `/debt-repayments`, `/accounts/{id}/adjustments`, `/void`; атомарные транзакции и тесты на параллельные запросы.
7. **Реализовать `sync/pull` и `sync/push`.** Курсор `(updated_at, id)`, tombstones, пагинация, батч-результаты, `requires_full_resync`.
8. **Реализовать серверную генерацию регулярных платежей.** Планировщик, UUIDv5 `operation_id`, уникальный индекс, таймзона пользователя.
9. **Мигрировать локальную схему Android.** UUID, sync-поля, `sync_outbox`, `sync_state`, `occurred_on`, `operation_id`, `op_group_id`, `target_type/target_id`, `balance_adjustments`, `goals.initial_saved`; backfill и тесты миграции.
10. **Ввести `FinanceService` и outbox.** Перевести записи из Activity на сервис; сделать `account.balance` read-only и добавить `BALANCE_ADJUSTMENT`; сохранить текущий UI и локальную логику.
11. **Внедрить `SyncWorker`/`SyncManager`.** Сначала pull-only (чтение), затем push; курсор, retry, автоматический LWW метаданных, откат отклонённых финансовых операций.
12. **Перевести денежные записи на командные эндпоинты.** Расход/доход, переводы, кредитки, цели, долги; сторно/reversal для изменений; `PATCH` только для `note`; обработать `409`/`422`.
13. **Подключить серверную генерацию регулярных платежей.** Отключить локальный `RecurringPaymentWorker` при доступном сервере; оставить резервный режим с UUIDv5.
14. **Обновить `BackupManager` до формата v2.** Полный набор сущностей, UUID, предупреждение о v1 и о восстановлении при включённой синхронизации.
15. **Сделать ПК-клиент в режиме чтения и локальной аналитики.** Auth + pull + списки + локальный расчёт; серверные аналитические эндпоинты не добавлять.
16. **Добавить запись в ПК-клиент.** Те же команды и `operation_id`, обработка `409`/`422`, LWW метаданных.
17. **Пилотная миграция существующих данных.** Импорт, сверка сумм и балансов, корректировки через `BALANCE_ADJUSTMENT`, исправление расхождений.
18. **Поэтапный rollout.** Feature flag, логирование, метрики синхронизации, резервное копирование PostgreSQL, откат при проблемах.

---

## 10. Краткие правила для разработчика

1. Деньги — только `*_minor` (копейки) в API; `double` — только локальный UI-слой.
2. Даты операций — `occurred_on` (`yyyy-MM-dd`), системные моменты — UTC RFC3339.
3. Любая денежная операция имеет `operation_id`; все строки одной операции — `op_group_id`.
4. Составные операции — только через команды, не через прямую запись `tx` + `balance`.
5. `account.balance`, `goals.saved_amount`, `debts.remaining_amount` — read-only для клиента.
6. Метаданные — автоматический LWW; финансовые операции — `409`/`422`, без ручного merge в MVP.
7. Удаление — soft delete (`deleted_at`), а не физическое удаление; tombstones — 180 дней.
8. Сервер и Android обязаны использовать одни и те же финансовые правила; тесты — общая спецификация.
9. `BackupManager` — не протокол синхронизации; backup v2 обязателен.
10. Любая миграция — с backup, идемпотентно, с тестами на старой схеме.
11. Любое изменение суммы/счёта/даты/категории/`spending_type` операции — только `/void` + новая операция; `PATCH` — только `note`.
12. Корректировка баланса — только `BALANCE_ADJUSTMENT`; прямое редактирование `balance` запрещено.
13. Регулярные платежи генерирует сервер; клиентский воркер — только офлайн-резерв с UUIDv5.
14. Модель — single-user + несколько устройств; валюта v1 — RUB.
15. Аналитика на ПК считается локально; серверные аналитические эндпоинты в MVP не добавляем.

---

## 11. Первый шаг реализации: каркас сервера

### 11.1. Рекомендуемый стек

**Go + chi + pgx + PostgreSQL + golang-migrate + Docker Compose.**

Обоснование для single-user локального сервера на старом Linux-ноутбуке:

- Go собирается в **один статический бинарник**: нет runtime, venv, node_modules и тяжёлых зависимостей.
- Низкое потребление RAM и быстрый старт; хорошо для ноутбука с 2–4 ГБ ОЗУ.
- `pgx` — нативный и стабильный драйвер PostgreSQL; `chi` — минимальный роутер; `golang-migrate` — простые SQL-миграции.
- Docker Compose даёт воспроизводимый запуск `postgres + api` и лёгкий перезапуск.
- Легко кросс-компилировать и позже перенести на другой сервер.

Почему не FastAPI/Node:

- FastAPI требует Python + venv + зависимости; Node — node_modules и runtime. Для старого ноутбука Go проще и стабильнее.
- Go не требует отдельного application-сервера: бинарник сам обслуживает HTTP.

### 11.2. Структура репозитория сервера

Сервер размещается в подкаталоге `server/` рядом с Android-проектом.

```
FinTrack/
├── app/                          # существующий Android-проект (не трогаем)
├── SYNC_DESIGN.md
└── server/
    ├── cmd/
    │   └── fintrack-server/
    │       ├── main.go           # точка входа: serve, migrate, version
    │       └── main_test.go
    ├── internal/
    │   ├── config/
    │   │   ├── config.go         # чтение env, валидация
    │   │   └── config_test.go
    │   ├── db/
    │   │   ├── db.go             # pgxpool, Ping, таймауты
    │   │   ├── migrate.go        # embedded migrations, запуск
    │   │   └── migrations/
    │   │       ├── 0001_init.up.sql
    │   │       └── 0001_init.down.sql
    │   ├── httpapi/
    │   │   ├── router.go         # chi, middleware, /healthz, /readyz
    │   │   ├── health.go
    │   │   ├── middleware.go     # request_id, logging, recovery
    │   │   ├── response.go
    │   │   ├── health_test.go
    │   │   └── router_test.go
    │   └── version/
    │       └── version.go        # версия/commit, ldflags
    ├── .env.example
    ├── .dockerignore
    ├── Dockerfile
    ├── docker-compose.yml
    ├── Makefile
    ├── go.mod
    ├── go.sum
    └── README.md
```

В первом шаге **нет** доменных пакетов (`accounts`, `transactions`, `sync`). Они появятся на следующих шагах, чтобы не раздувать каркас.

### 11.3. docker-compose

```yaml
services:
  db:
    image: postgres:16-alpine
    environment:
      POSTGRES_DB: fintrack
      POSTGRES_USER: fintrack
      POSTGRES_PASSWORD: ${POSTGRES_PASSWORD:?set POSTGRES_PASSWORD in .env}
    volumes:
      - fintrack_pgdata:/var/lib/postgresql/data
    ports:
      - "127.0.0.1:5432:5432"
    healthcheck:
      test: ["CMD-SHELL", "pg_isready -U fintrack -d fintrack"]
      interval: 5s
      timeout: 3s
      retries: 10
    restart: unless-stopped

  api:
    build:
      context: .
      dockerfile: Dockerfile
      args:
        VERSION: ${VERSION:-dev}
        COMMIT: ${COMMIT:-unknown}
    env_file: .env
    depends_on:
      db:
        condition: service_healthy
    ports:
      - "127.0.0.1:8080:8080"
    read_only: true
    tmpfs:
      - /tmp
    security_opt:
      - no-new-privileges:true
    restart: unless-stopped

volumes:
  fintrack_pgdata:
```

Особенности:

- Порты привязаны к `127.0.0.1`, чтобы сервер не был доступен из сети без VPN/reverse proxy.
- `postgres:16-alpine` — минимальный образ.
- `pgdata` в named volume; `docker compose down` не удаляет данные, `down -v` — удаляет.
- Для старого ноутбука можно добавить `mem_limit` (например, `api: 256m`, `db: 768m`), но сначала измерить реальное потребление.

### 11.4. Dockerfile (эскиз)

```dockerfile
FROM golang:1.23-alpine AS build
WORKDIR /src
COPY . .
ARG VERSION=dev
ARG COMMIT=unknown
RUN go mod tidy
RUN mkdir -p /out
RUN CGO_ENABLED=0 GOOS=linux go build \
    -trimpath \
    -ldflags "-s -w -X github.com/andrew/fintrack/server/internal/version.Version=${VERSION} -X github.com/andrew/fintrack/server/internal/version.Commit=${COMMIT}" \
    -o /out/fintrack-server ./cmd/fintrack-server

FROM scratch
COPY --from=build /out/fintrack-server /fintrack-server
USER 65532:65532
EXPOSE 8080
ENTRYPOINT ["/fintrack-server"]
```

### 11.5. Конфигурация через env

`.env.example`:

```dotenv
APP_ENV=development
HTTP_ADDR=:8080
LOG_LEVEL=info
AUTO_MIGRATE=true
PAIRING_TTL_MINUTES=10

POSTGRES_PASSWORD=change_me
DATABASE_URL=postgres://fintrack:change_me@db:5432/fintrack?sslmode=disable

DB_CONNECT_TIMEOUT=5s
DB_QUERY_TIMEOUT=3s
HTTP_READ_TIMEOUT=5s
HTTP_WRITE_TIMEOUT=10s
HTTP_IDLE_TIMEOUT=60s
SHUTDOWN_TIMEOUT=10s
```

При смене пароля обновите **оба** значения: `POSTGRES_PASSWORD` и пароль в `DATABASE_URL`.

Правила:

- Секреты не коммитим; `.env` в `.gitignore`.
- `DATABASE_URL` — единственный источник параметров подключения.
- `AUTO_MIGRATE=true` удобен для локального запуска; в будущем для production можно выключить и запускать миграции отдельной командой.
- `LOG_LEVEL` — `debug|info|warn|error`; логи структурированные (`slog`).

### 11.6. Что входит в шаг 1

1. Go-модуль `server/`, версия Go 1.23+.
2. HTTP-роутер `chi` с middleware: request ID, structured logging, recovery.
3. `GET /healthz` — liveness, не требует БД.
4. `GET /readyz` — readiness, выполняет `SELECT 1` и возвращает `503` при недоступной БД.
5. Подключение к PostgreSQL через `pgxpool`, ping при старте, таймауты.
6. SQL-миграции через `golang-migrate` + embedded FS; миграция `0001_init` создаёт инфраструктурную таблицу `app_meta` (не доменную сущность).
7. Автоматический запуск миграций при `AUTO_MIGRATE=true`.
8. `Dockerfile`, `docker-compose.yml`, `.env.example`, `.dockerignore`.
9. `README.md` с инструкцией запуска на Linux-ноутбуке.
10. `Makefile`: `up`, `down`, `logs`, `migrate`, `test`, `fmt`.
11. `go test ./...` — тест health-хендлера и конфига.
12. Graceful shutdown по SIGTERM/SIGINT.

### 11.7. Чего в шаге 1 НЕ будет

- Аутентификации, pairing code, пользователей и устройств.
- Доменных таблиц `accounts`, `transactions`, `goals`, `budgets`, `debts`, `recurring_transactions`, `favorite_transactions`.
- `sync/pull`, `sync/push`, outbox, tombstones.
- Бизнес-логики транзакций, балансов, кредиток, целей, долгов.
- Серверной генерации регулярных платежей.
- Серверной аналитики.
- Push-уведомлений.
- TLS/reverse proxy, VPN, CI/CD, автоматических бэкапов (это следующие шаги; в README — рекомендации).
- Любых изменений Android-кода.

### 11.8. Как поднять на старом Linux-ноутбуке

1. Установить Docker Engine и Compose plugin (официальная инструкция Docker для Debian/Ubuntu).
2. Проверить: `docker --version`, `docker compose version`.
3. Перейти в `server/`, скопировать `.env.example` в `.env`, задать надёжный `POSTGRES_PASSWORD` и `DATABASE_URL`.
4. Запустить: `docker compose up -d --build`.
5. Посмотреть логи: `docker compose logs -f api`.
6. Проверить health:
   ```bash
   curl -fsS http://127.0.0.1:8080/healthz
   curl -fsS http://127.0.0.1:8080/readyz
   ```
7. Проверить миграции:
   ```bash
   docker compose exec db psql -U fintrack -d fintrack -c '\dt'
   ```
8. Остановить: `docker compose down`; данные сохраняются.
9. Полностью удалить данные (осторожно): `docker compose down -v`.

Рекомендации для ноутбука:

- Автозапуск: `restart: unless-stopped` уже задан; включить Docker в автозагрузку.
- Доступ с других устройств — только через Tailscale/WireGuard или reverse proxy с TLS; не открывать `8080` в интернет.
- Регулярный бэкап: `pg_dump` по cron, хранить копии вне ноутбука.
- Следить за свободным местом на диске (Docker images + volume).

### 11.9. Критерии готовности шага 1

Шаг считается завершённым, если:

1. `cd server && cp .env.example .env && docker compose up -d --build` завершается без ошибок.
2. `docker compose ps` показывает `db` в состоянии `healthy`, `api` — `running`.
3. `curl http://127.0.0.1:8080/healthz` возвращает `200` и JSON с версией.
4. `curl http://127.0.0.1:8080/readyz` возвращает `200` и `database: ok`.
5. При остановленной БД `/readyz` возвращает `503`, а `/healthz` продолжает отвечать `200`.
6. `docker compose exec db psql -U fintrack -d fintrack -c '\dt'` показывает `app_meta` и `schema_migrations`.
7. Повторный `docker compose up -d` не применяет миграции повторно и не падает.
8. `docker compose restart` сохраняет данные (volume).
9. `go test ./...` проходит.
10. `docker compose config` не содержит ошибок.
11. В логах нет секретов, есть request ID и структурированные записи.
12. README позволяет человеку с нуля поднять сервер на Linux-ноутбуке.

После шага 1 следующий шаг — **OpenAPI-контракт + auth/pairing + минимальная схема `users/devices`**, затем доменные таблицы и команды.

## 12. Статус реализации (шаги 1–8d)

### Реализовано

- [x] **Шаг 1** — каркас сервера: Go/chi/pgx, PostgreSQL, Docker Compose, health/readiness, миграции, JSON-логи, graceful shutdown.
- [x] **Шаг 2** — auth: pairing codes через CLI, `POST /auth/pair`, `GET /me`, `POST /auth/logout`, opaque device tokens.
- [x] **Шаг 3** — счета: CRUD, soft delete, защита последнего счёта, `balance_adjustments`, `operation_id`.
- [x] **Шаг 4a** — простые операции `expense`/`income`, идемпотентность, soft delete, `void`/reversal.
- [x] **Шаг 4b** — `POST /transfers`, `POST /credit-card-repayments`, `op_group_id`, атомарные балансы.
- [x] **Шаг 5** — долги и погашения (`debts`, `debt_repayments`), `has_repayments`.
- [x] **Шаг 6** — цели (`goals`), `goal_initial`/`goal_deposit`/`goal_withdraw`, авто-статус.
- [x] **Шаг 7** — `budgets`, `recurring_tx`, `favorite_tx`, `user_classification_rules` (CRUD).
- [x] **Шаг 8a** — `GET /sync/pull`, курсор `(updated_at, id)`, tombstones, пагинация, 180-дневный resync, `device_sync_state`.
- [x] **Шаг 8b** — `POST /sync/push`: простые CRUD + составные операции через существующие сервисы, `sync_operations`, LWW, `stale_client_update`.
- [x] **Шаг 8c** — серверная генерация регулярных платежей: scheduler, anchor day, идемпотентный UUIDv5, `POST /admin/run-recurring`.
- [x] **Шаг 8d** — end-to-end тест «два устройства» и фиксация фактического контракта sync.

### Осталось

- [ ] **Android**: outbox на клиенте, `pull`/`push` вместо прямой записи в локальную БД, разрешение конфликтов, отказ от локальной генерации регулярных платежей.
- [ ] **ПК-клиент**: реализация на REST/JSON с теми же UUID, курсором и правилами; локальная аналитика из pull-данных.
- [ ] **Outbox/tombstones**: CLI `admin purge-tombstones --older-than=180d`, политика хранения.
- [ ] **Серверная аналитика**: эндпоинты не входят в MVP, аналитика на ПК локальная.
- [ ] **Push-уведомления**: не входят в MVP.
- [ ] **Multi-user/OAuth**, TLS/reverse proxy, CI/CD, автоматические бэкапы.

