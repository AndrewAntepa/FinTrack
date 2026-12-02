<p align="center">
  <img src="docs/images/banner.png" alt="FinTrack — self-hosted финансы с локальной ИИ-аналитикой" width="100%">
</p>

<p align="center">
  <img alt="Go" src="https://img.shields.io/badge/Go-1.23+-00ADD8?logo=go&logoColor=white">
  <img alt="Java" src="https://img.shields.io/badge/Java-11%20%2F%2021-ED8B00?logo=openjdk&logoColor=white">
  <img alt="Android" src="https://img.shields.io/badge/Android-8.0+-3DDC84?logo=android&logoColor=white">
  <img alt="PostgreSQL" src="https://img.shields.io/badge/PostgreSQL-16-4169E1?logo=postgresql&logoColor=white">
  <img alt="JavaFX" src="https://img.shields.io/badge/JavaFX-21-5C8DBC">
  <img alt="Self-hosted" src="https://img.shields.io/badge/Self--hosted-yes-566935">
  <img alt="Local AI" src="https://img.shields.io/badge/AI-Ollama-D8E8B8?labelColor=435427">
</p>

<p align="center">
  <a href="https://github.com/AndrewAntepa/FinTrack/actions/workflows/ci.yml">
    <img alt="CI" src="https://github.com/AndrewAntepa/FinTrack/actions/workflows/ci.yml/badge.svg">
  </a>
</p>

# FinTrack

**FinTrack** — self-hosted система учёта личных финансов: Android-приложение,
REST-сервер на Go + PostgreSQL, настольный клиент на JavaFX и локальный
ИИ-аналитик на Ollama.

Никаких подписок и сторонних облаков: счета, операции, категории, бюджеты,
цели и долги хранятся на **вашем** сервере. Телефон продолжает работать
офлайн и синхронизируется, когда появляется сеть.

---

## О проекте

Идея FinTrack — полный контроль над финансовыми данными без компромиссов:

- **Ваши данные — только ваши.** Сервер разворачивается на домашнем Linux,
  ноутбуке, мини-ПК или VPS. База PostgreSQL и бэкапы не уходят третьим лицам.
- **Offline-first.** Android ведёт локальную SQLite-базу и очередь `outbox`.
  Операции можно создавать без интернета — они доедут до сервера позже.
- **Несколько устройств.** Телефон и ПК работают с одним пользователем и
  синхронизируются через собственный API с идемпотентными `operation_id`.
- **Локальный ИИ.** Ollama и модель `gemma3:1b` разбирают уже посчитанные
  сервером цифры. Данные не отправляются в OpenAI и другие облака.
- **Честная аналитика.** Покупка с кредитной карты не считается расходом —
  расходом становится погашение. Переводы между своими счетами и пополнение
  целей не раздувают статистику.

---

## Возможности

### Счета и переводы
- Обычные счета, карты, наличные, накопительные счета и кредитные карты.
- Для кредитки хранится **положительный долг**, лимит, доступный остаток и
  утилизация.
- Переводы между счетами отображаются одной строкой **«Счёт А → Счёт Б»**.
- Погашение кредитной карты — отдельная финансовая операция с корректным
  влиянием на балансы и аналитику.

### Категории под себя
- Редактор категорий расходов и доходов в стиле Olive 4.0.
- Переименование, удаление, выбор emoji-иконки и цвета из пресетов.
- Базовые категории засеиваются один раз; удалённые не «воскресают».
- Категории синхронизируются между Android, сервером и ПК.
- Старые операции с удалённой категорией продолжают корректно отображаться.

### Offline-first синхронизация
- Локальная очередь `sync_outbox` для всех изменений.
- Push → pull через `/api/v1/sync/push` и `/api/v1/sync/pull`.
- UUID сущностей, ревизии, soft-delete и tombstones.
- Детерминированные `operation_id` для составных операций — повторная
  отправка не создаёт дублей.
- Экран статуса: очередь, ошибки доставки, `retry_count`, ручная
  синхронизация и безопасная очистка outbox.

### Локальный ИИ-анализ
- Ollama + `gemma3:1b` запускаются рядом с сервером.
- Go считает снимок финансов: доходы, расходы, категории, MoM, бюджеты,
  цели, долги, прогноз и аномалии.
- Модель получает только компактный JSON с суммами в рублях и готовые
  выводы, а не сырые персональные данные.
- Если модель недоступна, возвращается детерминированный fallback —
  интерфейс не остаётся пустым.

### Планирование и аналитика
- Регулярные платежи с серверным планировщиком и офлайн-резервом.
- Шаблоны операций (избранное).
- Месячные бюджеты по категориям и пороги предупреждений.
- Аналитика по категориям, трендам и «куда уходят деньги».
- Цели накоплений с приоритетами и распределением свободных средств.
- Учёт долгов «мне должны / я должен» и история погашений.

### Резервное копирование
- Ночной `pg_dump` через `server/scripts/backup.sh`.
- Локальное хранение с ротацией.
- Автоматическая выгрузка в облако через `rclone` (Яндекс Диск, Google Drive)
  и/или на примонтированный USB/NAS.
- Понятные коды возврата: локальный бэкап сохраняется даже при сбое внешней
  копии.

---

## Интерфейс

<p align="center">
  <img src="docs/images/ui-preview.png" alt="Интерфейс FinTrack: обзор счетов, операции, ИИ-анализ и редактор категорий" width="100%">
</p>

Обзор, календарь и операции, цели, бюджеты, регулярные платежи, долги,
аналитика, ИИ-анализ, редактор категорий и экран статуса синхронизации —
всё в единой палитре **Olive 4.0** с поддержкой светлой, тёмной и системной
темы, а также схем Blue / Purple.

---

## Архитектура

<p align="center">
  <img src="docs/images/architecture.png" alt="Архитектура FinTrack: Android и JavaFX, HTTPS/Tailscale, Go API, PostgreSQL, Ollama и бэкапы" width="100%">
</p>

```text
Android (offline-first, SQLite + outbox) ─┐
                                          ├─ HTTPS / Tailscale ─ Go REST API ─ PostgreSQL
Windows Desktop (JavaFX, online) ─────────┘                         ├─ Ollama (gemma3:1b)
                                                                    └─ pg_dump + rclone/USB
```

- **Android** — Java, SQLite, WorkManager, Retrofit/OkHttp.
- **Сервер** — Go, chi, pgx, PostgreSQL 16, Docker Compose.
- **ПК** — Java 21, JavaFX 21, Retrofit/OkHttp, jpackage.
- **Сеть** — HTTPS через Tailscale (`*.ts.net`), опционально Tailscale Funnel.
- **ИИ** — локальный Ollama, без облачных API.

---

## Технологический стек

| Компонент | Технологии | Назначение |
|---|---|---|
| `server/` | Go 1.23+, chi, pgx, PostgreSQL 16 | REST API, sync pull/push, scheduler, ИИ-прокси |
| `app/` | Java 11, Android SDK 35, SQLite, WorkManager, Retrofit | Offline-first Android-клиент |
| `pc/` | Java 21, JavaFX 21, Retrofit, jpackage | Настольный клиент для Windows/Linux |
| Инфраструктура | Docker Compose, systemd, Tailscale, rclone | Развёртывание, HTTPS, бэкапы |
| ИИ | Ollama, `gemma3:1b` | Локальный анализ расходов |

---

## Структура репозитория

```text
FinTrack/
├── app/                      # Android-клиент (Java, SQLite, outbox)
│   └── src/main/java/com/andrew/fintrack/
│       ├── v4/               # Olive 4.0 UI, фрагменты, экраны, темы
│       ├── sync/             # SyncRepository, SyncWorker, SyncState
│       ├── network/          # Retrofit/OkHttp, DTO
│       └── DB.java           # SQLite-схема, миграции, финансовая логика
├── server/                   # Go REST API + PostgreSQL
│   ├── cmd/fintrack-server/  # Точка входа
│   ├── internal/             # auth, accounts, transactions, sync, ai, ...
│   ├── internal/db/migrations/
│   ├── scripts/              # backup.sh, restore.sh, cron
│   └── deploy/               # systemd, Tailscale serve
├── pc/                       # JavaFX-клиент (Java 21)
├── docs/images/              # Баннер, архитектура, UI-превью
├── DEPLOY.md                 # Развёртывание сервера, HTTPS, troubleshooting
├── BACKUP.md                 # Бэкапы PostgreSQL и внешние копии
├── SYNC_DESIGN.md            # Контракт синхронизации
└── DESIGN_MIGRATION_PLAN.md  # План миграции на Olive 4.0
```

---

## Быстрый старт

### 1. Сервер

```bash
cd server
cp .env.example .env
# Отредактируйте .env: POSTGRES_PASSWORD и DATABASE_URL должны совпадать

docker compose -f docker-compose.yml -f docker-compose.offline.yml up -d --build
curl -fsS http://127.0.0.1:18080/healthz
curl -fsS http://127.0.0.1:18080/readyz
```

API слушает только `127.0.0.1:18080`. Наружу его публикует Tailscale:

```bash
sudo tailscale serve --bg http://127.0.0.1:18080
tailscale serve status
curl -fsS https://<your-machine>.ts.net/healthz
```

Pairing-код создаётся только CLI:

```bash
docker compose exec api /fintrack-server admin create-pairing-code
```

Подробнее: [DEPLOY.md](DEPLOY.md).

### 2. Android

```bash
# из корня репозитория
./gradlew assembleDebug          # Linux / macOS
.\gradlew.bat assembleDebug      # Windows

adb install -r app/build/outputs/apk/debug/app-debug.apk
```

Тесты: `./gradlew testDebugUnitTest` (Windows: `.\gradlew.bat testDebugUnitTest`).

### 3. ПК-клиент

```bash
cd pc
./gradlew test
./gradlew run
./gradlew jpackageMsi            # Windows .msi с встроенной JRE
```

### 4. Бэкапы

```bash
cd server
mkdir -p ~/fintrack-backups
./scripts/backup.sh
```

Для внешней копии задайте в `server/.env`:

```bash
RCLONE_REMOTE=yadisk:FinTrack/backups
# и/или
EXTERNAL_BACKUP_DIR=/mnt/usb/fintrack-backups
EXTERNAL_RETENTION_DAYS=30
```

Подробнее: [BACKUP.md](BACKUP.md).

---

## Безопасность

- **Bearer-токены устройств** генерируются криптостойко и хранятся на сервере
  только как SHA-256.
- **Одноразовые pairing-коды** создаются только CLI, живут 10 минут и
  защищены rate limiting: 5 попыток за 5 минут на IP, ответ `429` с
  `Retry-After`.
- **HTTPS обязателен.** Android `network_security_config.xml` запрещает
  cleartext для всех хостов; `https://*.ts.net` доверяется через системный
  store.
- **Секреты не в репозитории.** `.env`, `local.properties`, ключи подписи,
  дампы БД, APK/MSI и `server/prebuilt/` исключены через `.gitignore`.
- **ИИ без облака.** Ollama работает локально; наружу уходят только запросы
  между вашими устройствами и вашим сервером.
- **Бэкапы шифруются на вашей стороне** при передаче в облако (`rclone`
  remote, `age`/`gpg` при необходимости).
- **Статус аудита:** FinTrack — self-hosted решение для личного учёта. Проект
  не проходил внешний сертифицированный финтех-аудит; используйте его на свой
  риск, проверяйте резервные копии и обновления.

---

## Документация

| Документ | О чём |
|---|---|
| [DEPLOY.md](DEPLOY.md) | Развёртывание с нуля, Docker Compose, systemd, Tailscale, HTTPS/Funnel, troubleshooting |
| [BACKUP.md](BACKUP.md) | `pg_dump`, cron, восстановление, внешние копии через rclone/USB |
| [SYNC_DESIGN.md](SYNC_DESIGN.md) | Контракт pull/push, `operation_id`, конфликты, tombstones |
| [DESIGN_MIGRATION_PLAN.md](DESIGN_MIGRATION_PLAN.md) | Дизайн-система Olive 4.0 |

---

## Статус проекта

### Реализовано

- **Android:** Olive 4.0, offline-first SQLite + `outbox`, push/pull синхронизация,
  статус доставки и очистка очереди, редактор категорий, склейка переводов
  «Счёт А → Счёт Б», ИИ-анализ расходов, бюджеты, цели, долги, регулярные платежи.
- **Сервер:** REST API на Go, PostgreSQL, все CRUD-эндпоинты, sync pull/push,
  серверный scheduler регулярных платежей, категории, rate limiting pairing,
  локальный ИИ на Ollama с детерминированным fallback.
- **ПК:** JavaFX-клиент в стиле Olive 4.0, REST-протокол, персонализированные
  категории с сервера, HTTPS, `.msi`-установщик со встроенной JRE.
- **Инфраструктура:** Docker Compose, systemd, Tailscale/HTTPS, бэкапы
  PostgreSQL с выгрузкой в облако/USB, GitHub Actions CI.

### В планах

- Расширенная аналитика на ПК и сервере: произвольные периоды, тренды и
  сравнительные отчёты по категориям.
- Автоматический end-to-end прогон с PostgreSQL в CI (сейчас интеграционные
  тесты запускаются при наличии `TEST_DATABASE_URL`).
- Мультивалютность и push-уведомления.

Проект развивается как personal self-hosted решение. Если вам близок подход
«мои финансы — на моём сервере», issues и идеи приветствуются.
