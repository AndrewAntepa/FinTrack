# FinTrack Olive 4.0 — план миграции Android

> **Статус:** этап 1 (токены и тема Olive) выполнен; этап 2a — каркас-песочница `MainActivityV4`; этап 2b — «Обзор» на реальных данных, FAB → `AddTransactionActivity`, прокручиваемые вкладки «Планирование»; этап 2c — лаунчер переключён на `MainActivityV4`, старый `MainActivity` доступен из «Ещё»; этап 3a — шит добавления операции вместо Activity; этап 3b — кастомная цифровая панель внутри шита; этап 4 — реальные «Календарь» и «Операции»; этап 5a — реальные «Цели» и «Бюджеты»; этап 5b — реальные «Регулярные» и «Долги»; этап 6 — реальные «Сводка» и «Категории»; этап 7a — реальные переходы из «Ещё»; этап 7b — форматирование денег, прогресс-бары, отступы и dark QA. Бизнес-логика не изменялась.
> **Дата:** ноябрь 2026.
> **Источники:** `design/FinTrack_design_guide.pdf` (16 страниц), `design/FinTrack_guide.html`, `design/FinTrack_prototype.html`, мокапы `design/FinTrack_*.png`.

## 0. Важное уточнение по текущему проекту

- В PDF указана «SQLite v9». Фактическая версия в коде — **v14** (`DB.DB_VERSION = 14`), с `uuid`, `updated_at`, `deleted_at`, `revision`, `device_id`, `sync_outbox`, `sync_state` и `tx.created_at`. План опирается на v14; схема БД не меняется.
- В PDF светлая тема описана как единственная. В проекте уже есть `values-night` и `Theme.Material3.DayNight`, но палитра сине-серая. Задача не «добавить тёмную тему с нуля», а заменить палитру и довести все экраны до парной Olive-темы.
- Material Components 1.12.0 и `Theme.Material3.DayNight.NoActionBar` уже подключены. Базовая инфраструктура M3 есть; не хватает токенов, форм, типографики, каркаса и переработанных экранов.
- `targetSdk 35` означает edge-to-edge и работу с insets; новый нижний бар, FAB и шит должны это учитывать.

---

## 1. Краткое резюме концепта

Olive 4.0 — радикальный UX-редизайн верхнего уровня без изменения финансовой логики:

- **Три хаба + «Ещё» + центральная FAB.** Нижняя панель: `Учёт`, `Аналитика`, центральная FAB, `Планирование`, `Ещё` (5 визуальных слотов).
- **Максимум два уровня:** хаб → вкладка. Редакторы/детали открываются как шит или отдельный экран-деталь, а не как длинный стек.
- **Учёт:** вкладки `Обзор`, `Календарь`, `Операции`.
- **Аналитика:** вкладки `Сводка`, `Категории`, `AI-инсайты`.
- **Планирование:** вкладки `Цели`, `Бюджеты`, `Регулярные`, `Долги`.
- **Ещё:** счета, избранное, backup/CSV, безопасность, сервер/pairing, справка и сервисные настройки.
- **FAB → шит добавления операции:** сегмент `Расход / Доход / Перевод`, крупная сумма, кастомная клавиатура, чипы категорий, счёт/дата/классификация, звёздочка «в избранное»; создание и редактирование унифицируются в шите, `AddTransactionActivity` остаётся fallback до конца миграции.
- **Material 3 + Olive:** песочно-оливковая палитра, light/dark, опциональный dynamic color на Android 12+.
- **Формы:** карточки 24dp, hero 28dp, шит 28dp сверху, pill-кнопки/чипы, поля 16dp; тени почти отменены в пользу тональных поверхностей.
- **Типографика:** Roboto; иерархия весом и цветом; табличные цифры, неразрывные разряды, `₽` в конце.
- **Иконки:** Material Symbols Rounded (22dp в баре, 20dp в карточках, 17dp в чипах, 26dp в FAB).
- **Обзор:** фиксированная иерархия «баланс → KPI → прогноз → бюджеты → счета 2×2 → последние операции», без настраиваемого порядка виджетов.
- Все данные, sync, безопасность, аналитика и отчёты остаются локальными и прежними.

---

## 2. Текущее состояние Android (аудит)

### 2.1. Каркас и навигация

- `MainActivity` — монолит **~2290 строк**. Содержит:
  - `BottomNavigationView` с 4 пунктами: `Главная`, `Аналитика`, `Цели`, `Ещё`;
  - 4 контейнера (`containerHome`, `containerAnalytics`, `containerGoals`, `containerMore`);
  - встроенную аналитику через `include activity_financial_intelligence`;
  - встроенные цели через `include activity_goal`;
  - More как `include layout_more_bottom_sheet`;
  - расширенную FAB «Добавить» только на главной;
  - sync-иконку, polling `SyncState`, pull-to-refresh, обработку `onResume`.
- Остальные экраны — отдельные Activity (27 зарегистрированных в манифесте).
- `AnalysisActivity`, `FinancialIntelligenceActivity`, `GoalActivity` — legacy-дубли, не открываются из текущей навигации (аналитика и цели встроены в `MainActivity`).
- `CustomizeDashboardActivity` и `DashboardWidgetManager` управляют порядком/видимостью 8 виджетов; концепт заменяет это фиксированной иерархией Обзора.

### 2.2. Тема и ресурсы

- `AppTheme` уже наследует `Theme.Material3.DayNight.NoActionBar`.
- Палитра: синий `#2563EB`, серо-синие поверхности, отдельная тёмная палитра `#0D1117` / `#6C8CFF`.
- `values/themes.xml` и `values-night/themes.xml` содержат цвета, статус-бар и стиль карточки (20dp, stroke 1dp, elevation 1dp).
- Отдельного `styles.xml` нет; большинство стилей задано inline в layout/Java.
- `fontFamily = sans-serif` (фактически Roboto), без явной типографической шкалы.
- В XML около **82 строк с hardcoded hex-цветами**, ещё ~10 Java-файлов используют цвета напрямую (кастомные view/бейджи). Это главный риск тёмной темы и палитры.
- Иконки — собственные vector drawable; Material Symbols Rounded ещё не подключены.

### 2.3. Экраны и данные

- `AddTransactionActivity` (~716 строк) — создание/редактирование дохода, расхода, перевода; проверка кредитного лимита/средств; удаление; сохранение в избранное.
- `CalendarActivity` — программная сетка месяца и список дня.
- `BudgetsActivity`, `GoalsView` внутри `MainActivity`, `RecurringActivity`, `DebtsActivity`, `AccountsListActivity`, `FavoritesActivity`, `BackupActivity`, `SecurityActivity`, `ServerSettingsActivity`.
- `LockScreenActivity` + `SecurityManager` работают поверх любого экрана и не должны зависеть от нового каркаса.
- Финансовая логика и sync: `DB.java`, `SyncRepository`, `SyncWorker`, `SyncScheduler`, `RecurringPaymentWorker`; менять их нельзя.

### 2.4. Тесты

- Есть unit-тесты финансовых моделей/правил (`CreditCardAccountTest`, `FinancialIntelligenceTest`, sync-тесты).
- UI-тестов и screenshot-тестов нет; для редизайна потребуется ручная QA-матрица и, желательно, базовые screenshot-тесты.

---

## 3. Информационная архитектура Olive

### 3.1. Нижняя панель

```
[ Учёт ] [ Аналитика ] ( + FAB ) [ Планирование ] [ Ещё ]
```

- 4 пункта назначения + FAB по центру; FAB виден из любого хаба.
- Тап по пункту переключает хаб; горизонтальный свайп переключает вкладки активного хаба.
- «Ещё» — сервисный список, не отдельный финансовый хаб.
- FAB открывает шит добавления из любого хаба (контекст хаба не обязателен; по умолчанию «Расход»).

### 3.2. Хабы и вкладки

| Хаб | Вкладки | Содержимое |
|---|---|---|
| Учёт | Обзор | Баланс-герой, KPI месяца, прогноз, бюджеты, сетка счетов 2×2, последние операции |
| Учёт | Календарь | Сетка месяца, легенда, карточка дня с доходами/расходами/переводами |
| Учёт | Операции | Полный список операций, поиск, фильтры, группировка по датам |
| Аналитика | Сводка | Доходы/расходы/net, тренд, прогноз |
| Аналитика | Категории | Разбивка по категориям и типам трат |
| Аналитика | AI-инсайты | Локальные insights, рекомендации, аномалии |
| Планирование | Цели | Сводка накоплений, карточки целей, приоритеты, темп |
| Планирование | Бюджеты | Сводка месяца и лимиты по категориям с тремя состояниями |
| Планирование | Регулярные | Шаблоны платежей, активность, следующая дата |
| Планирование | Долги | CRUD долгов, погашения и история (4-я вкладка) |
| Ещё | Сервисы | Счета, избранное, backup/CSV, безопасность, сервер, справка |

---

## 4. Карта миграции Activity → Olive

| Текущий Activity / экран | Куда в Olive | Стратегия |
|---|---|---|
| `MainActivity` — home/виджеты | Учёт → Обзор | Переписать в `OverviewFragment`; сохранить вызовы DB/sync |
| `MainActivity` — встроенная аналитика (`activity_financial_intelligence`) | Аналитика → Сводка / Категории / AI-инсайты | Извлечь в 3 фрагмента; использовать существующие `FinancialAnalyzer` и `LocalFinancialAnalysisService` |
| `MainActivity` — встроенные цели (`activity_goal`) | Планирование → Цели | Извлечь в `GoalsFragment`, карточки и сводку переработать |
| `MainActivity` — More bottom sheet | Ещё | Превратить в полноценный список/сетку сервисов |
| `CalendarActivity` | Учёт → Календарь | Переписать в `CalendarFragment`; агрегировать данные существующими запросами, без изменения схемы |
| `SearchTransactionsActivity` | Учёт → Операции | Переписать в `OperationsFragment` с чипами/поиском/фильтрами |
| `AddTransactionActivity` | FAB → шит «Добавление операции» | Создание и редактирование — в шите; `AddTransactionActivity` остаётся fallback до конца миграции |
| `AnalysisActivity` (legacy) | Аналитика → Сводка | Сначала redirect/удалить из меню, после паритета — удалить класс |
| `MoneyFlowActivity` | Аналитика → Категории | Переписать/встроить как вкладку |
| `BalanceHistoryActivity` | Аналитика → Сводка (drill-down) | Оставить как экран детали, открывать из карточки баланса/графика |
| `FinancialIntelligenceActivity` (legacy) | Аналитика → AI-инсайты + ярлык в Ещё | После паритета удалить дубль, оставить один экран |
| `SavingsOpportunitiesActivity` | Аналитика → AI-инсайты (блок экономии) | Встроить как секцию/деталь; логику `SavingsOpportunityAnalyzer` не менять |
| `GoalActivity` (legacy) | Планирование → Цели | После паритета удалить legacy-класс |
| `AddEditGoalActivity` | Планирование → Цели → деталь/шит | Сохранить как редактор, потом заменить шитом |
| `BudgetsActivity` | Планирование → Бюджеты | Переписать в `BudgetsFragment` |
| `AddEditBudgetActivity` | Планирование → Бюджеты → редактор | Сохранить/перевести в шит |
| `RecurringActivity` | Планирование → Регулярные | Переписать в `RecurringFragment` |
| `AddEditRecurringActivity` | Планирование → Регулярные → редактор | Сохранить/перевести в шит |
| `DebtsActivity` | Планирование → Долги (4-я вкладка) | Переписать в `DebtsFragment`; CRUD/историю не менять |
| `AddEditDebtActivity` | Долги → редактор | Сохранить как деталь/шит |
| `AccountsListActivity` | Ещё → Счета; карточка «Все счета» в Обзоре | Оставить как detail-экран, стилизовать |
| `AddEditAccountActivity` | Счета → редактор | Оставить |
| `FavoritesActivity` | Ещё → Избранное; звёздочка в шите | Оставить; добавить точку входа из шита |
| `BackupActivity` | Ещё → Backup/CSV | Оставить, стилизовать |
| `SecurityActivity` | Ещё → Безопасность | Оставить, стилизовать |
| `ServerSettingsActivity` | Ещё → Сервер/Синхронизация | Оставить |
| `PairingActivity` | Вне shell, до/при подключении | Не менять поток; в Ещё — «Подключить/Отключить» |
| `AppFeaturesActivity` | Ещё → О приложении | Оставить/переписать статический экран |
| `CustomizeDashboardActivity` | Не входит в концепт | Удалить после паритета нового Обзора (фиксированная иерархия) |
| `LockScreenActivity` | Поверх любого хаба | Не менять; только визуальная совместимость |

> Важно: `AnalysisActivity`, `FinancialIntelligenceActivity`, `GoalActivity` — legacy-дубли. Их нельзя удалять до паритета соответствующих вкладок; после — оставить redirect на один релиз, затем удалить.

---

## 5. Приоритеты экранов

| Приоритет | Экран | Почему | Сложность |
|---|---|---|---|
| P0 | Обзор | Главный сценарий «сколько у меня денег»; задаёт визуальный язык | Высокая |
| P0 | Шит добавления операции | Самый частый сценарий; FAB — центр навигации | Высокая |
| P1 | Календарь | Отдельный hero-экран концепта; сложная сетка/агрегаты | Высокая |
| P1 | Цели | Планирование, карточки, прогресс, приоритеты | Средняя |
| P1 | Бюджеты | Планирование, три состояния прогресса | Средняя |
| P1 | Операции | Полный список, поиск/фильтры, ежедневный сценарий | Средняя |
| P2 | Аналитика (3 вкладки) | Тяжёлые кастомные графики/инсайты | Высокая |
| P2 | Ещё | Сервисные функции, визуальная консистентность | Средняя |
| P2 | Регулярные | Планирование, простая CRUD-таблица | Низкая/средняя |
| P2 | Долги | Планирование/Ещё, CRUD + история | Средняя |
| P3 | Счета/Избранное/Backup/Security/Server settings | Детали и сервисные экраны | Низкая/средняя |

Порядок реализации: P0 → P1 → P2 → P3, с тёмной темой и полировкой после каждого крупного блока, а не в самом конце.

---

## 6. Ресурсы, которые нужно создать/изменить

### 6.1. Цветовые токены

Светлая палитра:

| Роль | Hex |
|---|---|
| primary / onPrimary | `#566935` / `#FFFFFF` |
| primaryContainer / onPrimaryContainer | `#DCE9B7` / `#171E00` |
| secondary / onSecondary | `#5E6351` / `#FFFFFF` |
| secondaryContainer / onSecondaryContainer | `#E3E8D3` / `#1B1F13` |
| tertiary / onTertiary | `#7B5839` / `#FFFFFF` |
| tertiaryContainer / onTertiaryContainer | `#FFDCC1` / `#2C1600` |
| error / onError | `#AE4A3E` / `#FFFFFF` |
| errorContainer / onErrorContainer | `#FFDAD4` / `#410E02` |
| background / onBackground | `#F9F8EF` / `#1B1C15` |
| surface | `#F9F8EF` |
| surfaceDim / containerLowest | `#DCDCCF` / `#FFFFFF` |
| surfaceContainerLow / Container / High / Highest | `#F3F2E6` / `#EDEDE0` / `#E7E7DA` / `#E2E2D5` |
| surfaceVariant / onSurfaceVariant | `#E3E4D6` / `#46483D` |
| outline / outlineVariant | `#76786B` / `#C6C9B3` |
| inverseSurface / inverseOnSurface | `#313227` / `#F3F2E6` |
| **finIncome** | `#566935` |
| **finExpense** | `#AE4A3E` |
| **finTransfer** | `#5E6351` |
| **finWarning** | tertiary `#7B5839` |

Тёмная палитра:

| Роль | Hex |
|---|---|
| primary / onPrimary | `#BFCF9B` / `#2A3400` |
| primaryContainer / onPrimaryContainer | `#404D1C` / `#DCE9B7` |
| secondary / onSecondary | `#C7CBB4` / `#2F3327` |
| secondaryContainer / onSecondaryContainer | `#454A37` / `#E3E8D3` |
| tertiary / onTertiary | `#E9BE99` / `#47290E` |
| tertiaryContainer / onTertiaryContainer | `#5D422C` / `#FFDCC1` |
| error / onError | `#FFB4AA` / `#690005` |
| errorContainer / onErrorContainer | `#933026` / `#FFDAD4` |
| background / onBackground | `#13140D` / `#E5E3D9` |
| surface | `#13140D` |
| surfaceDim / containerLowest | `#13140D` / `#0E0F09` |
| surfaceContainerLow / Container / High / Highest | `#1B1C13` / `#1F2016` / `#24251B` / `#282920` |
| surfaceVariant / onSurfaceVariant | `#46483D` / `#C7C8BA` |
| outline / outlineVariant | `#909183` / `#46483D` |
| inverseSurface / inverseOnSurface | `#E2E3D5` / `#2F3025` |
| **finIncome** | `#BFCF9B` |
| **finExpense** | `#FFB4AA` |
| **finTransfer** | `#C7CBB4` |
| **finWarning** | tertiary `#E9BE99` |

Дополнительно: вариант Deep Olive для AMOLED — фон `#0B0C07` с сохранением ступеней контейнеров (опционально).

Правила:
- финансовые semantic-цвета **не зависят** от dynamic color и всегда задаются отдельными токенами `finIncome` / `finExpense` / `finTransfer` / `finWarning`;
- предупреждение бюджета — tertiary, превышение — error;
- жёстко заданные hex в layout/Java нужно заменить на токены или theme attrs; иначе палитра и dark mode будут неполными.

### 6.2. Стратегия внедрения цветов

1. Сначала заменить значения существующих `md_theme_light_*` / `md_theme_dark_*`, `primary`, `income_green`, `expense_red`, `warning_yellow`, `bg`, `text`, `muted`, `line` на Olive-значения. Это мгновенно перекрасит все экраны и снизит объём правок.
2. Добавить правильные имена токенов (`md_primary`, `md_surface_container_low`, `fin_income`, …).
3. Постепенно переводить layout/Java на новые имена; старые алиасы удалить на финальном этапе.
4. Добавить `values-night` с полной парной палитрой и проверить hardcoded-цвета.

### 6.3. Темы и стили

- Оставить имя `AppTheme` (родитель `Theme.Material3.DayNight.NoActionBar`), чтобы не менять манифест.
- Заполнить все M3 color roles (primary/secondary/tertiary/error, containers, surface-уровни, outline, inverse).
- Добавить `shapeAppearance`:
  - `ShapeAppearance.FinTrack.Card` — 24dp;
  - `ShapeAppearance.FinTrack.Hero` — 28dp;
  - `ShapeAppearance.FinTrack.Sheet` — 28dp сверху;
  - `ShapeAppearance.FinTrack.Field` — 16dp;
  - `ShapeAppearance.FinTrack.Button` / `Chip` — pill;
  - `ShapeAppearance.FinTrack.ListItem` — 18dp.
- `materialCardViewStyle`: 24dp, elevation 0, без stroke (или outline-variant только там, где нужна граница).
- `bottomSheetDialogTheme`: скрим 44% light / 55% dark, верхний радиус 28dp, высота до 94%.
- `floatingActionButtonStyle`: 56dp, радиус 19dp, primary, elevation 3.
- `materialButtonStyle`: pill; filled/tonal/outlined варианты.
- `tabLayoutStyle`: pill-индикатор `secondaryContainer`, иконка/текст 17dp.
- `navigationBarStyle` / `BottomAppBar`: фон surface, выбранный пункт — pill `secondaryContainer`.
- `textInputStyle`: surface-container, радиус 16dp, иконка слева, без жёсткой обводки.
- Статус-бар и навигационная панель: прозрачные/тон-в-тон, light/dark flags, корректные insets.
- `values-night/themes.xml` — полное зеркало.

### 6.4. Типографика

- Roboto: `sans-serif` (400), `sans-serif-medium` (500), `sans-serif-black` (900) при необходимости. Отдельный файл шрифта не обязателен — Roboto системный.
- TextAppearance-стили:
  - `Display` 36sp/44, 500, −0.4;
  - `HeadlineS` 24sp/32, 500;
  - `TitleL` 20sp/26, 400;
  - `TitleM` 15sp/22, 500;
  - `Body` 14.5sp/23, 400;
  - `BodyS` 12.5sp/18, 400;
  - `Label` 11.5sp/16, 500, +0.3.
- Для всех сумм: `fontFeatureSettings="tnum"`, неразрывные пробелы в разрядах, запятая в копейках, `₽` в конце, типографский минус U+2212.
- Заголовки экранов — спокойный 400/500, не жирный; акцент на сумме и данных.

### 6.5. Иконки

- Source of truth — Material Symbols Rounded (weight regular, rounded terminals).
- Размеры: 22dp в нижней панели, 20dp в карточках/списках, 17dp в чипах/вкладках, 26dp в FAB.
- Предпочтительный путь для Android: экспортировать нужные иконки в vector drawable (≈25–35 штук) из Material Symbols, а не подключать шрифт с лигатурами. Это проще для Java/XML, предсказуемо в размерах и не требует иконочного шрифта.
- Маппинг категорий: продукты — корзина, кафе — чашка, транспорт — автобус, развлечения — play, подписки — tv, зарплата — стрелка вверх/кошелёк, перевод — стрелки, кредитка — карта, цель — флажок/мишень.
- Существующие `ic_*` vector drawable заменить постепенно; сохранить contentDescription.

### 6.6. Размеры и отступы

- Сетка: 4 / 8 / 12 / 16 / 20 / 24 / 32 dp.
- Горизонтальные поля экранов: 16–20dp; карточки: 16–18dp внутренних.
- Нижний бар: высота 72–80dp + navigation insets; FAB 56dp с вырезом/поднятием.
- Сетка счетов 2×2: `GridLayoutManager(2)`; карточка с иконкой 40dp, названием, балансом, типом.
- Список операций: аватар категории 40dp, две строки текста, сумма справа, разделители отсутствуют (тон-в-тон).
- Шит: верхний радиус 28dp, drag handle, контент скроллится, клавиатура суммы фиксирована.

### 6.7. Layout/компоненты

Создать:
- новый `activity_main` — `CoordinatorLayout` + `FragmentContainerView` + `BottomAppBar`/`NavigationBarView` + центральная FAB;
- `fragment_overview`, `fragment_calendar`, `fragment_operations`;
- `fragment_analytics_summary`, `fragment_analytics_categories`, `fragment_analytics_insights`;
- `fragment_goals`, `fragment_budgets`, `fragment_recurring`;
- `fragment_more`;
- `AddTransactionSheet` (`BottomSheetDialogFragment`) + keypad + chips;
- item-layouts: account tile, transaction row, goal card, budget card, recurring row, calendar day cell, category chip, KPI cell, more row;
- empty/loading/error состояния для каждого списка.

Переработать:
- `activity_add`, `activity_calendar`, `activity_budgets`, `activity_goal`, `activity_recurring`, `activity_debts`, `activity_accounts_list`, `activity_favorites`, `activity_analysis`, `activity_money_flow`, `activity_balance_history`, `activity_financial_intelligence`, `activity_search_transactions`, `activity_backup`, `activity_security`, `activity_server_settings`, `activity_app_features`;
- `layout_more_bottom_sheet` → More-хаб;
- `bottom_nav_menu` — новые пункты и ID.

### 6.8. Строки и меню

- Новые строки для хабов/вкладок: `hub_accounting`, `hub_analytics`, `hub_planning`, `hub_more`, `tab_overview`, `tab_calendar`, `tab_operations`, `tab_summary`, `tab_categories`, `tab_insights`, `tab_goals`, `tab_budgets`, `tab_recurring`.
- Content descriptions для FAB, sync-иконки, фильтров, кнопок.
- Новое `bottom_nav_menu.xml` (4 пункта + FAB обрабатывается отдельно).
- Сохранить существующие строки для обратной совместимости/переходов.

### 6.9. Анимации

- FAB → шит: стандартный Material bottom-sheet transition; скрим 44/55%.
- Переключение вкладок: ViewPager2 + TabLayout, без кастомных «прыжков».
- Нажатие карточек: смена тона поверхности (не scale/ripple-декорации).
- Прогресс-бары: плавное заполнение при появлении, без избыточных анимаций.

---

## 7. Этапы миграции

Оценка — для одного Android-разработчика, без полного регресса всех 27 Activity на каждом шаге. PDF-оценки оптимистичны; ниже скорректированные диапазоны.

| # | Этап | Состав | Сложность | Оценка |
|---|---|---|---|---|
| 1 | Токены и тема | Палитра light/dark, semantic-цвета, shape 24/28/pill, Roboto text appearances, card/button/sheet/tab/nav styles, статус-бар/insets, аудит hardcoded-цветов | S–M | 2–3 дня |
| 2 | Каркас навигации | **2a (готово):** `MainActivityV4` + `activity_main_v4`, 4 хаба, ViewPager2/TabLayout, центральная FAB, More-заглушка, sync scheduler/state. **2b (готово):** реальный «Обзор» (hero/KPI/прогноз/бюджеты/счета 2×2/лента), FAB → `AddTransactionActivity`, `MODE_SCROLLABLE` для «Планирования». **2c (готово):** лаунчер — `MainActivityV4`; старый `MainActivity` вызывается из «Ещё» → «Старый интерфейс». Осталось: back-стек, pull-to-refresh | L | 4–6 дней |
| 3 | Шит добавления | **3a (готово):** `AddTransactionSheet` + `bottom_sheet_add_transaction`, сегмент Расход/Доход/Перевод, чипы категорий и классификации, счета/перевод, MaterialDatePicker, комментарий, сохранение через `SyncRepository` и обновление «Обзора». **3b (готово):** read-only поле суммы, фиксированная кастомная цифровая панель (1–9, 0, запятая, backspace), форматирование `1 234,56`, `AmountParser` и тесты. Осталось: избранное, расширенная валидация | XL | 5–7 дней |
| 4 | Учёт | **4 (готово):** Обзор — hero/KPI/прогноз/бюджеты/счета 2×2/лента (этап 2b); Календарь — сетка 7×6, точки доход/расход/перевод, обводка «сегодня», выбор дня, карточка дня и операции; Операции — поиск, чипы типа, фильтр счёта, группировка по датам, цветные суммы и иконки. Данные — только существующие `DB.searchAndFilterTransactions`/`getTransactionsForDay`. | XL | 7–10 дней |
| 5 | Планирование | **5a (готово):** «Цели» — сводка, карточки с приоритетом/прогрессом/темпом, детали, создание/редактирование/удаление, пополнение/снятие через `SyncRepository.goalDeposit`/`goalWithdraw`; «Бюджеты» — сводка, карточки с порогами 80/100%, CRUD через `SyncRepository`. **5b (готово):** «Регулярные» — карточки, Switch активности, CRUD через `SyncRepository`; «Долги» — фильтры, карточки, детали, погашение, история, CRUD. | L | 5–7 дней |
| 6 | Аналитика | **6 (готово):** «Сводка» — KPI месяца, кастомный бар-чарт за 6 месяцев, средние расходы/день, крупнейшая категория и операция; «Категории» — кастомный donut, палитра, список с суммой/процентом/количеством и диалог операций категории. AI-инсайты не переносились. | L | 5–7 дней |
| 7 | Ещё, тёмная тема, полировка | **7a (готово):** «Ещё» открывает существующие `AccountsListActivity`, `SecurityActivity`, `BackupActivity`, `CustomizeDashboardActivity`; «Старый интерфейс» → `MainActivity`. **7b (готово):** `FormatUtil` (без `.00`, запятая, NBSP), прогресс-бары 10dp с видимым треком и порогами, нижние отступы, иконки пустых состояний, light/dark QA. Осталось: избранное/сервер в More, новый стиль legacy-экранов, dynamic color, accessibility, удаление/redirect legacy, screenshot-тесты | M–L | 5–7 дней |

**Итого: ~33–47 dev-days (6–9 недель)** с учётом монолитного `MainActivity` и 27 Activity. PDF-оценка «2–3 недели на экраны» не учитывает извлечение встроенных аналитики/целей и регресс всех Activity.

**Статус этапа 2a:** созданы `v4/MainActivityV4`, `v4/fragments/PlaceholderFragment`, `activity_main_v4.xml`, меню/аватар/иконки и запись Activity в манифесте (`exported=false`); лаунчер по-прежнему старый `MainActivity`. Для QA добавлен debug-only `app/src/debug/AndroidManifest.xml` с `exported=true`, release-манифест остаётся `false`. Проверено на устройстве в light/dark: 4 хаба, смена заголовков/вкладок, More-список, центральная FAB; `SyncScheduler` и подписка `SyncState` сохранены. Реальные данные/DB/sync не задействованы.

**Статус этапа 2b:** вкладка «Обзор» хаба «Учёт» заменена на `v4/fragments/OverviewFragment` с `fragment_overview.xml`, `item_account_card.xml`, `item_recent_transaction.xml`, `v4/adapters/AccountsAdapter` и `v4/adapters/RecentTransactionsAdapter`. Обзор читает только существующие методы `DB` (`getAllAccounts`, `getTotalNetWorth`, `getFreelyAvailableMoney`, `getTotalReservedGoalMoney`, `getAnalyticsSummary`, `getAllBudgets`, `getMonthSpentForBudget`, `recent`) и обновляется в `onResume`; есть пустые состояния. FAB открывает старый `AddTransactionActivity`. Для хаба «Планирование» TabLayout переключается в `MODE_SCROLLABLE`, поэтому «Цели / Бюджеты / Регулярные / Долги» остаются в одну строку. Календарь, Операции, Аналитика и Планирование пока остаются заглушками; на этапе 2b лаунчер ещё оставался старым.

**Статус этапа 2c:** в `AndroidManifest.xml` `MainActivityV4` стал `exported=true` с intent-filter `MAIN/LAUNCHER`, а у старого `MainActivity` intent-filter убран и выставлен `exported=false`; `aapt2 dump badging` подтверждает launchable-activity `com.andrew.fintrack.v4.MainActivityV4`. В «Ещё» добавлен пункт «Старый интерфейс» (`moreLegacy`), который через явный `Intent` открывает `MainActivity`; старый Activity и его layout сохранены, доступны внутри приложения. Debug-манифест по-прежнему явно экспортирует V4 для adb. Проверено на устройстве: запуск с домашнего экрана открывает V4, FAB открывает шит, «Ещё» → «Старый интерфейс» открывает старый экран; созданная в шите операция 0,01 ₽ ушла в sync, outbox очистился, `sync_state` обновился.

**Статус этапа 3a:** FAB в `MainActivityV4` открывает `v4/sheets/AddTransactionSheet` (`bottom_sheet_add_transaction.xml`) вместо `AddTransactionActivity`; Activity сохранена как fallback. Шит содержит сегмент «Расход / Доход / Перевод», сумму с системной десятичной клавиатурой (36sp, tabular-nums), чипы `DB.EXPENSES`/`DB.INCOMES`, счёт или пару «Со счёта / На счёт», дату через `MaterialDatePicker`, чипы `DB.SPENDING_TYPES` для расхода и комментарий. Сохранение идёт через существующие `SyncRepository.createTransaction`, `createTransfer` и `createCreditPayment` в фоновом потоке; при выборе кредитки получателем используется погашение. Валидация суммы и перевода вынесена в `AddTransactionValidator` с unit-тестами. После успеха шит закрывается и через `FragmentResult` (`v4_transaction_saved`) обновляет `OverviewFragment`. На устройстве проверены открытие шита, выбор счёта, ошибка пустой суммы, дата и создание расхода/дохода/перевода; записи ушли в `tx`/`sync_outbox`, Обзор обновился. Лаунчер не переключён.

**Статус этапа 3b:** поле суммы в шите переведено в read-only (`focusable=false`, `clickable=false`, `inputType=none`), системная клавиатура для него не вызывается. Под формой закреплена кастомная цифровая панель 3×3 + ряд `, 0 ⌫` на кнопках `MaterialButton`/`ImageButton` с фоном surface-container и радиусом 16dp; форма выше прокручивается, панель и кнопка сохранения фиксированы. Ввод идёт в `StringBuilder`, отображение — `1 234,56`, backspace удаляет последний символ, запятая ставится только один раз и не первой. Логика вынесена в `v4/sheets/AmountParser` (`parseMinor`, `format`, `appendDigit`, `appendComma`, `backspace`) и покрыта `AmountParserTest`: `1 234,56 → 123456`, `100 → 10000`, `0,5 → 50`, пусто → 0. На устройстве проверены отсутствие системной клавиатуры, ввод `1234,56`, backspace, защита от второй запятой и сохранение расхода 1234,56 ₽; запись ушла в `tx`, outbox очистился, `sync_state` обновился после push/pull, «Обзор» пересчитался. Лаунчер не переключён.

**Статус этапа 4:** вкладка «Календарь» хаба «Учёт» заменена на `v4/fragments/CalendarFragment` (`fragment_calendar.xml`, `item_calendar_day.xml`, `v4/adapters/CalendarDaysAdapter`): заголовок месяца с `‹ ›`, сетка 7×6 с понедельника, точки `fin_income`/`fin_expense`/`fin_transfer`, обводка «сегодня» и заливка выбранного дня, карточка дня с доходами/расходами и списком операций. Данные для точек — `DB.searchAndFilterTransactions` за месяц; для дня — `DB.getTransactionsForDay`. Вкладка «Операции» заменена на `v4/fragments/TransactionsFragment` (`fragment_transactions.xml`, `item_transaction_row.xml`, `item_transaction_header.xml`, `v4/adapters/TransactionsAdapter`): поиск, чипы «Все/Расход/Доход/Перевод», фильтр счёта, группировка «Сегодня/Вчера/дата», суммы по типу и иконки. Оба фрагмента обновляются в `onResume` и по `FragmentResult` после сохранения в шите. Проверено на устройстве: календарь, смена месяца, выбор дня, точки и карточка дня; операции, поиск, фильтр типа и счёта, группировка; новая операция 0,03 ₽ появилась в обоих экранах и синхронизировалась (outbox пуст).

**Статус этапа 5a:** вкладки хаба «Планирование» «Цели» и «Бюджеты» заменены на `v4/fragments/GoalsFragment` (`fragment_goals.xml`, `item_goal_card.xml`, `v4/adapters/GoalsAdapter`) и `v4/fragments/BudgetsFragment` (`fragment_budgets.xml`, `item_budget_card.xml`, `v4/adapters/BudgetsAdapter`). «Цели»: hero-сводка «Накоплено по целям» с процентом и рекомендованной нормой, карточки с приоритетом, сроком, остатком и темпом; детали с «Пополнить/Снять/Редактировать/Удалить»; создание/редактирование/удаление и переводы через `SyncRepository.createGoal/updateGoal/deleteGoal/goalDeposit/goalWithdraw`, начальная сумма через `createGoalInitial`. «Бюджеты»: сводка «потрачено/лимит/осталось/N категорий», карточки с прогрессом и порогами (<80% primary, 80–99% терракота, ≥100% error), CRUD через `SyncRepository.createBudget/updateBudget/deleteBudget` и `DB.getMonthSpentForBudget`. Списки и пустые состояния, Material-диалоги для выбора счёта/категории/приоритета. Проверено на устройстве: создание/удаление цели, пополнение и снятие 10 ₽ (goal saved 10 → 0), создание/редактирование/удаление бюджета «Еда» (1000 → 2000 → удалён); outbox очищался после sync. Прямой psql-запрос не выполнялся (сервер с ПК недоступен), но push/pull подтверждён локальным `sync_state`.

**Статус этапа 5b:** вкладки «Регулярные» и «Долги» заменены на `v4/fragments/RecurringFragment` (`fragment_recurring.xml`, `item_recurring_card.xml`, `v4/adapters/RecurringAdapter`) и `v4/fragments/DebtsFragment` (`fragment_debts.xml`, `item_debt_card.xml`, `v4/adapters/DebtsAdapter`). «Регулярные»: список с типом/суммой/категорией/счётом/частотой/следующей датой и Switch активности; создание/редактирование/удаление через `SyncRepository.createRecurringTransaction/updateRecurringTransaction/deleteRecurringTransaction`; частота, счёт и категория выбираются Material-диалогами. «Долги»: чипы «Все/Я должен/Мне должны», карточки с направлением и остатком, детали с «Погасить/История/Редактировать/Удалить», погашение через `SyncRepository.createDebtRepayment`, история через `DB.getRepaymentsForDebt`, создание через `createDebt`, редактирование имени/описания через `updateDebt`, удаление через `deleteDebt`. Проверено на устройстве: переключение активности регулярных (0 ↔ 1), создание/редактирование/удаление регулярного, фильтры долгов, создание/редактирование/удаление долга без погашений, погашение 10 ₽ и история. Обнаружено существующее дублирование `tx`/`debt_repayments` после pull (не код 5b), поэтому тестовый долг `Test5b` оставлен в данных.

**Статус этапа 6:** вкладки хаба «Аналитика» заменены на `v4/fragments/SummaryFragment` (`fragment_summary.xml`) и `v4/fragments/CategoriesFragment` (`fragment_categories.xml`, `item_category_row.xml`, `dialog_category_transactions.xml`, `v4/adapters/CategoriesAdapter`). «Сводка»: KPI «Доходы/Расходы/Чистый» за текущий месяц через `DB.getAnalyticsSummary`, кастомный `MonthlyBarChartView` за 6 месяцев (две серии), «Средние расходы в день», крупнейшая категория с процентом и крупнейшая операция с датой (через `DB.searchAndFilterTransactions`). «Категории»: кастомный `CategoryPieChartView` (donut), список категорий из `DB.getCategoryBreakdown` с количеством операций, палитрой, процентом и прогрессом; тап открывает диалог операций категории через `TransactionsAdapter`. Оба фрагмента обновляются в `onResume` и по `FragmentResult` после сохранения в шите. Проверено на устройстве: KPI, график, средние, лидеры; donut и список категорий, drill-down; новая операция 1 ₽ сразу обновила суммы/проценты/количество, outbox очистился.

**Статус этапа 7a:** в `MainActivityV4.setupMoreRows()` заглушки заменены явными `Intent`: «Счета» → `AccountsListActivity`, «Безопасность» → `SecurityActivity`, «Backup» → `BackupActivity`, «Настройки» → `CustomizeDashboardActivity`, «Старый интерфейс» → `MainActivity`. Общий helper `openActivity(viewId, Class)` сохраняет существующие строки/иконки. Проверено на устройстве: каждый пункт открывает соответствующую Activity, `Back` возвращает в `MainActivityV4`; лаунчер и остальные хабы не менялись. Новый Olive-стиль этих экранов и перенос remaining-пунктов More отложены.

**Статус этапа 7b:** добавлен `v4/util/FormatUtil` и `FormatUtilTest`: суммы без `.00` при нулевых копейках (`39 310 ₽`), с запятой и двумя знаками при копейках (`39 310,50 ₽`), разряды и знак ₽ через NBSP, отрицательные с `−`; `AmountParser` тоже использует NBSP для разрядов. Форматирование заменено во всех фрагментах/адаптерах/кастомных view/шите (`DB.money` в `v4/` больше не используется). Прогресс-бары переведены на `progress_horizontal_fintrack` (трек `colorOutlineVariant`, высота 10dp, pill), пороги: primary <80%, tertiary 80–99%, error ≥100% (Overview budgets и Budgets summary/cards). Добавлены нижние отступы 96dp для скроллов/списков без фиксированного футера (Обзор, Календарь, Операции, Сводка, Категории) и 16dp для списков с фиксированной кнопкой (Цели, Бюджеты, Регулярные, Долги); списки `clipToPadding=false`. Пустые состояния получили иконки `drawableTop` с tint. Проверены light/dark: Обзор, Цели, Бюджеты, Категории; суммы без `.00`, копейки с запятой, треки прогресса видны при 0%, последние строки не прячутся за BottomNavigation. `DB.java`, sync, сервер и ПК не менялись.

**Статус дополнительных экранов:** «Ещё» → «Счета» открывает `AccountsActivityV4` (список, CRUD, палитра, read-only баланс/тип при редактировании); «Безопасность» — `SecurityActivityV4` (PIN, биометрия, автоблокировка через `SecurityManager`); «Backup» — `BackupActivityV4` (JSON/CSV через SAF, импорт Merge/Replace через `BackupManager`); «Оформление» — `ThemeSettingsActivity` (Olive/Blue/Purple/System через `ThemeManager`). Все наследуют `BaseActivity`; старые Activity сохранены как fallback. Пункт «Настройки» убран, dashboard в концепте фиксирован; `CustomizeDashboardActivity` доступна только из старого `MainActivity`.

**Статус деталей операции:** тап по строке в «Операциях», «Обзоре» и «Календаре» открывает `v4/sheets/TransactionDetailsDialog` (`dialog_transaction_details.xml`, bottom sheet 24dp): тип, сумма, категория, счёт/получатель, дата, классификация и комментарий. Для `expense`/`income` доступны «Изменить комментарий» (только note через `SyncRepository.updateTransaction(txId, note)`), «Сторно» (`voidTransaction`) и «Удалить» (`deleteTransaction`) с подтверждением; `transfer`, `credit_payment`, `goal_*`, `debt_repayment` — только просмотр. После действия отправляется `FragmentResult` `v4_transaction_changed`, и все три экрана перечитывают данные. `DB.java`, sync-протокол, сервер и ПК не менялись.

**Статус ИИ-анализа:** в хабе «Аналитика» добавлена третья вкладка «ИИ-анализ» (`v4/fragments/AiAnalysisFragment`, `fragment_ai_analysis.xml`; позиция 2 в `HubPagerAdapter`, `Сводка`/`Категории` не менялись). Кнопка «Проанализировать» вызывает `POST /ai/analysis` за `last_3_months` через отдельный `ApiClient.getAiService` с read-timeout 300s; показываются ProgressBar и «Анализирую… может занять 2–5 минут». Результат selectable, сохраняется в `SharedPreferences` (`ai_last_analysis`, `ai_last_analysis_at` через `AiAnalysisStore`) и показывается при повторном открытии; кнопка всегда доступна для перезаписи. Ошибки показываются с «Повторить»; при отсутствии pairing/401 — переход в `PairingActivity`. DTO: `AiAnalysisRequest`/`AiAnalysisResponse`; `ApiService.aiAnalysis`. `AiAnalysisStoreTest` покрывает сохранение/перезапись. `assembleDebug`, `testDebugUnitTest` и `adb install -r` прошли; `DB.java`, sync, сервер и ПК не менялись.

Рекомендуемая последовательность релизов внутри этапов:
- после этапов 1–2 — внутренняя сборка с новым каркасом и старыми экранами внутри вкладок;
- после этапа 4 — usable core (Обзор/Календарь/Операции/шит);
- после этапа 5–6 — полноценный пилот;
- этап 7 — финальный релиз с dark/dynamic и удалением legacy.

---

## 8. Риски и меры

| Риск | Вероятность/влияние | Мера |
|---|---|---|
| Регресс навигации и потеря точек входа (27 Activity) | Высокая/Высокая | Поэтапный перенос, карта Activity → хаб, ручной чек-лист по каждому экрану, сохранить старые Activity до паритета |
| Потеря/дублирование проверок в форме операции (кредитный лимит, insufficient funds, transfer) | Высокая/Высокая | Не дублировать логику: вынести/переиспользовать валидацию `AddTransactionActivity`; sheet только View |
| Sync: `SyncState`, polling, pull-to-refresh, `onResume`/`onDestroy` | Средняя/Высокая | Перенести listener/polling в shell/Overview, не создавать несколько подписок, сохранить вызовы `SyncScheduler` и `processDueRecurringTransactions` |
| Блокировка приложения (`LockScreenActivity`, `SecurityManager`) | Низкая/Высокая | Не менять security; проверить onResume/onStop после фрагментов, не показывать данные под lock screen |
| Hardcoded-цвета в XML/Java (82+ мест) | Высокая/Средняя | Аудит на этапе 1, замена на токены/attrs, проверка dark на каждом экране |
| Dynamic color ломает семантику финансов | Средняя/Средняя | Фиксированные `finIncome`/`finExpense`/`finTransfer`/`finWarning`, dynamic только для системных ролей |
| Жесты: ViewPager2 + SwipeRefreshLayout + NestedScrollView | Средняя/Средняя | Ограничить swipe областью вкладок, вложенный scroll, тесты на устройстве |
| Кастомные view/графики не адаптируются к теме | Высокая/Средняя | Передавать цвета из темы/attrs, не рисовать фиксированными hex |
| Тесты финансовой логики | Низкая/Высокая | Не менять DB/FinancialAnalyzer; прогонять `testDebugUnitTest` после каждого этапа |
| Потеря legacy-дублей/неверная правка | Средняя/Средняя | Явно пометить `AnalysisActivity`, `FinancialIntelligenceActivity`, `GoalActivity`; удалять только после паритета |
| Маленькие экраны/жестовая навигация | Средняя/Средняя | Insets, 5 слотов, проверка 360dp, landscape/tablet позже |
| Material Symbols: размер APK/лицензия/лигатуры | Низкая/Низкая | Vector drawables из Material Symbols вместо шрифта; проверить лицензию Apache 2.0 |
| Производительность 2×2 сетки и графиков | Средняя/Средняя | RecyclerView/ViewHolder, не пересоздавать view при каждом refresh, профилировать |
| Backup/CSV/Security/Settings остаются старыми дольше | Средняя/Низкая | Временно допустимо; явно указать в плане P3, не блокировать core-релиз |

---

## 9. Что нельзя менять

- `DB.java` и схему SQLite v14 (`onCreate`, `onUpgrade`, `repairDatabaseState`, запросы, сортировки).
- `SyncRepository`, `SyncWorker`, `SyncScheduler`, `SyncState`, `RecurringPaymentWorker`.
- Финансовую логику: `CreditCardAccount`, `Account`, `Goal`, `Budget`, `Debt`, `FinancialAnalyzer`, `LocalFinancialAnalysisService`, `SavingsOpportunityAnalyzer`, `BackupManager`.
- `SecurityManager`, `LockScreenActivity`, PIN/биометрию, автоблокировку.
- Сервер (`server/`) и ПК-клиент (`pc/`).
- Существующие unit-тесты и их контракты; финансовые правила: кредитка ≠ расход, transfer ≠ доход/расход, goal_* ≠ расход, debt_repayment ≠ расход.
- Manifest-записи Activity до этапа удаления legacy: нельзя терять точки входа и deep links.
- `account.balance` read-only, `void`/reversal, идемпотентность `operation_id`.

---

## 10. QA и критерии готовности

Для каждого этапа:
- `./gradlew testDebugUnitTest` и `./gradlew assembleDebug` — без регресса.
- Ручной smoke: запуск, pairing/sync, добавление операции, редактирование/удаление, кредитка, перевод, цель, бюджет, долг, backup, lock screen.
- Матрица тем: light/dark, системная тема, Android 12+ dynamic (если включён), API 26/31/35.
- Матрица размеров: 360dp, 412dp, планшет/landscape (если в scope).
- Accessibility: contentDescription, contrast, touch targets ≥48dp, TalkBack для основных сценариев.
- Сверка с мокапами: Обзор, шит, Календарь, Цели, Бюджеты, dark-версии.
- Empty/loading/error состояния и pull-to-refresh.
- Security: блокировка при уходе в фон, возврат, запрет обхода.
- Sync: индикатор, ошибка/офлайн, rejected, повторный запуск, отсутствие дублей.

---

## 11. Принятые решения

| Вопрос | Решение |
|---|---|
| Dynamic color | Фиксированный Olive по умолчанию; переключатель «Material You» — в «Ещё» позже |
| Нижняя панель | `Учёт / Аналитика / FAB / Планирование / Ещё` (4 пункта + центральная FAB) |
| Долги | 4-я вкладка Планирования: `Цели / Бюджеты / Регулярные / Долги` |
| Шит добавления | Объединить создание и редактирование в шите; `AddTransactionActivity` — fallback до конца миграции |
| Customize Dashboard | Удалить после паритета нового Обзора (фиксированная иерархия) |
| Legacy Activity | `AnalysisActivity`, `FinancialIntelligenceActivity`, `GoalActivity` — fallback/redirect до конца миграции |
| Material Symbols | Векторизовать 20–30 нужных иконок в drawable, шрифт не подключать |
| Тема | Системная по умолчанию; переключатель Light/Dark/System в «Ещё» позже |
| Аватар | Инициалы пользователя или «FT» на оливковом фоне |
| Планшет/landscape | Не делать в первой итерации; phone-first |
| Этап 1 | Токены/тема внедрены: цвета light/dark, форма, типографика, карточки; навигация не менялась |

### Остались технические вопросы
- Нужен ли отдельный экран управления категориями в «Ещё» или категории остаются статическими списками?
- Добавлять ли Roborazzi/Paparazzi как обязательные screenshot-тесты или ограничиться ручной сверкой с мокапами?

---

## 12. Краткое резюме

1. Концепт меняет не данные, а верхний UX: 3 хаба + «Ещё» + центральная FAB, вкладки внутри хабов.
2. Первый безопасный шаг — палитра/форма/типографика на существующей M3-теме — уже выполнен: Olive-палитра light/dark, shape 16/24/28, Roboto-стили, карточки 24dp.
3. Второй шаг — каркас `MainActivity` (BottomAppBar + FAB + фрагменты/ViewPager2), с сохранением sync/pull-to-refresh/security.
4. Самый рискованный участок — шит добавления: он должен переиспользовать существующую валидацию `AddTransactionActivity`, а не дублировать финансовые правила.
5. Далее — Учёт (Обзор/Календарь/Операции), затем Планирование (включая 4-ю вкладку «Долги»), Аналитика и «Ещё».
6. `DB.java` v14, sync, recurring worker, security и тесты не трогаем; PDF ошибочно указывает SQLite v9.
7. Основные технические риски: монолитный `MainActivity`, 27 Activity, 82+ hardcoded-цвета, жесты ViewPager2 + SwipeRefresh.
8. Реалистичная оценка — 6–9 недель одного разработчика; PDF-оценка 2–3 недели на экраны занижена.
9. Ключевые решения зафиксированы: фиксированный Olive + будущий переключатель, 5-слотовый бар, «Долги» в Планировании, единый шит create/edit, legacy fallback, векторные иконки, инициалы «FT».
