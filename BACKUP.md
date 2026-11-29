# BACKUP — резервное копирование PostgreSQL

## Зачем

Все данные FinTrack (счета, операции, бюджеты, цели, долги, регулярные платежи)
хранятся в PostgreSQL в Docker-томе `fintrack_pgdata` на Linux-ноутбуке.
Если ноутбук сломается, потеряется диск или том будет повреждён, данные
пропадут. Регулярные `pg_dump`-бэкапы позволяют восстановиться после:

- поломки/кражи ноутбука;
- случайного удаления данных или ошибки в приложении;
- неудачной миграции или обновления сервера.

Бэкапы должны лежать **не только на том же ноутбуке**: `backup.sh` умеет
автоматически копировать их в облако (`rclone`) или на USB/NAS (см. раздел
«Внешние копии (облако через rclone и USB-накопитель)»).

## Файлы

```
server/scripts/backup.sh            создаёт дамп и чистит старые
server/scripts/restore.sh           восстанавливает дамп (перезаписывает БД)
server/scripts/backup-cron.example  пример строки crontab
```

Скрипты рассчитаны на Linux (bash). Они используют
`docker compose -f docker-compose.yml -f docker-compose.offline.yml`, поэтому
пароль берётся из `.env`; в скриптах и логах паролей нет.

## Настройка

Скопируйте актуальный `server/` на Linux (если ещё не сделали) и выполните:

```bash
cd ~/fintrack/server
chmod +x scripts/backup.sh scripts/restore.sh
mkdir -p ~/fintrack-backups

# проверка вручную
./scripts/backup.sh
ls -lh ~/fintrack-backups/
```

Ожидаемый лог:

```text
[2026-11-24 23:20:00] starting backup: /home/user/fintrack-backups/fintrack_20261124_232000.sql.gz
[2026-11-24 23:20:02] backup created: /home/user/fintrack-backups/fintrack_20261124_232000.sql.gz, size: 1.2M
```

Скрипт идемпотентен: каждый запуск создаёт новый файл с меткой времени, старые
файлы не перезаписываются. При ошибке `pg_dump` остаётся ненулевой код выхода,
а недописанный временный файл удаляется.

## Ежедневный запуск (cron)

```bash
mkdir -p ~/fintrack-backups      # каталог должен существовать до запуска cron
crontab -e
```

Вставьте строку из `server/scripts/backup-cron.example` (поправьте путь, если
домашний каталог другой):

```cron
0 3 * * * /home/user/fintrack/server/scripts/backup.sh >> /home/user/fintrack-backups/cron.log 2>&1
```

- Запуск ежедневно в **03:00** по локальному времени сервера.
- Хранение — **30 дней** (`RETENTION_DAYS=30` по умолчанию).
- Лог: `~/fintrack-backups/cron.log`.

Проверка:

```bash
crontab -l
tail -n 50 ~/fintrack-backups/cron.log
```

Изменить период хранения или каталог можно переменными окружения в cron-строке:

```cron
0 3 * * * BACKUP_DIR=/mnt/backups/fintrack RETENTION_DAYS=60 /home/user/fintrack/server/scripts/backup.sh >> /home/user/fintrack-backups/cron.log 2>&1
```

## Восстановление

> **Внимание:** восстановление полностью перезаписывает текущую базу данных.
> Все изменения, сделанные после выбранного бэкапа, будут потеряны.

```bash
cd ~/fintrack/server
./scripts/restore.sh ~/fintrack-backups/fintrack_20261124_030000.sql.gz
```

Скрипт:

1. проверяет существование файла и целостность gzip;
2. спрашивает `This will overwrite data in the database. Continue? (y/N)`;
3. останавливает контейнер `api`, чтобы не было параллельных записей;
4. очищает схему `public` и загружает дамп через `psql` с `ON_ERROR_STOP=1`;
5. запускает `api` обратно.

Для автоматизации (например, на тестовом стенде) можно отключить вопрос:

```bash
FORCE=1 ./scripts/restore.sh /path/to/fintrack_YYYYMMDD_HHMMSS.sql.gz
```

После восстановления проверьте:

```bash
curl -fsS http://127.0.0.1:18080/readyz
docker compose -f docker-compose.yml -f docker-compose.offline.yml logs --tail=50 api
```

При старте `api` с `AUTO_MIGRATE=true` недостающие миграции (если дамп старее
текущей версии сервера) применятся автоматически.

Рекомендуется периодически проверять восстановление на отдельном тестовом
сервере, а не только на рабочем.

## Внешние копии (облако через rclone и USB-накопитель)

Локальные бэкапы не спасут, если ноутбук украдут или сломается диск. Начиная с
текущей версии `backup.sh` умеет сам копировать свежий дамп в облако (`rclone`)
и/или на примонтированный USB-накопитель (или NAS). Локальный дамп создаётся
**всегда первым** и не удаляется, даже если внешняя копия не удалась.

Настройки читаются из `~/fintrack/server/.env` (только три ключа, без `source`
всего файла, поэтому спецсимволы в `DATABASE_URL` не ломают bash). Переменные,
экспортированные в окружение или cron-строку, имеют приоритет над `.env`:

```bash
# ~/fintrack/server/.env
RCLONE_REMOTE=yadisk:FinTrack/backups
# и/или
EXTERNAL_BACKUP_DIR=/mnt/usb/fintrack-backups
EXTERNAL_RETENTION_DAYS=30
```

Пустые значения отключают соответствующее направление. Локальное хранение
по-прежнему управляется `RETENTION_DAYS` (по умолчанию 30 дней), внешнее —
`EXTERNAL_RETENTION_DAYS` (по умолчанию 30 дней).

### Облако через rclone

Установка и первичная настройка на Linux-ноутбуке:

```bash
sudo apt update && sudo apt install -y rclone
rclone config
```

В интерактивном меню:

1. `n` — новый remote, имя например `yadisk` (для Яндекс Диска выберите тип
   `yandex`) или `gdrive` (Google Drive).
2. Пройдите авторизацию в браузере по ссылке, которую покажет `rclone`.
3. Проверьте доступ и создайте каталог:

```bash
rclone lsd yadisk:
rclone mkdir yadisk:FinTrack/backups
```

Пропишите в `~/fintrack/server/.env`:

```bash
RCLONE_REMOTE=yadisk:FinTrack/backups
# или
# RCLONE_REMOTE=gdrive:FinTrack/backups
EXTERNAL_RETENTION_DAYS=30
```

Ручная проверка:

```bash
cd ~/fintrack/server
./scripts/backup.sh
echo "exit code: $?"
rclone ls yadisk:FinTrack/backups
```

В логе появятся строки `copying backup to rclone remote` и
`cloud copy created`; старые облачные архивы удаляются командой
`rclone delete --min-age 30d`.

Восстановление из облака:

```bash
mkdir -p /tmp/fintrack-restore
rclone copy yadisk:FinTrack/backups/fintrack_20261124_030000.sql.gz /tmp/fintrack-restore/
cd ~/fintrack/server
./scripts/restore.sh /tmp/fintrack-restore/fintrack_20261124_030000.sql.gz
```

### USB-накопитель или NAS

Смонтируйте диск (пример для `/dev/sdb1`, подставьте свой из `lsblk -f`) и
подготовьте каталог:

```bash
lsblk -f
sudo mkdir -p /mnt/usb
sudo mount /dev/sdb1 /mnt/usb
sudo mkdir -p /mnt/usb/fintrack-backups
sudo chown "$USER":"$USER" /mnt/usb/fintrack-backups
chmod 700 /mnt/usb/fintrack-backups
```

Пропишите в `~/fintrack/server/.env`:

```bash
EXTERNAL_BACKUP_DIR=/mnt/usb/fintrack-backups
EXTERNAL_RETENTION_DAYS=30
```

Ручная проверка:

```bash
cd ~/fintrack/server
./scripts/backup.sh
echo "exit code: $?"
ls -lh /mnt/usb/fintrack-backups/
```

Для NAS можно примонтировать сетевой каталог (NFS/SMB) в тот же путь и указать
его в `EXTERNAL_BACKUP_DIR`. Старые файлы удаляются через
`find ... -mtime +30 -delete`.

Восстановление с USB:

```bash
cd ~/fintrack/server
./scripts/restore.sh /mnt/usb/fintrack-backups/fintrack_20261124_030000.sql.gz
```

### Поведение при сбоях

- Если `rclone` не установлен, нет интернета или неверна авторизация — в stderr
  и cron-лог пишется `WARNING`, локальный дамп остаётся на месте.
- Если USB не примонтирован или каталог недоступен для записи — та же схема:
  предупреждение, локальный бэкап сохранён.
- Код выхода `2` означает «локальный бэкап создан, внешняя копия не удалась».
  Код `1` — не удался сам локальный дамп. Cron продолжит работать на следующий
  день; проверяйте `cron.log` на `WARNING`/`exit code`.

### Альтернативы и безопасность

Можно вместо встроенной копии использовать rsync на NAS или другой компьютер:

```bash
# пример: rsync на домашний NAS/другой компьютер
rsync -av --delete ~/fintrack-backups/ user@nas.local:/backups/fintrack/
```

Дампы содержат персональные финансовые данные. Ограничьте доступ
(`chmod 700 ~/fintrack-backups`, `chmod 600 ~/fintrack-backups/*.sql.gz`),
используйте шифрование при передаче в облако (`age`, `gpg`, `restic`).
Приватный репозиторий — только если понимаете риски и шифруете дампы.

Пример ночной синхронизации после бэкапа (если не используете встроенный
`RCLONE_REMOTE`/`EXTERNAL_BACKUP_DIR`):

```cron
30 3 * * * rsync -av --delete /home/user/fintrack-backups/ user@nas.local:/backups/fintrack/ >> /home/user/fintrack-backups/rsync.log 2>&1
```

## Периодичность и хранение

- Ежедневно в 03:00.
- 30 дней локально (настраивается `RETENTION_DAYS`).
- Внешние копии — 30 дней по умолчанию (`EXTERNAL_RETENTION_DAYS`); для важных
  данных можно хранить еженедельные архивы дольше.
- Следите за свободным местом локально и на внешних носителях:
  `df -h ~/fintrack-backups /mnt/usb`.

## Решение проблем

- **`Permission denied`** — выполните `chmod +x scripts/backup.sh scripts/restore.sh`.
- **`permission denied while trying to connect to the Docker daemon socket`** —
  добавьте пользователя в группу `docker` (`sudo usermod -aG docker "$USER"`) и
  перелогиньтесь.
- **`docker: command not found` в cron** — cron использует ограниченный `PATH`.
  Укажите полный путь к docker или добавьте `PATH=/usr/bin:/bin` в начало crontab.
- **`service "db" is not running`** — поднимите стек:
  `docker compose -f docker-compose.yml -f docker-compose.offline.yml up -d`.
- **Лог cron пустой** — проверьте, что каталог `~/fintrack-backups` существует
  (shell открывает файл лога до запуска скрипта), и `crontab -l` содержит строку.
- **`ERROR: dump is empty`** — проверьте логи `api`/`db` и доступность БД:
  `docker compose ... ps`, `curl /readyz`.
- **Неверное время в логах** — cron использует часовой пояс сервера; проверьте
  `timedatectl`.
- **`WARNING: rclone is not installed`** — установите `rclone`
  (`sudo apt install -y rclone`) или уберите `RCLONE_REMOTE` из `.env`.
- **`WARNING: external backup directory is missing`** — USB не примонтирован или
  неверный путь в `EXTERNAL_BACKUP_DIR`; проверьте `lsblk -f` и `mount`.
- **Код выхода 2** — локальный бэкап создан, но внешняя копия не удалась.
  Данные в безопасности; устраните причину (сеть, `rclone config`, USB) и
  запустите `./scripts/backup.sh` вручную.
- **Восстановление не проходит** — посмотрите вывод `psql`; скрипт остановит
  восстановление на первой SQL-ошибке (`ON_ERROR_STOP=1`), а `api` запустит
  обратно. Не запускайте restore при активных записях в БД.
