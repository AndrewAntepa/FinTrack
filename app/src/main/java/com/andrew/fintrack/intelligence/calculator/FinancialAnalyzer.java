package com.andrew.fintrack.intelligence.calculator;

import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;

import com.andrew.fintrack.DB;
import com.andrew.fintrack.RecurringTransaction;
import com.andrew.fintrack.intelligence.model.AnomalousExpense;
import com.andrew.fintrack.intelligence.model.CategoryStat;
import com.andrew.fintrack.intelligence.model.FinancialAnalysis;
import com.andrew.fintrack.intelligence.model.MonthlyTrendStat;
import com.andrew.fintrack.intelligence.model.PeriodComparisonStat;
import com.andrew.fintrack.intelligence.model.RecurringStat;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

public class FinancialAnalyzer {

    public static FinancialAnalysis analyze(DB db, long startTimestamp, long endTimestamp, long accountId) {
        SQLiteDatabase sdb = db.getReadableDatabase();
        String accFilter = accountId > 0 ? " AND tx.account_id = " + accountId : "";

        // 1. Total Income & Total Expenses
        Cursor cInc = sdb.rawQuery(
                "SELECT COALESCE(SUM(tx.amount), 0), COUNT(tx.id) FROM tx WHERE tx.type='income' AND tx.date >= ? AND tx.date <= ?" + accFilter,
                new String[]{String.valueOf(startTimestamp), String.valueOf(endTimestamp)});
        cInc.moveToFirst();
        double totalIncome = cInc.getDouble(0);
        int incTxCount = cInc.getInt(1);
        cInc.close();

        Cursor cExp = sdb.rawQuery(
                "SELECT COALESCE(SUM(tx.amount), 0), COUNT(tx.id) FROM tx WHERE " + DB.SQL_EXPENSE_CONDITION + " AND tx.date >= ? AND tx.date <= ?" + accFilter,
                new String[]{String.valueOf(startTimestamp), String.valueOf(endTimestamp)});
        cExp.moveToFirst();
        double totalExpenses = cExp.getDouble(0);
        int expTxCount = cExp.getInt(1);
        cExp.close();

        int totalTxCount = incTxCount + expTxCount;
        boolean hasSufficientData = totalTxCount > 0;

        double netBalance = totalIncome - totalExpenses;
        double savingsRate = totalIncome > 0 ? Math.max(0, ((totalIncome - totalExpenses) / totalIncome) * 100.0) : 0.0;

        // Days in period
        long diffMillis = Math.max(1, endTimestamp - startTimestamp);
        double daysInPeriod = Math.max(1.0, Math.ceil(diffMillis / (1000.0 * 60 * 60 * 24)));
        double avgDailySpending = totalExpenses / daysInPeriod;

        // 2. Month-over-Month Comparison
        long periodDuration = endTimestamp - startTimestamp;
        long prevStartTimestamp = Math.max(0, startTimestamp - periodDuration);
        long prevEndTimestamp = startTimestamp - 1;

        Cursor cPrevExp = sdb.rawQuery(
                "SELECT COALESCE(SUM(tx.amount), 0) FROM tx WHERE " + DB.SQL_EXPENSE_CONDITION + " AND tx.date >= ? AND tx.date <= ?" + accFilter,
                new String[]{String.valueOf(prevStartTimestamp), String.valueOf(prevEndTimestamp)});
        cPrevExp.moveToFirst();
        double previousExpenses = cPrevExp.getDouble(0);
        cPrevExp.close();

        double momPercentChange = 0.0;
        if (previousExpenses > 0) {
            momPercentChange = ((totalExpenses - previousExpenses) / previousExpenses) * 100.0;
        }

        String trendDirection = "stable";
        if (momPercentChange > 5.0) trendDirection = "increasing";
        else if (momPercentChange < -5.0) trendDirection = "decreasing";

        PeriodComparisonStat periodComparison = new PeriodComparisonStat(
                totalExpenses, previousExpenses, momPercentChange, trendDirection
        );

        // 3. Category Stats with MoM change
        List<CategoryStat> topCategories = new ArrayList<>();
        Cursor cCat = sdb.rawQuery(
                "SELECT tx.category, SUM(tx.amount) AS cat_total, COUNT(tx.id) AS cat_cnt FROM tx " +
                        "WHERE " + DB.SQL_EXPENSE_CONDITION + " AND tx.date >= ? AND tx.date <= ?" + accFilter +
                        " GROUP BY tx.category ORDER BY cat_total DESC",
                new String[]{String.valueOf(startTimestamp), String.valueOf(endTimestamp)});

        while (cCat.moveToNext()) {
            String catName = cCat.getString(0);
            double catAmount = cCat.getDouble(1);
            int catCnt = cCat.getInt(2);
            double pctShare = totalExpenses > 0 ? (catAmount / totalExpenses * 100.0) : 0.0;

            // Previous period amount for this category
            Cursor cPrevCat = sdb.rawQuery(
                    "SELECT COALESCE(SUM(tx.amount), 0) FROM tx WHERE " + DB.SQL_EXPENSE_CONDITION + " AND tx.category = ? AND tx.date >= ? AND tx.date <= ?" + accFilter,
                    new String[]{catName, String.valueOf(prevStartTimestamp), String.valueOf(prevEndTimestamp)});
            cPrevCat.moveToFirst();
            double prevCatAmt = cPrevCat.getDouble(0);
            cPrevCat.close();

            double catMomChange = prevCatAmt > 0 ? ((catAmount - prevCatAmt) / prevCatAmt * 100.0) : 0.0;
            topCategories.add(new CategoryStat(catName, catAmount, pctShare, catCnt, catMomChange));
        }
        cCat.close();

        // 4. Anomaly Detection (Unusual Expenses)
        List<AnomalousExpense> unusualTransactions = new ArrayList<>();
        Map<String, double[]> categoryStatsMap = new HashMap<>(); // [mean, stdDev]

        Cursor cAllCats = sdb.rawQuery(
                "SELECT tx.category, AVG(tx.amount), COUNT(tx.id) FROM tx WHERE " + DB.SQL_EXPENSE_CONDITION + accFilter + " GROUP BY tx.category", null);
        while (cAllCats.moveToNext()) {
            String cat = cAllCats.getString(0);
            double mean = cAllCats.getDouble(1);
            int cnt = cAllCats.getInt(2);

            if (cnt >= 2) {
                Cursor cVar = sdb.rawQuery(
                        "SELECT tx.amount FROM tx WHERE " + DB.SQL_EXPENSE_CONDITION + " AND tx.category = ?" + accFilter, new String[]{cat});
                double sumSqDiff = 0;
                while (cVar.moveToNext()) {
                    double a = cVar.getDouble(0);
                    sumSqDiff += Math.pow(a - mean, 2);
                }
                cVar.close();
                double stdDev = Math.sqrt(sumSqDiff / cnt);
                categoryStatsMap.put(cat, new double[]{mean, stdDev});
            } else {
                categoryStatsMap.put(cat, new double[]{mean, mean * 0.5});
            }
        }
        cAllCats.close();

        Cursor cCurrTx = sdb.rawQuery(
                "SELECT tx.id, tx.amount, tx.category, tx.note, tx.date FROM tx WHERE " + DB.SQL_EXPENSE_CONDITION + " AND tx.date >= ? AND tx.date <= ?" + accFilter + " ORDER BY tx.amount DESC",
                new String[]{String.valueOf(startTimestamp), String.valueOf(endTimestamp)});

        while (cCurrTx.moveToNext()) {
            long txId = cCurrTx.getLong(0);
            double amount = cCurrTx.getDouble(1);
            String category = cCurrTx.getString(2);
            String note = cCurrTx.getString(3);
            long date = cCurrTx.getLong(4);

            double[] stats = categoryStatsMap.get(category);
            if (stats != null && stats[0] > 0) {
                double mean = stats[0];
                double stdDev = stats[1];

                boolean isAnomaly = false;
                double multiplier = amount / mean;

                if (multiplier >= 2.0 || (stdDev > 0 && (amount - mean) / stdDev >= 2.0)) {
                    isAnomaly = true;
                }

                if (isAnomaly) {
                    String reason = String.format(Locale.getDefault(),
                            "Сумма %.2f ₽ в %.1f раз выше среднего уровня (%.2f ₽) в категории «%s».",
                            amount, multiplier, mean, category);
                    unusualTransactions.add(new AnomalousExpense(txId, amount, category, note, date, multiplier, reason));
                }
            }
        }
        cCurrTx.close();

        // 5. Recurring Expenses Stat
        List<RecurringStat> recurringExpenses = new ArrayList<>();
        List<RecurringTransaction> recList = db.getAllRecurringTransactions();
        Map<String, Double> recCatMap = new HashMap<>();
        Map<String, Integer> recCatCount = new HashMap<>();

        for (RecurringTransaction r : recList) {
            if (r.isActive() && "expense".equalsIgnoreCase(r.getType())) {
                String cat = r.getCategory();
                double currentVal = recCatMap.containsKey(cat) ? recCatMap.get(cat) : 0.0;
                int currentCnt = recCatCount.containsKey(cat) ? recCatCount.get(cat) : 0;

                recCatMap.put(cat, currentVal + r.getAmount());
                recCatCount.put(cat, currentCnt + 1);
            }
        }

        for (Map.Entry<String, Double> entry : recCatMap.entrySet()) {
            recurringExpenses.add(new RecurringStat(
                    entry.getKey(), entry.getValue(), "Ежемесячно", recCatCount.get(entry.getKey())
            ));
        }

        // 6. Monthly Trend Stats over Past 6 Months
        List<MonthlyTrendStat> monthlyTrend = new ArrayList<>();
        SimpleDateFormat monthSdf = new SimpleDateFormat("LLL", Locale.getDefault());
        Calendar cal = Calendar.getInstance();
        cal.setTimeInMillis(endTimestamp);

        double total6MonthExp = 0;
        int validMonths = 0;

        for (int i = 5; i >= 0; i--) {
            Calendar mCal = (Calendar) cal.clone();
            mCal.add(Calendar.MONTH, -i);
            mCal.set(Calendar.DAY_OF_MONTH, 1);
            mCal.set(Calendar.HOUR_OF_DAY, 0);
            mCal.set(Calendar.MINUTE, 0);
            mCal.set(Calendar.SECOND, 0);

            long mStart = mCal.getTimeInMillis();

            mCal.set(Calendar.DAY_OF_MONTH, mCal.getActualMaximum(Calendar.DAY_OF_MONTH));
            mCal.set(Calendar.HOUR_OF_DAY, 23);
            mCal.set(Calendar.MINUTE, 59);
            mCal.set(Calendar.SECOND, 59);

            long mEnd = mCal.getTimeInMillis();

            Cursor cMInc = sdb.rawQuery(
                    "SELECT COALESCE(SUM(tx.amount), 0) FROM tx WHERE tx.type='income' AND tx.date >= ? AND tx.date <= ?" + accFilter,
                    new String[]{String.valueOf(mStart), String.valueOf(mEnd)});
            cMInc.moveToFirst();
            double mInc = cMInc.getDouble(0);
            cMInc.close();

            Cursor cMExp = sdb.rawQuery(
                    "SELECT COALESCE(SUM(tx.amount), 0) FROM tx WHERE " + DB.SQL_EXPENSE_CONDITION + " AND tx.date >= ? AND tx.date <= ?" + accFilter,
                    new String[]{String.valueOf(mStart), String.valueOf(mEnd)});
            cMExp.moveToFirst();
            double mExp = cMExp.getDouble(0);
            cMExp.close();

            String mLabel = monthSdf.format(mCal.getTime());
            mLabel = mLabel.substring(0, 1).toUpperCase(Locale.getDefault()) + mLabel.substring(1);

            monthlyTrend.add(new MonthlyTrendStat(mLabel, mInc, mExp, mInc - mExp));

            if (mExp > 0) {
                total6MonthExp += mExp;
                validMonths++;
            }
        }

        double avgMonthlySpending = validMonths > 0 ? (total6MonthExp / validMonths) : totalExpenses;

        String dataNote = hasSufficientData ?
                "Расчёт выполнен на основе " + totalTxCount + " операций." :
                "Недостаточно данных для полного глубокого анализа.";

        return new FinancialAnalysis(
                totalIncome, totalExpenses, netBalance, savingsRate,
                avgDailySpending, avgMonthlySpending, topCategories,
                unusualTransactions, recurringExpenses, periodComparison,
                monthlyTrend, totalTxCount, hasSufficientData, dataNote
        );
    }
}
