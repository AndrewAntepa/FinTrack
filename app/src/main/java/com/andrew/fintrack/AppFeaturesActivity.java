package com.andrew.fintrack;

import android.graphics.Typeface;
import android.os.Bundle;
import android.widget.LinearLayout;

import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;

import com.google.android.material.appbar.MaterialToolbar;
import com.google.android.material.card.MaterialCardView;
import com.google.android.material.textview.MaterialTextView;

public class AppFeaturesActivity extends AppCompatActivity {

    private static class FeatureItem {
        final String title;
        final String description;
        final String statusBadge; // e.g. "Доступно локально", "Частично"

        FeatureItem(String title, String description) {
            this(title, description, null);
        }

        FeatureItem(String title, String description, String statusBadge) {
            this.title = title;
            this.description = description;
            this.statusBadge = statusBadge;
        }
    }

    private static class FeatureCategory {
        final String categoryTitle;
        final FeatureItem[] items;

        FeatureCategory(String categoryTitle, FeatureItem[] items) {
            this.categoryTitle = categoryTitle;
            this.items = items;
        }
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_app_features);

        MaterialToolbar toolbar = findViewById(R.id.toolbar);
        toolbar.setNavigationOnClickListener(v -> finish());

        LinearLayout container = findViewById(R.id.featuresContainer);
        renderFeatures(container);
    }

    private void renderFeatures(LinearLayout container) {
        container.removeAllViews();
        FeatureCategory[] categories = getFeatureInventory();

        for (FeatureCategory cat : categories) {
            // Category Title Header
            MaterialTextView headText = new MaterialTextView(this);
            headText.setText(cat.categoryTitle);
            headText.setTextSize(12);
            headText.setTypeface(null, Typeface.BOLD);
            headText.setTextColor(ContextCompat.getColor(this, R.color.primary));
            LinearLayout.LayoutParams hLp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            hLp.setMargins(4, 16, 0, 8);
            headText.setLayoutParams(hLp);
            container.addView(headText);

            // Category Card
            MaterialCardView cardView = new MaterialCardView(this);
            LinearLayout.LayoutParams cardParams = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            cardParams.setMargins(0, 0, 0, 12);
            cardView.setLayoutParams(cardParams);
            cardView.setRadius(20f);
            cardView.setCardElevation(1f);
            cardView.setStrokeWidth(1);
            cardView.setStrokeColor(ContextCompat.getColor(this, R.color.line));

            LinearLayout cardLayout = new LinearLayout(this);
            cardLayout.setOrientation(LinearLayout.VERTICAL);

            for (int i = 0; i < cat.items.length; i++) {
                FeatureItem item = cat.items[i];

                LinearLayout itemLayout = new LinearLayout(this);
                itemLayout.setOrientation(LinearLayout.VERTICAL);
                itemLayout.setPadding(16, 14, 16, 14);

                // Title Row
                LinearLayout titleRow = new LinearLayout(this);
                titleRow.setOrientation(LinearLayout.HORIZONTAL);

                MaterialTextView itemTitle = new MaterialTextView(this);
                itemTitle.setText(item.title);
                itemTitle.setTextSize(15);
                itemTitle.setTypeface(null, Typeface.BOLD);
                itemTitle.setTextColor(ContextCompat.getColor(this, R.color.text));
                LinearLayout.LayoutParams tLp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1.0f);
                itemTitle.setLayoutParams(tLp);
                titleRow.addView(itemTitle);

                if (item.statusBadge != null) {
                    MaterialTextView badge = new MaterialTextView(this);
                    badge.setText(item.statusBadge);
                    badge.setTextSize(11);
                    badge.setTypeface(null, Typeface.BOLD);
                    badge.setBackgroundResource(R.drawable.bg_income_badge);
                    badge.setTextColor(ContextCompat.getColor(this, R.color.income_on_container));
                    badge.setPadding(8, 2, 8, 2);
                    titleRow.addView(badge);
                }

                itemLayout.addView(titleRow);

                // Description
                MaterialTextView itemDesc = new MaterialTextView(this);
                itemDesc.setText(item.description);
                itemDesc.setTextSize(13);
                itemDesc.setLineSpacing(3f, 1.0f);
                itemDesc.setTextColor(ContextCompat.getColor(this, R.color.muted));
                LinearLayout.LayoutParams dLp = new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
                dLp.setMargins(0, 4, 0, 0);
                itemDesc.setLayoutParams(dLp);
                itemLayout.addView(itemDesc);

                cardLayout.addView(itemLayout);

                // Divider
                if (i < cat.items.length - 1) {
                    android.view.View divider = new android.view.View(this);
                    LinearLayout.LayoutParams divLp = new LinearLayout.LayoutParams(
                            LinearLayout.LayoutParams.MATCH_PARENT, 1);
                    divider.setLayoutParams(divLp);
                    divider.setAlpha(0.5f);
                    divider.setBackgroundColor(ContextCompat.getColor(this, R.color.line));
                    cardLayout.addView(divider);
                }
            }

            cardView.addView(cardLayout);
            container.addView(cardView);
        }
    }

    private FeatureCategory[] getFeatureInventory() {
        return new FeatureCategory[]{
                new FeatureCategory("💸 УЧЁТ ОПЕРАЦИЙ (TRANSACTIONS)", new FeatureItem[]{
                        new FeatureItem("Запись доходов и расходов", "Фиксация операций со значением суммы, выбором типа (доход/расход), даты (по календарю), категории, счёта зачисления/списывания и заметки."),
                        new FeatureItem("Редактирование и удаление", "Полный контроль над историей. При изменении или удалении операции баланс соответствующего счёта автоматически пересчитывается."),
                        new FeatureItem("Умная классификация трат", "Автоматическое определение типа трат (Необходимые, Желания, Импульсивные, Регулярные). Приложение обучается на вашем выборе категорий."),
                        new FeatureItem("Избранные шаблоны операций", "Сохранение частых трат в качестве шаблонов для быстрого добавления в один клик с поддержкой собственных названий.")
                }),

                new FeatureCategory("💳 СЧЕТА И КОШЕЛЬКИ (ACCOUNTS / WALLETS)", new FeatureItem[]{
                        new FeatureItem("Мультисчета", "Управление несколькими счетами различных типов (Банковский счёт, Карта, Наличные, Сбережения, Другое)."),
                        new FeatureItem("Параметры счетов", "Настройка названия, стартового баланса, типа счёта, текстового описания и уникального цветового акцента."),
                        new FeatureItem("Защита при удалении счёта", "Безопасное удаление: при удалении счёта все его операции, регулярные платежи и бюджеты автоматически переназначаются на другой активный счёт.")
                }),

                new FeatureCategory("🏷️ КАТЕГОРИИ И КЛАССИФИКАЦИЯ (CATEGORIES)", new FeatureItem[]{
                        new FeatureItem("Предопределенные категории", "Встроенные наборы категорий для расходов (Еда, Продукты, Транспорт, Такси, Жильё, Подписки и др.) и доходов (Зарплата, Стипендия, Подарок и др.)."),
                        new FeatureItem("Ограничение по категориям", "Категории жестко зафиксированы в системе для обеспечения стабильности аналитических алгоритмов и классификатора трат.", "Предопределены")
                }),

                new FeatureCategory("🏠 ГЛАВНЫЙ ЭКРАН И ВИДЖЕТЫ (DASHBOARD)", new FeatureItem[]{
                        new FeatureItem("Общий баланс и сбережения", "Отображение суммарных средств на всех положительных счетах."),
                        new FeatureItem("Настраиваемые виджеты", "Свободное включение, отключение, перетаскивание и изменение порядка информационных карточек главного экрана с сохранением настроек.")
                }),

                new FeatureCategory("🔎 ПОИСК И ФИЛЬТРАЦИЯ (SEARCH & FILTERS)", new FeatureItem[]{
                        new FeatureItem("Комбинированные фильтры", "Полнотекстовый поиск по заметкам и категориям с возможностью одновременного объединения фильтров по типу, категории, счёту, датам, сумме и классификации.")
                }),

                new FeatureCategory("📊 АНАЛИТИКА И ДЕНЕЖНЫЙ ПОТОК (ANALYTICS)", new FeatureItem[]{
                        new FeatureItem("Умная аналитика", "Расчёт общих доходов, расходов, чистого результата, нормы сбережений (%), среднего дневного и месячного расхода, динамика за период."),
                        new FeatureItem("«Куда уходят деньги?»", "Категориальное распределение трат с процентами, количеством транзакций и интерактивным просмотром всех операций выбранной категории в шторке.")
                }),

                new FeatureCategory("📈 ИСТОРИЯ И ДИНАМИКА БАЛАНСА (BALANCE HISTORY)", new FeatureItem[]{
                        new FeatureItem("График изменения баланса", "Точный расчет исторических ежедневных остатков. Отображение начального и конечного баланса, максимумов, минимумов и интерактивных точек.")
                }),

                new FeatureCategory("📅 ФИНАНСОВЫЙ КАЛЕНДАРЬ (CALENDAR)", new FeatureItem[]{
                        new FeatureItem("Календарная сетка трат", "Просмотр дней с финансовой активностью, суточных итогов и списка операций выбранного дня с возможностью быстрого перехода к редактированию.")
                }),

                new FeatureCategory("🎯 БЮДЖЕТЫ ПО КАТЕГОРИЯМ (BUDGETS)", new FeatureItem[]{
                        new FeatureItem("Лимиты расходов", "Установка месячных лимитов на категории с привязкой к конкретному счёту или ко всем счетам."),
                        new FeatureItem("Предупреждения и уведомления", "Автоматическое отслеживание порога расхода и отправка системных Android-уведомлений при приближении к лимиту или его превышении.")
                }),

                new FeatureCategory("💵 НАКОПИТЕЛЬНЫЕ ЦЕЛИ И СБЕРЕЖЕНИЯ (GOALS)", new FeatureItem[]{
                        new FeatureItem("Управление финансовыми целями", "Создание целей с указанием целевой суммы, накоплений, дедлайна, приоритета (Высокий/Средний/Низкий) и статуса."),
                        new FeatureItem("Резервирование средств (include_in_total)", "Переключатель позволяет зарезервировать накопления цели отдельно, исключая их из суммы свободных денег."),
                        new FeatureItem("Взвешенное распределение сбережений", "Автоматический расчёт оптимального месячного взноса на каждую цель с учетом её приоритета и оставшегося срока.")
                }),

                new FeatureCategory("💡 ВОЗМОЖНОСТИ ЭКОНОМИИ (SAVINGS OPPORTUNITIES)", new FeatureItem[]{
                        new FeatureItem("Локальный поиск точек экономии", "Обнаружение 8 видов паттернов (рост трат, частые мелкие покупки, подписки, аномальные чеки, концентрация, превышение бюджетов)."),
                        new FeatureItem("Интерактивный «Что если?» калькулятор", "Симуляция оптимизации трат (10%, 20%, 30%, 50%) с моментальным расчётом потенциальной экономии в месяц и за год.")
                }),

                new FeatureCategory("🔄 РЕГУЛЯРНЫЕ ПЛАТЕЖИ (RECURRING PAYMENTS)", new FeatureItem[]{
                        new FeatureItem("Автоматизация через WorkManager", "Периодический фоновый воркер (раз в 12 часов) автоматически генерирует очередные списания и обновляет балансы счетов."),
                        new FeatureItem("Периодичность", "Поддержка ежедневных, еженедельных, ежемесячных и ежегодных автоплатежей.")
                }),

                new FeatureCategory("🔮 ФИНАНСОВЫЙ ПРОГНОЗ (FORECAST)", new FeatureItem[]{
                        new FeatureItem("Оценка остатка на конец месяца", "Расчёт темпа ежедневных трат, оставшихся дней и предстоящих регулярных списаний. Индикатор «Ограниченные данные» при нехватке истории.")
                }),

                new FeatureCategory("📊 ЛОКАЛЬНЫЙ ИНТЕЛЛЕКТУАЛЬНЫЙ АНАЛИЗ (INTELLIGENCE)", new FeatureItem[]{
                        new FeatureItem("100% Локальный аналитический движок", "Детерминированные алгоритмы и статистический анализ без внешних AI API или передачи данных в облако."),
                        new FeatureItem("Наблюдения и аномалии", "Автоматическое обнаружение аномальных чеков (z-score > 2.0), оценка рисков и персональные пояснения причин.")
                }),

                new FeatureCategory("🔐 БЕЗОПАСНОСТЬ (SECURITY)", new FeatureItem[]{
                        new FeatureItem("Защита PIN-кодом и Биометрией", "Хранение PIN с хэшированием SHA-256 + соль. Поддержка отпечатка пальца и распознавания лица через Android BiometricPrompt."),
                        new FeatureItem("Автоблокировка", "Настраиваемый таймаут автоблокировки (0 сек, 30 сек, 1 мин, 5 мин, 15 мин). Полное скрытие финансовых данных на экране блокировки.")
                }),

                new FeatureCategory("💾 РЕЗЕРВНОЕ КОПИРОВАНИЕ И ЭКСПОРТ (BACKUP & CSV)", new FeatureItem[]{
                        new FeatureItem("Резервное копирование в JSON", "Создание полного дампа всех данных через Storage Access Framework с режимами Замены или Объединения при восстановлении."),
                        new FeatureItem("Экспорт в CSV", "Выгрузка всей таблицы транзакций в файл CSV для просмотра в электронных таблицах.")
                }),

                new FeatureCategory("📴 100% ЛОКАЛЬНЫЕ ДАННЫЕ (PRIVACY & OFFLINE)", new FeatureItem[]{
                        new FeatureItem("Полная автономность", "Приложение работает на 100% офлайн (SQLite база данных fintrack.db). Все вычисления выполняются строго на вашем устройстве.", "Офлайн")
                })
        };
    }
}
