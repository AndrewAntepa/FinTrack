package com.andrew.fintrack.intelligence.service;

import com.andrew.fintrack.DB;
import com.andrew.fintrack.intelligence.model.AnomalousExpense;
import com.andrew.fintrack.intelligence.model.CategoryStat;
import com.andrew.fintrack.intelligence.model.FinancialAnalysis;
import com.andrew.fintrack.intelligence.model.FinancialInsights;
import com.andrew.fintrack.intelligence.model.Insight;
import com.andrew.fintrack.intelligence.model.Recommendation;
import com.andrew.fintrack.intelligence.model.RecurringStat;
import com.andrew.fintrack.intelligence.model.WarningItem;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

public class LocalFinancialAnalysisService implements FinancialAnalysisService {

    // Configurable Analysis Threshold Constants
    public static final double THRESHOLD_CHANGE_STABLE = 5.0;
    public static final double THRESHOLD_CHANGE_NOTICEABLE = 15.0;
    public static final double THRESHOLD_CHANGE_SIGNIFICANT = 30.0;
    public static final double THRESHOLD_CATEGORY_DOMINANCE = 30.0;

    @Override
    public FinancialInsights generateInsights(FinancialAnalysis analysis) {
        if (!analysis.isHasSufficientData()) {
            return new FinancialInsights(
                    "За выбранный период недостаточно зарегистрированных операций для формирования глубокого анализа.",
                    new ArrayList<>(),
                    new ArrayList<>(),
                    new ArrayList<>()
            );
        }

        List<Insight> keyInsights = new ArrayList<>();
        List<Recommendation> recommendations = new ArrayList<>();
        List<WarningItem> warnings = new ArrayList<>();

        // 1. Period Comparison & Overall Expense Dynamics
        double momChange = analysis.getPeriodComparison().getMomPercentChange();
        double prevExp = analysis.getPeriodComparison().getPreviousPeriodExpenses();
        double currExp = analysis.getTotalExpenses();

        if (prevExp > 0) {
            if (momChange >= THRESHOLD_CHANGE_SIGNIFICANT) {
                keyInsights.add(new Insight(
                        "Значительный рост расходов",
                        String.format(Locale.getDefault(),
                                "Ваши расходы в текущем периоде выросли на %.1f%% по сравнению с предыдущим периодом (%s против %s).",
                                momChange, DB.money(currExp), DB.money(prevExp)),
                        "Расходы",
                        "warning"
                ));
                recommendations.add(new Recommendation(
                        "Анализ динамики прироста",
                        "Рассмотрите возможность проверить категории с наибольшим приростом, чтобы выявить основные причины роста.",
                        "Общие расходы",
                        String.format(Locale.getDefault(), "Общие расходы выросли на %.1f%% по сравнению с прошлым периодом.", momChange)
                ));
            } else if (momChange >= THRESHOLD_CHANGE_NOTICEABLE) {
                keyInsights.add(new Insight(
                        "Заметный рост расходов",
                        String.format(Locale.getDefault(),
                                "Зафиксировано увеличение общих расходов на %.1f%% по сравнению с прошлым периодом.",
                                momChange),
                        "Расходы",
                        "warning"
                ));
            } else if (momChange <= -THRESHOLD_CHANGE_NOTICEABLE) {
                keyInsights.add(new Insight(
                        "Снижение общих трат",
                        String.format(Locale.getDefault(),
                                "Положительная динамика: ваши расходы снизились на %.1f%% по сравнению с предыдущим периодом.",
                                Math.abs(momChange)),
                        "Сбережения",
                        "positive"
                ));
            } else {
                keyInsights.add(new Insight(
                        "Стабильный уровень расходов",
                        "Ваши общие расходы находятся на относительно стабильном уровне по сравнению с прошлым периодом.",
                        "Обзор",
                        "info"
                ));
            }
        }

        // 2. Spending Concentration & Category Analysis
        if (!analysis.getTopCategories().isEmpty()) {
            CategoryStat topCat = analysis.getTopCategories().get(0);

            keyInsights.add(new Insight(
                    "Крупнейшая статья расходов",
                    String.format(Locale.getDefault(),
                            "Категория «%s» занимает %.1f%% всех трат (%s за период).",
                            topCat.getCategoryName(), topCat.getPercentageShare(), DB.money(topCat.getTotalAmount())),
                    topCat.getCategoryName(),
                    "info"
            ));

            if (topCat.getPercentageShare() >= THRESHOLD_CATEGORY_DOMINANCE) {
                recommendations.add(new Recommendation(
                        "Оптимизация доминирующей категории",
                        String.format(Locale.getDefault(),
                                "Вы можете изучить детальный состав трат в категории «%s», так как на неё приходится большая часть вашего бюджета.",
                                topCat.getCategoryName()),
                        topCat.getCategoryName(),
                        String.format(Locale.getDefault(),
                                "На категорию «%s» приходится %.1f%% от всех зарегистрированных расходов.",
                                topCat.getCategoryName(), topCat.getPercentageShare())
                ));
            }

            // Check for individual categories with significant MoM growth
            for (CategoryStat cat : analysis.getTopCategories()) {
                if (cat.getMomChangePercent() >= THRESHOLD_CHANGE_NOTICEABLE && cat.getTotalAmount() >= 1000) {
                    recommendations.add(new Recommendation(
                            String.format(Locale.getDefault(), "Рост трат в категории «%s»", cat.getCategoryName()),
                            String.format(Locale.getDefault(),
                                    "Траты в категории «%s» выросли на %.1f%% по сравнению с прошлым периодом. Возможно, стоит проверить крупные чеки.",
                                    cat.getCategoryName(), cat.getMomChangePercent()),
                            cat.getCategoryName(),
                            String.format(Locale.getDefault(),
                                    "Прирост трат в категории составляет %.1f%% (%s).",
                                    cat.getMomChangePercent(), DB.money(cat.getTotalAmount()))
                    ));
                    break;
                }
            }
        }

        // 3. Cash Flow & Savings Rate Analysis
        double income = analysis.getTotalIncome();
        double savingsRate = analysis.getSavingsRate();

        if (savingsRate >= 20.0) {
            keyInsights.add(new Insight(
                    "Высокая норма сбережений",
                    String.format(Locale.getDefault(),
                            "Вы откладываете %.1f%% доходов, что создает надежный финансовый резерв.", savingsRate),
                    "Сбережения",
                    "positive"
            ));
        } else if (income > 0 && savingsRate > 0) {
            recommendations.add(new Recommendation(
                    "Потенциал роста сбережений",
                    String.format(Locale.getDefault(),
                            "Текущая норма сбережений составляет %.1f%% от дохода. Постепенное увеличение норматива до 20%% повысит устойчивость бюджета.", savingsRate),
                    "Сбережения",
                    String.format(Locale.getDefault(), "Свободный остаток после трат составляет %.1f%% дохода.", savingsRate)
            ));
        } else if (income > 0 && analysis.getNetBalance() < 0) {
            warnings.add(new WarningItem(
                    "Превышение расходов над доходами",
                    String.format(Locale.getDefault(),
                            "В текущем периоде зарегистрированные расходы (%s) превышают доходы (%s) на %s.",
                            DB.money(analysis.getTotalExpenses()), DB.money(income), DB.money(Math.abs(analysis.getNetBalance())))
            ));
        }

        // 4. Anomaly Detection (Unusual Single Transactions)
        if (!analysis.getUnusualTransactions().isEmpty()) {
            AnomalousExpense topAnomaly = analysis.getUnusualTransactions().get(0);
            keyInsights.add(new Insight(
                    "Обнаружена аномально крупная операция",
                    String.format(Locale.getDefault(),
                            "Операция на сумму %s в категории «%s» существенно превышает ваш типичный уровень расходов.",
                            DB.money(topAnomaly.getAmount()), topAnomaly.getCategory()),
                    topAnomaly.getCategory(),
                    "warning"
            ));

            recommendations.add(new Recommendation(
                    "Проверка разовых крупных расходов",
                    String.format(Locale.getDefault(),
                            "Рекомендуется проверить операцию на сумму %s в категории «%s», чтобы убедиться в отсутствии ошибочных списываний.",
                            DB.money(topAnomaly.getAmount()), topAnomaly.getCategory()),
                    topAnomaly.getCategory(),
                    topAnomaly.getReason()
            ));
        }

        // 5. Recurring Expense Commitment Analysis
        if (!analysis.getRecurringExpenses().isEmpty()) {
            double totalRecMonthly = 0;
            for (RecurringStat r : analysis.getRecurringExpenses()) {
                totalRecMonthly += r.getTotalAmount();
            }
            double recAnnualized = totalRecMonthly * 12;

            keyInsights.add(new Insight(
                    "Регулярные обязательства",
                    String.format(Locale.getDefault(),
                            "У вас настроено %d регулярных списаний на сумму %s в месяц (около %s в год).",
                            analysis.getRecurringExpenses().size(), DB.money(totalRecMonthly), DB.money(recAnnualized)),
                    "Регулярные",
                    "info"
            ));

            if (income > 0 && (totalRecMonthly / income) > 0.30) {
                recommendations.add(new Recommendation(
                        "Обзор регулярных подписок",
                        "Регулярные платежи составляют более 30% вашего дохода. Полезно периодически проверять неиспользуемые подписки.",
                        "Регулярные",
                        String.format(Locale.getDefault(), "Доля регулярных платежей составляет %.1f%% от дохода.", (totalRecMonthly / income * 100))
                ));
            }
        }

        String summary = String.format(Locale.getDefault(),
                "Потрачено %s, получено %s. Чистый результат: %s (норма сбережений %.1f%%).",
                DB.money(analysis.getTotalExpenses()), DB.money(analysis.getTotalIncome()),
                DB.money(analysis.getNetBalance()), analysis.getSavingsRate());

        return new FinancialInsights(summary, keyInsights, recommendations, warnings);
    }
}
