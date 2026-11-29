# FinTrack PC (JavaFX)

Онлайн-клиент FinTrack для компьютера. Без локальной БД: все данные читаются и
пишутся через REST API сервера (`/api/v1`). Android-приложение и сервер не требуются
для сборки этого модуля.

## Требования

- JDK 21 (проверено на Microsoft OpenJDK 21.0.13)
- Доступ к серверу FinTrack по HTTP (локально или через Tailscale)
- Первый запуск Gradle скачает JavaFX 21 и зависимости Retrofit/OkHttp из Maven Central

## Сборка и запуск

Windows:

```powershell
cd pc
.\gradlew.bat test
.\gradlew.bat run
```

Linux / macOS:

```bash
cd pc
./gradlew test
./gradlew run
```

Собрать дистрибутив со стартовыми скриптами:

```powershell
.\gradlew.bat installDist
.\build\install\fintrack-pc\bin\fintrack-pc.bat
```

На Linux/macOS — `build/install/fintrack-pc/bin/fintrack-pc`.

## Сборка установщика

Установщики собираются на целевой ОС: MSI — на Windows, `.deb` — на Linux
(jpackage не выполняет кросс-компиляцию).

### Windows (.msi)

1. Установите **WiX Toolset 3.11.2**:
   https://github.com/wixtoolset/wix3/releases (нужен именно WiX 3.x, не 4/5).
   Установщик добавляет `candle.exe` и `light.exe` в `PATH`; если этого не
   произошло, укажите каталог WiX в переменной `WIX`.
2. Соберите MSI:

   ```powershell
   cd pc
   .\gradlew.bat jpackageMsi
   ```

3. Готовый файл: `build\jpackage\FinTrack-1.0.0.msi`.

Если WiX не найден, задача завершится с понятной ошибкой
`WiX Toolset not found...` и ссылкой на установку. JDK 21 уже содержит
`jpackage`; отдельно ставить его не нужно.

### Linux (.deb, опционально)

Нужны `dpkg-deb` и `fakeroot`:

```bash
sudo apt install -y fakeroot dpkg-dev
cd pc
./gradlew jpackageDeb
```

Готовый файл: `build/jpackage/fintrack_1.0.0_amd64.deb` (архитектура может
отличаться).

### Проверка без установщика

Задача `jpackageAppImage` собирает автономный образ с встроенной Java Runtime
(без WiX/dpkg) — удобно проверить, что приложение запускается:

```bash
./gradlew jpackageAppImage
```

- Windows: `build\jpackage-app-image\FinTrack\FinTrack.exe`
- Linux: `build/jpackage-app-image/FinTrack/bin/FinTrack`

Иконки: `src/main/resources/icon.ico` (Windows, 16–256 px) и
`src/main/resources/icon.png` (Linux, 256×256) — синий квадрат с белой «F».

## Запуск после установки

- **Windows**: установщик создаёт ярлык **FinTrack** в меню «Пуск» и на рабочем
  столе (если выбрано); запуск — двойным кликом. Каталог установки выбирается
  в мастере (`--win-dir-chooser`).
- **Linux**: после `sudo dpkg -i ...deb` приложение появляется в меню
  приложений (категория Utility) и доступно командой `fintrack`.

При первом запуске откроется экран подключения: укажите Tailscale-адрес сервера
и pairing-код. Конфигурация сохраняется в `~/.fintrack/config.json`.

## Подключение

1. Создайте код на сервере (код живёт 10 минут, одноразовый):

   ```bash
   docker compose run --rm api admin create-pairing-code \
     --device-name="Desktop" \
     --platform=pc
   ```

2. Запустите клиент и укажите:
   - **Адрес сервера** — например `http://100.x.y.z:18080/api/v1/` (Tailscale)
     или `http://127.0.0.1:18080/api/v1/` для локального сервера.
   - **Код подключения** — 8 символов из вывода команды.
   - **Имя устройства** — по умолчанию `PC`.
3. Нажмите «Подключить». Токен сохраняется в `~/.fintrack/config.json`
   (на Linux/macOS файл получает права `600`).
4. Кнопка «Отключить» в шапке вызывает `POST /auth/logout` и удаляет токен локально.

## Возможности MVP (шаг 10a)

- **Dashboard**: общий баланс, список счетов, последние 10 операций,
  столбчатая диаграмма доходов/расходов по дням текущего месяца.
- **Операции**: таблица с фильтрами по типу, счёту и периоду; кнопка «Добавить».
- **Новая операция**: тип, сумма в рублях, счёт, категория, дата, комментарий.
  Сумма переводится в копейки, для идемпотентности отправляется `operation_id` (UUID).
- **Переводы и погашение кредиток**: кнопки «Перевод» и «Погасить кредитку».
  Перевод идёт через `POST /transfers` (источник — только обычный счёт), погашение —
  через `POST /credit-card-repayments` (только кредитная карта, сумма не больше
  текущего долга). После успеха обновляются таблица и dashboard.
- **Бюджеты**: вкладка с CRUD по `/budgets`: категория, лимит, счёт (или все счета),
  активность, порог уведомления 1–100%.
- **Цели**: вкладка с CRUD по `/goals`, прогрессом в процентах, приоритетом,
  `include_in_total`, пополнением и снятием через `/deposits` и `/withdrawals`.
- **Долги**: вкладка с CRUD по `/debts`, фильтром «я должен / мне должны»,
  погашением через `/repayments` и просмотром истории погашений.
- **Избранное**: вкладка с CRUD шаблонов и кнопкой «Применить» — открывает
  форму операции с предзаполненными полями.
- **Регулярные**: вкладка с CRUD по `/recurring` и переключением активности;
  генерацию операций выполняет серверный scheduler.
- **Операции**: для выбранной операции доступны «Удалить» (soft delete) и
  «Сторно» (reversal) с подтверждением; только для расходов и доходов.
- Тёмная тема, асинхронные сетевые вызовы (Retrofit `enqueue` + `Platform.runLater`),
  ошибки сети и сервера показываются в диалогах.

Переводы, бюджеты, цели, долги и расширенная аналитика — в следующих шагах (10b/10c).

## Конфигурация

`~/.fintrack/config.json`:

```json
{
  "base_url": "http://100.x.y.z:18080/api/v1/",
  "token": "…",
  "device_id": "…",
  "user_id": "…",
  "device_name": "Desktop"
}
```

Токен не логируется. HTTP-логирование OkHttp работает на уровне `BASIC`
(метод, URL, код ответа, без заголовков).

## Структура

```
pc/
├── build.gradle, settings.gradle, gradle wrapper
├── src/main/java/com/andrew/fintrack/pc/
│   ├── MainApp.java
│   ├── Launcher.java
│   ├── auth/AuthManager.java
│   ├── config/AppConfig.java
│   ├── network/{ApiClient,ApiService,AuthInterceptor,ApiErrors}.java
│   ├── network/dto/*.java
│   ├── util/{FormatUtil,AlertUtil}.java
│   └── view/{PairingView,MainView,DashboardView,TransactionsView,AddTransactionDialog}.java
├── src/main/resources/
│   ├── com/andrew/fintrack/pc/styles.css
│   └── icon.ico, icon.png
└── src/test/java/... (AppConfig, AuthManager, FormatUtil)
```
