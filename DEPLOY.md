# DEPLOY — развёртывание сервера FinTrack

Инструкция для чистого Linux-сервера (Ubuntu/Debian). Сервер — Go + PostgreSQL,
API слушает `8080` внутри контейнера. В конфигурации `docker-compose.offline.yml`
он публикуется на `127.0.0.1:18080` (доступ извне — только через `tailscale serve`),
PostgreSQL — на `127.0.0.1:5433`.

## 1. Установка Docker и Docker Compose

```bash
sudo apt update
sudo apt install -y ca-certificates curl gnupg

sudo install -m 0755 -d /etc/apt/keyrings
curl -fsSL https://download.docker.com/linux/ubuntu/gpg \
  | sudo gpg --dearmor -o /etc/apt/keyrings/docker.gpg
sudo chmod a+r /etc/apt/keyrings/docker.gpg

echo "deb [arch=$(dpkg --print-architecture) signed-by=/etc/apt/keyrings/docker.gpg] \
https://download.docker.com/linux/ubuntu $(. /etc/os-release && echo "$VERSION_CODENAME") stable" \
  | sudo tee /etc/apt/sources.list.d/docker.list > /dev/null

sudo apt update
sudo apt install -y docker-ce docker-ce-cli containerd.io \
  docker-buildx-plugin docker-compose-plugin

sudo systemctl enable --now docker
sudo usermod -aG docker "$USER"
# перелогиньтесь, чтобы применилась группа docker
```

Для Debian замените `ubuntu` на `debian` в URL репозитория. Проверка:

```bash
docker --version
docker compose version
```

## 2. Копирование server/ на Linux

Вариант А — с рабочей машины (Windows PowerShell):

```powershell
ssh user@192.168.1.50 "mkdir -p ~/fintrack"
scp -r server user@192.168.1.50:~/fintrack/
```

Вариант Б — через git (если репозиторий доступен):

```bash
git clone <repo-url> ~/fintrack
```

Далее:

```bash
cd ~/fintrack/server
ls
# Dockerfile  Dockerfile.prebuilt  docker-compose.yml  docker-compose.offline.yml
# prebuilt/fintrack-server-linux  internal/db/migrations ...
```

`prebuilt/fintrack-server-linux` — собранный Linux amd64 бинарник. Для ARM
(например, Raspberry Pi) пересоберите его с `GOARCH=arm64` (см. раздел 10).

## 3. Настройка .env

```bash
cp .env.example .env
nano .env
```

Минимально измените пароль и `DATABASE_URL` (пароль должен совпадать):

```dotenv
APP_ENV=production
HTTP_ADDR=:8080
LOG_LEVEL=info
AUTO_MIGRATE=true
PAIRING_TTL_MINUTES=10
ENABLE_RECURRING_SCHEDULER=true
RECURRING_TICKER_MINUTES=5

POSTGRES_PASSWORD=replace_with_strong_password
DATABASE_URL=postgres://fintrack:replace_with_strong_password@db:5432/fintrack?sslmode=disable
```

- `AUTO_MIGRATE=true` — миграции применяются автоматически при старте.
- `ENABLE_RECURRING_SCHEDULER=true` — серверный scheduler регулярных платежей
  (основной генератор; Android worker — только offline fallback).
- Если пароль содержит спецсимволы, URL-encode их в `DATABASE_URL`.

## 4. Запуск

```bash
docker compose -f docker-compose.yml -f docker-compose.offline.yml up -d --build
docker compose -f docker-compose.yml -f docker-compose.offline.yml ps
```

Ожидаемо: `db` — healthy, `api` — Up.

Варианты:

- `docker compose up -d --build` — канонический `Dockerfile`: собирает сервер
  из исходников (нужен доступ к `golang:1.23-alpine`), API на `127.0.0.1:8080`.
- `-f docker-compose.yml -f docker-compose.offline.yml` — `Dockerfile.prebuilt`:
  берёт готовый бинарник, API на `127.0.0.1:18080` (loopback; наружу — только
  через `tailscale serve`, раздел 9), PostgreSQL на `127.0.0.1:5433`.

## 5. Проверка

```bash
curl -fsS http://127.0.0.1:18080/healthz
curl -fsS http://127.0.0.1:18080/readyz
```

`/healthz` — процесс жив; `/readyz` — доступна БД. Если `/readyz` возвращает
503, смотрите логи и состояние `db`.

Миграции (при `AUTO_MIGRATE=true`) выполняются при старте API:

```bash
docker compose -f docker-compose.yml -f docker-compose.offline.yml logs api | grep -i migrat
docker compose -f docker-compose.yml -f docker-compose.offline.yml \
  exec db psql -U fintrack -d fintrack -c '\dt'
```

## 6. Создание pairing code

Коды создаются только через CLI (HTTP-эндпоинта нет), TTL 10 минут,
одноразовые:

```bash
docker compose -f docker-compose.yml -f docker-compose.offline.yml \
  exec api /fintrack-server admin create-pairing-code \
  --device-name="Pixel 8" --platform=android
```

Для ПК: `--platform=pc`. Вывод:

```text
code: ABCD2345
expires_at: 2026-11-24T10:10:00Z
```

Введите код в Android-приложении или ПК-клиенте вместе с адресом
`https://<your-machine>.ts.net/api/v1/` (после настройки HTTPS в
`tailscale serve`, раздел 9). Fallback на время миграции —
`http://100.64.0.10:18080/api/v1/`.

## 7. Tailscale

```bash
curl -fsSL https://tailscale.com/install.sh | sh
sudo tailscale up
tailscale status
tailscale ip -4          # например, 100.64.0.10
```

Установите Tailscale на телефон (Google Play) и ПК (tailscale.com/download),
войдите в тот же аккаунт. IP-адрес из `tailscale ip -4` понадобится для base URL
после настройки `tailscale serve` (раздел 9).

## 8. Автозапуск сервера (systemd)

Юнит и установщик лежат в `server/deploy/`:

```bash
cd ~/fintrack/server
chmod +x deploy/install-systemd.sh
./deploy/install-systemd.sh
```

Скрипт:

1. проверяет, что вы запущены не от root, у пользователя есть доступ к Docker,
   и в `server/` есть `.env`;
2. подставляет фактический путь `~/fintrack/server` и пользователя/группу в
   `fintrack.service`;
3. ставит юнит в `/etc/systemd/system/`, делает `daemon-reload`, `enable`,
   `restart`;
4. печатает статус.

Проверка и управление:

```bash
systemctl status fintrack
sudo systemctl stop fintrack
sudo systemctl start fintrack
sudo systemctl restart fintrack
sudo journalctl -u fintrack -f
```

Юнит — `Type=oneshot` + `RemainAfterExit=yes`: `docker compose up -d` выполняется
при загрузке и при `start`, `ExecStop` делает `down`. Том PostgreSQL при этом
сохраняется. Пользователь в юните должен быть членом группы `docker`.

## 9. Доступ только через Tailscale (tailscale serve)

После изменения `docker-compose.offline.yml` API слушает только
`127.0.0.1:18080`; локальная сеть к нему доступа не имеет. Для tailnet
используется TCP-форвардер Tailscale, который сохраняет текущий base URL
клиентов `http://100.64.0.10:18080/api/v1/`.

```bash
cd ~/fintrack/server
chmod +x deploy/install-tailscale-serve.sh
./deploy/install-tailscale-serve.sh
```

Скрипт проверяет `tailscale`/`tailscale status`, наличие IPv4 и выполняет:

```bash
sudo tailscale serve --bg --yes --tcp=18080 tcp://127.0.0.1:18080
```

Проверка:

```bash
tailscale serve status
curl -fsS http://100.64.0.10:18080/healthz
```

С телефона/ПК в tailnet должен открываться `http://100.64.0.10:18080/healthz`.
С устройства в локальной сети этот адрес работать не должен — это ожидаемо.

> **Важно:** `sudo tailscale serve --bg 18080` (без `--tcp`) поднимает
> HTTPS-реверс-прокси на порту **443** и публикует сервис как
> `https://<your-machine>.ts.net/`. Это другой режим: порт 18080 при этом не
> открывается, а base URL клиентов нужно менять на HTTPS-имя. Для доступа по
> `http://100.64.0.10:18080` используйте `--tcp`, как в скрипте.

### Переход на HTTPS (рекомендуется)

HTTPS-режим `tailscale serve` избавляет от cleartext HTTP: сертификат
выпускается для имени `*.ts.net`, а Android/ПК доверяют ему через системный
trust store. TCP-форвардер на 18080 можно оставить как fallback на время
миграции.

1. В [админ-панели Tailscale](https://login.tailscale.com/admin/dns) включите
   **MagicDNS** и **HTTPS Certificates** (DNS → Enable HTTPS). Дождитесь, пока
   для tailnet выпустится сертификат.

2. На Linux-ноутбуке сбросьте старый TCP-проброс и включите HTTPS-прокси:

   ```bash
   sudo tailscale serve reset
   sudo tailscale serve --bg http://127.0.0.1:18080
   ```

   `--bg` оставляет сервис работать после выхода из SSH. Прокси слушает 443 и
   публикует `https://<your-machine>.ts.net/` → `127.0.0.1:18080`.

3. Проверьте статус и доступность (имя машины и tailnet подставьте свои):

   ```bash
   tailscale serve status
   curl -fsS https://<your-machine>.ts.net/healthz
   ```

   В `tailscale serve status` должен быть mapping `https://<your-machine>.ts.net`
   → `http://127.0.0.1:18080`. Если `curl` возвращает ошибку сертификата,
   подождите несколько минут после включения HTTPS Certificates и проверьте,
   что MagicDNS включён.

4. Обновите адрес сервера на клиентах:

   - **Android:** «Ещё» → «Синхронизация» → «Настройки сервера» → укажите
     `https://<your-machine>.ts.net/api/v1/`.
   - **ПК:** экран подключения или `~/.fintrack/config.json` (поле `base_url`):
     `"base_url": "https://<your-machine>.ts.net/api/v1/"`.
   - После смены адреса выполните pairing заново, если токен был выпущен для
     старого сервера.

> Android `network_security_config.xml` разрешает только HTTPS: cleartext
> отключён для всех хостов, а `https://*.ts.net` работает через системные
> сертификаты без дополнительных настроек.

### Публикация в интернет через Tailscale Funnel (опционально)

Funnel открывает сервис в публичном интернете — Tailscale-клиент на телефоне
или ПК не нужен, достаточно браузера/приложения с HTTPS. Требуются включённые
MagicDNS и HTTPS Certificates (см. выше), а также разрешение Funnel для узла в
ACL tailnet.

```bash
# опубликовать локальный 18080 как https://<your-machine>.ts.net
sudo tailscale funnel --bg 18080

tailscale funnel status
curl -fsS https://<your-machine>.ts.net/healthz
```

После этого в Android/ПК указывайте
`https://<your-machine>.ts.net/api/v1/` — адрес работает из любой сети,
не только внутри tailnet. HTTP-fallback-адреса из Android при этом не нужны.

> **Безопасность:** Funnel публикует API в интернет. `POST /api/v1/auth/pair`
> ограничен 5 попытками за 5 минут на IP (ответ `429 rate_limited` с
> `Retry-After`), pairing-коды создаются только CLI и живут 10 минут. Не
> публикуйте PostgreSQL и не открывайте 18080 напрямую. Отключить Funnel:

```bash
sudo tailscale funnel reset
```

Отключить публикацию:

```bash
# TCP-fallback
sudo tailscale serve --tcp=18080 off
# в старых версиях Tailscale (до 1.52): sudo tailscale serve --bg=false 18080

# HTTPS-режим (443) — сбрасывает все serve-правила
sudo tailscale serve reset
```

Если включён UFW, разрешите порт только на Tailscale-интерфейсе:

```bash
sudo ufw allow in on tailscale0 to any port 18080 proto tcp
```

Доступ внутри tailnet дополнительно ограничивается ACL в админке Tailscale.

## 10. Обновление сервера

После изменений в `server/` пересоберите Linux-бинарник и замените его на
сервере. На машине разработки (из каталога `server/`):

```bash
CGO_ENABLED=0 GOOS=linux GOARCH=amd64 go build -trimpath \
  -o prebuilt/fintrack-server-linux ./cmd/fintrack-server
```

Для ARM-сервера: `GOARCH=arm64`.

Копирование и перезапуск:

```bash
scp prebuilt/fintrack-server-linux user@192.168.1.50:~/fintrack/server/prebuilt/
ssh user@192.168.1.50
cd ~/fintrack/server
docker compose -f docker-compose.yml -f docker-compose.offline.yml up -d --build
curl -fsS http://127.0.0.1:18080/readyz
```

Миграции применятся автоматически. Канонический вариант без prebuilt:
скопируйте исходники (`git pull` / `scp -r server/`), затем
`docker compose up -d --build`.

Systemd-юнит использует `docker compose up -d` без `--build`, поэтому после
замены `prebuilt/fintrack-server-linux` обязательно выполните
`docker compose -f docker-compose.yml -f docker-compose.offline.yml up -d --build`
(или `docker compose ... build`). Юнит остаётся активным; при необходимости
перезапустите его: `sudo systemctl restart fintrack`.

## 11. Решение проблем

### Контейнер `api` в состоянии Restarting

```bash
docker compose -f docker-compose.yml -f docker-compose.offline.yml logs --tail=100 api
```

Ищите `migration failed`, `configuration error`, `panic`, `connection refused`.
Частые причины:

- нет `.env` или в нём не задан `DATABASE_URL`;
- пароль в `DATABASE_URL` не совпадает с `POSTGRES_PASSWORD`;
- `db` ещё не healthy — подождите и проверьте `docker compose ps`.

### Порт занят

```bash
sudo ss -ltnp | grep -E '18080|5433'
```

Измените маппинг в `docker-compose.offline.yml` (например,
`"127.0.0.1:18081:8080"`) и перезапустите compose; обновите base URL в клиентах
и команду `tailscale serve`, если меняете внешний порт.

### `readyz` возвращает 503

```bash
docker compose -f docker-compose.yml -f docker-compose.offline.yml ps
docker compose -f docker-compose.yml -f docker-compose.offline.yml logs db
docker compose -f docker-compose.yml -f docker-compose.offline.yml \
  exec db pg_isready -U fintrack -d fintrack
```

### Сменили POSTGRES_PASSWORD, но вход не работает

Пароль существующего volume не меняется автоматически. Войдите в БД и
выполните `ALTER USER fintrack WITH PASSWORD '...';` либо (только для тестовой
среды) удалите volume `fintrack_pgdata` — это уничтожит данные.

### Pairing не проходит

- Код живёт 10 минут и одноразовый — создайте новый.
- Проверьте, что с телефона открывается `http://100.64.0.10:18080/healthz`
  (после настройки `tailscale serve`, раздел 9).
- `tailscale status` на сервере и телефоне — оба устройства Online.
- `tailscale serve status` — mapping `tcp/18080 -> 127.0.0.1:18080` активен.
- Base URL в приложении оканчивается на `/api/v1/`.
- Если включён файрвол, порт `18080` должен быть доступен на `tailscale0`.
- `invalid_pairing_code` — код истёк, уже использован или введён с ошибкой.

### systemd-сервис не стартует

```bash
systemctl status fintrack
sudo journalctl -u fintrack --no-pager -n 100
docker compose -f docker-compose.yml -f docker-compose.offline.yml ps
```

Проверьте: `.env` существует, путь в `WorkingDirectory` правильный, пользователь
из `User=` состоит в группе `docker`, Docker запущен. После правки юнита:
`sudo systemctl daemon-reload && sudo systemctl restart fintrack`.

### tailscale serve не работает

```bash
tailscale status
tailscale serve status
curl -fsS http://127.0.0.1:18080/healthz
```

Убедитесь, что клиент Tailscale обновлён, устройство залогинено
(`tailscale ip -4` не пустой), сервис слушает `127.0.0.1:18080`, а ACL tailnet
разрешает доступ.

- **TCP-fallback:** в `tailscale serve status` должен быть mapping
  `tcp/18080 -> 127.0.0.1:18080`; проверка — `curl -fsS http://100.64.0.10:18080/healthz`.
- **HTTPS-режим:** mapping `https://<your-machine>.ts.net -> http://127.0.0.1:18080`;
  проверка — `curl -fsS https://<your-machine>.ts.net/healthz`. Если сертификат
  не выпускается, включите MagicDNS и HTTPS Certificates в админ-панели
  (раздел 9) и повторите `sudo tailscale serve reset` +
  `sudo tailscale serve --bg http://127.0.0.1:18080`.

### После обновления работает старая версия

`prebuilt`-бинарник попадает в образ только при сборке. Выполните
`docker compose -f docker-compose.yml -f docker-compose.offline.yml up -d --build`
и проверьте `docker compose ps` / логи API.

### Контейнер `api` работает без shell

Финальный образ — `scratch` с бинарником `/fintrack-server`. Используйте
`docker compose exec api /fintrack-server admin ...`; `sh`/`bash` внутри нет.

## 12. Полезные команды

```bash
# статус и логи
docker compose -f docker-compose.yml -f docker-compose.offline.yml ps
docker compose -f docker-compose.yml -f docker-compose.offline.yml logs -f api
sudo systemctl status fintrack
sudo journalctl -u fintrack -f

# Tailscale Serve
tailscale serve status
sudo tailscale serve --tcp=18080 off

# PostgreSQL
docker compose -f docker-compose.yml -f docker-compose.offline.yml \
  exec db psql -U fintrack -d fintrack

# ручной запуск регулярных платежей (нужен bearer-токен устройства)
curl -fsS -X POST http://127.0.0.1:18080/api/v1/admin/run-recurring \
  -H "Authorization: Bearer <token>"

# остановка (данные сохраняются в volume)
docker compose -f docker-compose.yml -f docker-compose.offline.yml down
```

## 13. Установка ПК-клиента

Установщики собираются из `pc/` (см. `pc/README.md`). Готовый пакет уже
содержит Java Runtime — отдельно ставить JDK на клиентский ПК не нужно.

### Windows

1. Соберите MSI на Windows-машине с WiX 3.11.2:
   `cd pc && .\gradlew.bat jpackageMsi`.
2. Скопируйте `pc\build\jpackage\FinTrack-1.0.0.msi` на клиентский ПК.
3. Запустите MSI, выберите каталог установки и завершите мастер.
4. Запустите **FinTrack** из меню «Пуск» или с рабочего стола.

При первом запуске укажите адрес сервера
`https://<your-machine>.ts.net/api/v1/` (HTTPS через `tailscale serve`,
раздел 9) и pairing-код (раздел 6). Fallback — `http://100.64.0.10:18080/api/v1/`.

Удаление — «Параметры → Приложения → FinTrack → Удалить».

### Linux (опционально)

```bash
# на машине сборки
cd pc
./gradlew jpackageDeb

# на клиентском ПК
sudo dpkg -i fintrack_1.0.0_amd64.deb
sudo apt -f install          # если не хватает системных зависимостей
```

После установки приложение доступно в меню приложений (Utility) и командой
`fintrack`. Конфигурация хранится в `~/.fintrack/config.json`.
