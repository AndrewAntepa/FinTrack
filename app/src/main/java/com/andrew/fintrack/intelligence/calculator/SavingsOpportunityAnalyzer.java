package com.andrew.fintrack.intelligence.calculator;

import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;

import com.andrew.fintrack.DB;
import com.andrew.fintrack.RecurringTransaction;
import com.andrew.fintrack.intelligence.model.SavingsOpportunity;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

public class SavingsOpportunityAnalyzer {

    public static List<SavingsOpportunity> analyze(DB db, long startTimestamp, long endTimestamp, long accountId) {
        List<SavingsOpportunity> opportunities = new ArrayList<>();
        SQLiteDatabase sdb = db.getReadableDatabase();
        String accFilter = accountId > 0 ? " AND tx.account_id = " + accountId : "";

        // Total Expenses in Current Period
        Cursor cTotal = sdb.rawQuery(
                "SELECT COALESCE(SUM(tx.amount), 0), COUNT(tx.id) FROM tx WHERE " + DB.SQL_EXPENSE_CONDITION + " AND tx.date >= ? AND tx.date <= ?" + accFilter,
                new String[]{String.valueOf(startTimestamp), String.valueOf(endTimestamp)});
        cTotal.moveToFirst();
        double totalPeriodExpense = cTotal.getDouble(0);
        int totalPeriodTxCount = cTotal.getInt(1);
        cTotal.close();

        if (totalPeriodTxCount == 0) {
            return opportunities;
        }

        long periodDuration = Math.max(1, endTimestamp - startTimestamp);
        long prevStartTimestamp = Math.max(0, startTimestamp - periodDuration);

        // Historical Baseline (3 Months Prior)
        long threeMonthsStartTimestamp = Math.max(0, startTimestamp - (3L * 30 * 24 * 3600 * 1000));
        Cursor cHistTotal = sdb.rawQuery(
                "SELECT COALESCE(SUM(tx.amount), 0) FROM tx WHERE " + DB.SQL_EXPENSE_CONDITION + " AND tx.date >= ? AND tx.date < ?" + accFilter,
                new String[]{String.valueOf(threeMonthsStartTimestamp), String.valueOf(startTimestamp)});
        cHistTotal.moveToFirst();
        double threeMonthsTotalExpense = cHistTotal.getDouble(0);
        cHistTotal.close();

        long idCounter = 1;

        // 1. TYPE 1 & 4: Category Increase & Above Historical Average
        Cursor cCatCurrent = sdb.rawQuery(
                "SELECT tx.category, SUM(tx.amount) AS cat_total, COUNT(tx.id) AS cat_cnt, AVG(tx.amount) AS cat_avg " +
                        "FROM tx WHERE " + DB.SQL_EXPENSE_CONDITION + " AND tx.date >= ? AND tx.date <= ?" + accFilter +
                        " GROUP BY tx.category ORDER BY cat_total DESC",
                new String[]{String.valueOf(startTimestamp), String.valueOf(endTimestamp)});

        while (cCatCurrent.moveToNext()) {
            String category = cCatCurrent.getString(0);
            double currentCatTotal = cCatCurrent.getDouble(1);
            int currentCatCnt = cCatCurrent.getInt(2);

            // 3-Month Historical Average for Category
            Cursor cCatHist = sdb.rawQuery(
                    "SELECT COALESCE(SUM(tx.amount), 0) FROM tx WHERE " + DB.SQL_EXPENSE_CONDITION + " AND tx.category=? AND tx.date >= ? AND tx.date < ?" + accFilter,
                    new String[]{category, String.valueOf(threeMonthsStartTimestamp), String.valueOf(startTimestamp)});
            cCatHist.moveToFirst();
            double histCatTotal3M = cCatHist.getDouble(0);
            cCatHist.close();
            double histCatAvgMonthly = histCatTotal3M > 0 ? (histCatTotal3M / 3.0) : 0;

            if (histCatAvgMonthly > 0) {
                double pctIncrease = ((currentCatTotal - histCatAvgMonthly) / histCatAvgMonthly) * 100.0;
                double diff = currentCatTotal - histCatAvgMonthly;

                if (pctIncrease >= 20.0 && diff >= 500.0) {
                    double potentialMonthly = Math.round(currentCatTotal * 0.20); // 20% conservative scenario
                    String title = String.format(Locale.getDefault(), "Рост трат в категории «%s» (+%.0f%%)", category, pctIncrease);
                    String desc = String.format(Locale.getDefault(),
                            "Траты за текущий период (%s) превышают ваш среднемесячный уровень (%s) на %s.",
                            DB.money(currentCatTotal), DB.money(histCatAvgMonthly), DB.money(diff));
                    String reason = String.format(Locale.getDefault(),
                            "За 30 дней в категории «%s» совершено %d покупок на сумму %s. Средний исторический норматив: %s.",
                            category, currentCatCnt, DB.money(currentCatTotal), DB.money(histCatAvgMonthly));
                    String calcExplanation = String.format(Locale.getDefault(),
                            "При умеренном сокращении трат на 20%% потенциальная экономия составит %s × 20%% = %s в месяц (%s в год).",
                            DB.money(currentCatTotal), DB.money(potentialMonthly), DB.money(potentialMonthly * 12));

                    SavingsOpportunity.Priority priority = pctIncrease >= 40.0 ? SavingsOpportunity.Priority.HIGH : SavingsOpportunity.Priority.MEDIUM;
                    SavingsOpportunity.Confidence confidence = histCatTotal3M > 0 ? SavingsOpportunity.Confidence.HIGH : SavingsOpportunity.Confidence.MEDIUM;

                    opportunities.add(new SavingsOpportunity(
                            idCounter++, SavingsOpportunity.Type.CATEGORY_INCREASE, title, desc, category,
                            currentCatTotal, histCatAvgMonthly, potentialMonthly, pctIncrease, currentCatCnt,
                            priority, confidence, reason, calcExplanation, "Текущий месяц"
                    ));
                }
            }

            // 2. TYPE 2: Frequent Small Purchases
            if (currentCatCnt >= 5 && (currentCatTotal / currentCatCnt) <= 600.0) {
                double potentialMonthly = Math.round(currentCatTotal * 0.20);
                String title = String.format(Locale.getDefault(), "Частые мелкие покупки в категории «%s»", category);
                String desc = String.format(Locale.getDefault(),
                        "Совершено %d мелких чеков на общую сумму %s (средний чек: %s).",
                        currentCatCnt, DB.money(currentCatTotal), DB.money(currentCatTotal / currentCatCnt));
                String reason = String.format(Locale.getDefault(),
                        "Множество неболших повседневных трат в сумме составляют ощутимую часть бюджета за месяц.");
                String calcExplanation = String.format(Locale.getDefault(),
                        "Контроль частых мелких трат и сокращение их объема на 20%% освободит %s в месяц (%s в год).",
                        DB.money(potentialMonthly), DB.money(potentialMonthly * 12));

                SavingsOpportunity.Priority priority = currentCatCnt >= 10 ? SavingsOpportunity.Priority.HIGH : SavingsOpportunity.Priority.MEDIUM;

                opportunities.add(new SavingsOpportunity(
                        idCounter++, SavingsOpportunity.Type.FREQUENT_SMALL_PURCHASES, title, desc, category,
                        currentCatTotal, 0, potentialMonthly, 0, currentCatCnt,
                        priority, SavingsOpportunity.Confidence.HIGH, reason, calcExplanation, "Текущий месяц"
                ));
            }

            // 3. TYPE 5: Spending Frequency Increase
            Cursor cCatPrevCount = sdb.rawQuery(
                    "SELECT COUNT(tx.id) FROM tx WHERE " + DB.SQL_EXPENSE_CONDITION + " AND tx.category=? AND tx.date >= ? AND tx.date <= ?" + accFilter,
                    new String[]{category, String.valueOf(prevStartTimestamp), String.valueOf(startTimestamp - 1)});
            cCatPrevCount.moveToFirst();
            int prevCatCnt = cCatPrevCount.getInt(0);
            cCatPrevCount.close();

            if (prevCatCnt >= 2 && currentCatCnt >= (prevCatCnt * 2)) {
                double pctFreqIncrease = ((double) (currentCatCnt - prevCatCnt) / prevCatCnt) * 100.0;
                double potentialMonthly = Math.round((currentCatTotal / currentCatCnt) * (currentCatCnt - prevCatCnt) * 0.30);

                if (potentialMonthly >= 300.0) {
                    String title = String.format(Locale.getDefault(), "Увеличение частоты покупок («%s»)", category);
                    String desc = String.format(Locale.getDefault(),
                            "Количество транзакций выросло с %d в прошлом периоде до %d в текущем (+%.0f%%).",
                            prevCatCnt, currentCatCnt, pctFreqIncrease);
                    String reason = String.format(Locale.getDefault(),
                            "Частота посещений/покупок в категории «%s» выросла более чем в 2 раза.", category);
                    String calcExplanation = String.format(Locale.getDefault(),
                            "Возврат к стандартной частоте покупок позволит сэкономить около %s в месяц.",
                            DB.money(potentialMonthly));

                    opportunities.add(new SavingsOpportunity(
                            idCounter++, SavingsOpportunity.Type.SPENDING_FREQUENCY_INCREASE, title, desc, category,
                            currentCatTotal, 0, potentialMonthly, pctFreqIncrease, currentCatCnt,
                            SavingsOpportunity.Priority.MEDIUM, SavingsOpportunity.Confidence.HIGH, reason, calcExplanation, "Текущий месяц"
                    ));
                }
            }

            // 4. TYPE 7: High Spending Concentration
            if (totalPeriodExpense > 0) {
                double catPctOfTotal = (currentCatTotal / totalPeriodExpense) * 100.0;
                if (catPctOfTotal >= 30.0 && currentCatTotal >= 2000.0) {
                    double potentialMonthly = Math.round(currentCatTotal * 0.15);
                    String title = String.format(Locale.getDefault(), "Высокая концентрация трат: «%s» (%.0f%%)", category, catPctOfTotal);
                    String desc = String.format(Locale.getDefault(),
                            "На категорию «%s» приходится %.0f%% всех ваших расходов за период (%s).",
                            category, catPctOfTotal, DB.money(currentCatTotal));
                    String reason = String.format(Locale.getDefault(),
                            "Категория «%s» доминирует в структуре бюджета за текущий период.", category);
                    String calcExplanation = String.format(Locale.getDefault(),
                            "Даже умеренная оптимизация доминирующей категории на 15%% освободит %s в месяц.",
                            DB.money(potentialMonthly));

                    opportunities.add(new SavingsOpportunity(
                            idCounter++, SavingsOpportunity.Type.HIGH_SPENDING_CONCENTRATION, title, desc, category,
                            currentCatTotal, 0, potentialMonthly, catPctOfTotal, currentCatCnt,
                            SavingsOpportunity.Priority.MEDIUM, SavingsOpportunity.Confidence.HIGH, reason, calcExplanation, "Текущий месяц"
                    ));
                }
            }
        }
        cCatCurrent.close();

        // 5. TYPE 3: Recurring Payments / Subscriptions
        List<RecurringTransaction> recList = db.getAllRecurringTransactions();
        for (RecurringTransaction r : recList) {
            if (r.isActive() && "expense".equalsIgnoreCase(r.getType())) {
                double amount = r.getAmount();
                double annualCost = amount * 12.0;

                String title = String.format(Locale.getDefault(), "Регулярный платёж: «%s»", r.getCategory());
                String desc = String.format(Locale.getDefault(),
                        "Периодическое списание %s (%s). Годовая сумма трат: %s.",
                        DB.money(amount), r.getFrequency(), DB.money(annualCost));
                String reason = String.format(Locale.getDefault(),
                        "Регулярные автосписания создают постоянную фиксированную нагрузку на бюджет.");
                String calcExplanation = String.format(Locale.getDefault(),
                        "Проверьте, используете ли вы этот сервис в полном объёме. Отказ от неиспользуемой подписки сэкономит %s в год.",
                        DB.money(annualCost));

                opportunities.add(new SavingsOpportunity(
                        idCounter++, SavingsOpportunity.Type.RECURRING_SUBSCRIPTION, title, desc, r.getCategory(),
                        amount, 0, amount, 0, 1,
                        SavingsOpportunity.Priority.MEDIUM, SavingsOpportunity.Confidence.HIGH, reason, calcExplanation, "Ежемесячно"
                ));
            }
        }

        // 6. TYPE 8: Budget Overruns
        List<com.andrew.fintrack.Budget> budgets = db.getAllBudgets();
        for (com.andrew.fintrack.Budget b : budgets) {
            if (b.isEnabled() && b.getLimitAmount() > 0) {
                double spent = db.getMonthSpentForBudget(b.getCategory(), b.getAccountId());
                if (spent > b.getLimitAmount()) {
                    double overrun = spent - b.getLimitAmount();
                    double overrunPct = (overrun / b.getLimitAmount()) * 100.0;

                    String title = String.format(Locale.getDefault(), "Превышение бюджета «%s» (+%.0f%%)", b.getCategory(), overrunPct);
                    String desc = String.format(Locale.getDefault(),
                            "Израсходовано %s из установленного лимита %s. Превышение на %s.",
                            DB.money(spent), DB.money(b.getLimitAmount()), DB.money(overrun));
                    String reason = String.format(Locale.getDefault(),
                            "Фактические траты по категории превысили запланированную планку бюджета.");
                    String calcExplanation = String.format(Locale.getDefault(),
                            "Возврат в границы установленного бюджета сэкономит %s за месяц.",
                            DB.money(overrun));

                    opportunities.add(new SavingsOpportunity(
                            idCounter++, SavingsOpportunity.Type.BUDGET_OVERRUN, title, desc, b.getCategory(),
                            spent, b.getLimitAmount(), overrun, overrunPct, 1,
                            SavingsOpportunity.Priority.HIGH, SavingsOpportunity.Confidence.HIGH, reason, calcExplanation, "Текущий месяц"
                    ));
                }
            }
        }

        // 7. TYPE 6: Unusually Large Single Expenses (Z-Score / Median Outliers)
        Cursor cAnom = sdb.rawQuery(
                "SELECT tx.id, tx.amount, tx.category, tx.note, tx.date FROM tx WHERE " + DB.SQL_EXPENSE_CONDITION + " AND tx.date >= ? AND tx.date <= ?" + accFilter + " ORDER BY tx.amount DESC",
                new String[]{String.valueOf(startTimestamp), String.valueOf(endTimestamp)});

        while (cAnom.moveToNext()) {
            long txId = cAnom.getLong(0);
            double amount = cAnom.getDouble(1);
            String category = cAnom.getString(2);
            long date = cAnom.getLong(4);

            Cursor cMed = sdb.rawQuery(
                    "SELECT tx.amount FROM tx WHERE " + DB.SQL_EXPENSE_CONDITION + " AND tx.category=? ORDER BY tx.amount ASC", new String[]{category});
            int count = cMed.getCount();
            if (count >= 3) {
                List<Double> amounts = new ArrayList<>();
                while (cMed.moveToNext()) amounts.add(cMed.getDouble(0));
                double median = amounts.get(count / 2);

                if (median > 0 && amount >= (median * 2.5) && amount >= 1500.0) {
                    double potentialMonthly = Math.round((amount - median) * 0.20);
                    String title = String.format(Locale.getDefault(), "Необычно крупная покупка в «%s»", category);
                    String desc = String.format(Locale.getDefault(),
                            "Операция на сумму %s примерно в %.1f раз выше вашей медианной покупки (%s) в этой категории.",
                            DB.money(amount), (amount / median), DB.money(median));
                    String reason = String.format(Locale.getDefault(),
                            "Разовая крупная транзакция (%s) ощутимо выделяется на фоне привычных чеков.", DB.money(amount));
                    String calcExplanation = String.format(Locale.getDefault(),
                            "Анализ крупной покупки помогает выявить нетипичные расходы.", DB.money(potentialMonthly));

                    opportunities.add(new SavingsOpportunity(
                            idCounter++, SavingsOpportunity.Type.UNUSUALLY_LARGE_EXPENSE, title, desc, category,
                            amount, median, potentialMonthly, (amount / median * 100), 1,
                            SavingsOpportunity.Priority.HIGH, SavingsOpportunity.Confidence.MEDIUM, reason, calcExplanation, DB.date(date)
                    ));
                }
            }
            cMed.close();
        }
        cAnom.close();

        // Sort opportunities by Priority and Potential Monthly Saving
        Collections.sort(opportunities, (o1, o2) -> {
            int pComp = o1.getPriority().compareTo(o2.getPriority());
            if (pComp != 0) return pComp;
            return Double.compare(o2.getPotentialMonthlySaving(), o1.getPotentialMonthlySaving());
        });

        return opportunities;
    }

    // Non-Overlapping Conservative Potential Calculation across categories
    public static double calculateTotalMonthlyPotential(List<SavingsOpportunity> opportunities) {
        if (opportunities == null || opportunities.isEmpty()) {
            return 0.0;
        }

        Map<String, Double> categoryMaxPotentialMap = new HashMap<>();

        for (SavingsOpportunity opp : opportunities) {
            String cat = opp.getCategory();
            double pot = opp.getPotentialMonthlySaving();

            if (!categoryMaxPotentialMap.containsKey(cat) || pot > categoryMaxPotentialMap.get(cat)) {
                categoryMaxPotentialMap.put(cat, pot);
            }
        }

        double total = 0.0;
        for (Double val : categoryMaxPotentialMap.values()) {
            total += val;
        }

        return Math.round(total);
    }
}
