package com.andrew.fintrack;

import android.content.Intent;
import android.database.Cursor;
import android.graphics.Typeface;
import android.os.Bundle;
import android.view.Gravity;
import android.widget.ArrayAdapter;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;

import com.google.android.material.appbar.MaterialToolbar;
import com.google.android.material.progressindicator.LinearProgressIndicator;
import com.google.android.material.textfield.MaterialAutoCompleteTextView;
import com.google.android.material.textview.MaterialTextView;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

public class AnalysisActivity extends AppCompatActivity {
    private static final String[] TIMEFRAMES = {
            "Текущий месяц",
            "Прошлый месяц",
            "Последние 3 месяца",
            "Последние 6 месяцев",
            "Текущий год"
    };

    private DB db;
    private MaterialAutoCompleteTextView timeframeSpinner, accountFilterSpinner;
    private TextView tvAnalyticsIncome, tvAnalyticsExpense, tvAnalyticsNet;
    private TextView tvAnalyticsDailyAvg, tvAnalyticsLargestCat, tvAnalyticsLargestExp, advice;
    private LinearLayout trendChartContainer, spendingTypeContainer, categories;

    private List<Account> accountsList = new ArrayList<>();
    private long selectedAccountId = 0; // 0 means all accounts
    private int selectedTimeframeIndex = 0; // 0 = current month

    private final SimpleDateFormat monthNameFormat = new SimpleDateFormat("LLL yyyy", Locale.getDefault());

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_analysis);

        db = new DB(this);

        MaterialToolbar toolbar = findViewById(R.id.toolbar);
        toolbar.setNavigationOnClickListener(v -> finish());

        findViewById(R.id.btnOpenMoneyFlow).setOnClickListener(v ->
                startActivity(new Intent(this, MoneyFlowActivity.class)));

        timeframeSpinner = findViewById(R.id.timeframeSpinner);
        accountFilterSpinner = findViewById(R.id.accountFilterSpinner);

        tvAnalyticsIncome = findViewById(R.id.tvAnalyticsIncome);
        tvAnalyticsExpense = findViewById(R.id.tvAnalyticsExpense);
        tvAnalyticsNet = findViewById(R.id.tvAnalyticsNet);
        tvAnalyticsDailyAvg = findViewById(R.id.tvAnalyticsDailyAvg);
        tvAnalyticsLargestCat = findViewById(R.id.tvAnalyticsLargestCat);
        tvAnalyticsLargestExp = findViewById(R.id.tvAnalyticsLargestExp);

        trendChartContainer = findViewById(R.id.trendChartContainer);
        spendingTypeContainer = findViewById(R.id.spendingTypeContainer);
        categories = findViewById(R.id.categories);
        advice = findViewById(R.id.advice);

        setupFilters();
    }

    @Override
    protected void onResume() {
        super.onResume();
        refresh();
    }

    private void setupFilters() {
        ArrayAdapter<String> tfAdapter = new ArrayAdapter<>(
                this, android.R.layout.simple_dropdown_item_1line, TIMEFRAMES);
        timeframeSpinner.setAdapter(tfAdapter);
        timeframeSpinner.setText(TIMEFRAMES[0], false);

        timeframeSpinner.setOnItemClickListener((parent, view, position, id) -> {
            selectedTimeframeIndex = position;
            refresh();
        });

        accountsList = db.getAllAccounts();
        List<String> accNames = new ArrayList<>();
        accNames.add("Все счета");
        for (Account a : accountsList) {
            accNames.add(a.getName());
        }

        ArrayAdapter<String> accAdapter = new ArrayAdapter<>(
                this, android.R.layout.simple_dropdown_item_1line, accNames);
        accountFilterSpinner.setAdapter(accAdapter);
        accountFilterSpinner.setText("Все счета", false);

        accountFilterSpinner.setOnItemClickListener((parent, view, position, id) -> {
            if (position == 0) {
                selectedAccountId = 0;
            } else if (position - 1 < accountsList.size()) {
                selectedAccountId = accountsList.get(position - 1).getId();
            }
            refresh();
        });
    }

    private void refresh() {
        long[] range = getTimeframeRange(selectedTimeframeIndex);
        long start = range[0];
        long end = range[1];

        // 1. Key Metrics Overview
        AnalyticsSummary summary = db.getAnalyticsSummary(start, end, selectedAccountId);
        tvAnalyticsIncome.setText("+ " + DB.money(summary.getTotalIncome()));
        tvAnalyticsExpense.setText("− " + DB.money(summary.getTotalExpense()));

        double net = summary.getNetResult();
        tvAnalyticsNet.setText(DB.money(net));
        tvAnalyticsNet.setTextColor(ContextCompat.getColor(this, net >= 0 ? R.color.green : R.color.expense_red));

        tvAnalyticsDailyAvg.setText(DB.money(summary.getAvgDailySpending()) + "/день");

        if (summary.getLargestCategoryAmount() > 0) {
            tvAnalyticsLargestCat.setText(summary.getLargestCategoryName() + " (" + DB.money(summary.getLargestCategoryAmount()) + ")");
        } else {
            tvAnalyticsLargestCat.setText("—");
        }

        if (summary.getLargestExpenseAmount() > 0) {
            tvAnalyticsLargestExp.setText(summary.getLargestExpenseCategory() + " (" + DB.money(summary.getLargestExpenseAmount()) + ")");
        } else {
            tvAnalyticsLargestExp.setText("—");
        }

        // 2. Monthly Trend Chart
        renderMonthlyTrend(selectedTimeframeIndex);

        // 3. Smart Spending Classification
        renderSpendingTypes(start, end, summary.getTotalExpense());

        // 4. Category Breakdown
        renderCategories(start, end, summary.getTotalExpense());
    }

    private long[] getTimeframeRange(int timeframeIndex) {
        Calendar cal = Calendar.getInstance();
        long end = cal.getTimeInMillis();

        cal.set(Calendar.HOUR_OF_DAY, 0);
        cal.set(Calendar.MINUTE, 0);
        cal.set(Calendar.SECOND, 0);
        cal.set(Calendar.MILLISECOND, 0);

        long start;

        switch (timeframeIndex) {
            case 1: // Previous month
                cal.add(Calendar.MONTH, -1);
                cal.set(Calendar.DAY_OF_MONTH, 1);
                start = cal.getTimeInMillis();

                cal.set(Calendar.DAY_OF_MONTH, cal.getActualMaximum(Calendar.DAY_OF_MONTH));
                cal.set(Calendar.HOUR_OF_DAY, 23);
                cal.set(Calendar.MINUTE, 59);
                cal.set(Calendar.SECOND, 59);
                end = cal.getTimeInMillis();
                break;
            case 2: // Last 3 months
                cal.add(Calendar.MONTH, -2);
                cal.set(Calendar.DAY_OF_MONTH, 1);
                start = cal.getTimeInMillis();
                break;
            case 3: // Last 6 months
                cal.add(Calendar.MONTH, -5);
                cal.set(Calendar.DAY_OF_MONTH, 1);
                start = cal.getTimeInMillis();
                break;
            case 4: // Current year
                cal.set(Calendar.DAY_OF_YEAR, 1);
                start = cal.getTimeInMillis();
                break;
            case 0: // Current month
            default:
                cal.set(Calendar.DAY_OF_MONTH, 1);
                start = cal.getTimeInMillis();
                break;
        }

        return new long[]{start, end};
    }

    private void renderMonthlyTrend(int timeframeIndex) {
        trendChartContainer.removeAllViews();

        int monthsCount = 3;
        if (timeframeIndex == 3) monthsCount = 6;
        if (timeframeIndex == 4) monthsCount = 12;

        Calendar cal = Calendar.getInstance();
        cal.set(Calendar.DAY_OF_MONTH, 1);
        cal.set(Calendar.HOUR_OF_DAY, 0);
        cal.set(Calendar.MINUTE, 0);
        cal.set(Calendar.SECOND, 0);
        cal.set(Calendar.MILLISECOND, 0);

        List<String> monthNames = new ArrayList<>();
        List<Double> monthExpenses = new ArrayList<>();
        double maxMonthExp = 1.0;

        for (int i = monthsCount - 1; i >= 0; i--) {
            Calendar mCal = (Calendar) cal.clone();
            mCal.add(Calendar.MONTH, -i);

            long mStart = mCal.getTimeInMillis();
            mCal.set(Calendar.DAY_OF_MONTH, mCal.getActualMaximum(Calendar.DAY_OF_MONTH));
            mCal.set(Calendar.HOUR_OF_DAY, 23);
            mCal.set(Calendar.MINUTE, 59);
            mCal.set(Calendar.SECOND, 59);
            long mEnd = mCal.getTimeInMillis();

            AnalyticsSummary mSummary = db.getAnalyticsSummary(mStart, mEnd, selectedAccountId);
            double exp = mSummary.getTotalExpense();

            String mLabel = monthNameFormat.format(mCal.getTime());
            mLabel = mLabel.substring(0, 1).toUpperCase(Locale.getDefault()) + mLabel.substring(1);

            monthNames.add(mLabel);
            monthExpenses.add(exp);

            if (exp > maxMonthExp) {
                maxMonthExp = exp;
            }
        }

        for (int i = 0; i < monthNames.size(); i++) {
            String label = monthNames.get(i);
            double val = monthExpenses.get(i);
            int percent = (int) Math.round(val / maxMonthExp * 100);

            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.VERTICAL);
            row.setPadding(0, 6, 0, 10);

            LinearLayout labelRow = new LinearLayout(this);
            labelRow.setOrientation(LinearLayout.HORIZONTAL);

            MaterialTextView nameText = new MaterialTextView(this);
            nameText.setText(label);
            nameText.setTextSize(14);
            nameText.setTypeface(null, Typeface.BOLD);
            nameText.setTextColor(ContextCompat.getColor(this, R.color.text));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1.0f);
            nameText.setLayoutParams(lp);

            MaterialTextView valText = new MaterialTextView(this);
            valText.setText(DB.money(val));
            valText.setTextSize(14);
            valText.setTextColor(ContextCompat.getColor(this, R.color.text));

            labelRow.addView(nameText);
            labelRow.addView(valText);
            row.addView(labelRow);

            LinearProgressIndicator bar = new LinearProgressIndicator(this);
            LinearLayout.LayoutParams barLp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            barLp.setMargins(0, 6, 0, 0);
            bar.setLayoutParams(barLp);
            bar.setTrackCornerRadius(4);
            bar.setTrackThickness(8);
            bar.setMax(100);
            bar.setProgress(Math.max(2, percent));
            row.addView(bar);

            trendChartContainer.addView(row);
        }
    }

    private void renderSpendingTypes(long start, long end, double totalExpense) {
        spendingTypeContainer.removeAllViews();
        Cursor c = db.getSpendingTypeTotals(start, end, selectedAccountId);

        Map<String, Double> typeMap = new HashMap<>();
        typeMap.put("Необходимые", 0.0);
        typeMap.put("Желания", 0.0);
        typeMap.put("Импульсивные", 0.0);
        typeMap.put("Регулярные", 0.0);

        while (c.moveToNext()) {
            String stype = c.getString(0);
            double amt = c.getDouble(1);
            typeMap.put(stype, amt);
        }
        c.close();

        Double necObj = typeMap.get("Необходимые");
        Double wantsObj = typeMap.get("Желания");
        Double impObj = typeMap.get("Импульсивные");
        Double recObj = typeMap.get("Регулярные");

        double necessary = necObj != null ? necObj : 0.0;
        double wants = wantsObj != null ? wantsObj : 0.0;
        double impulse = impObj != null ? impObj : 0.0;
        double recurring = recObj != null ? recObj : 0.0;

        double essentialSpending = necessary + recurring;
        double flexibleSpending = wants + impulse;

        String[] order = {"Необходимые", "Желания", "Импульсивные", "Регулярные"};

        for (String stype : order) {
            Double valObj = typeMap.get(stype);
            double val = valObj != null ? valObj : 0.0;
            int percent = totalExpense > 0 ? (int) Math.round(val / totalExpense * 100) : 0;

            LinearLayout itemContainer = new LinearLayout(this);
            itemContainer.setOrientation(LinearLayout.VERTICAL);
            itemContainer.setPadding(0, 6, 0, 12);

            LinearLayout textRow = new LinearLayout(this);
            textRow.setOrientation(LinearLayout.HORIZONTAL);

            MaterialTextView nameText = new MaterialTextView(this);
            nameText.setText(stype);
            nameText.setTextSize(14);
            nameText.setTypeface(null, Typeface.BOLD);
            nameText.setTextColor(ContextCompat.getColor(this, R.color.text));
            LinearLayout.LayoutParams nameParams = new LinearLayout.LayoutParams(
                    0, LinearLayout.LayoutParams.WRAP_CONTENT, 1.0f);
            nameText.setLayoutParams(nameParams);

            MaterialTextView valText = new MaterialTextView(this);
            valText.setText(DB.money(val) + " (" + percent + "%)");
            valText.setTextSize(14);
            valText.setTextColor(ContextCompat.getColor(this, R.color.text));

            textRow.addView(nameText);
            textRow.addView(valText);
            itemContainer.addView(textRow);

            LinearProgressIndicator progressIndicator = new LinearProgressIndicator(this);
            LinearLayout.LayoutParams progressParams = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            progressParams.setMargins(0, 6, 0, 0);
            progressIndicator.setLayoutParams(progressParams);
            progressIndicator.setTrackCornerRadius(4);
            progressIndicator.setTrackThickness(6);
            progressIndicator.setMax(100);
            progressIndicator.setProgress(percent);
            itemContainer.addView(progressIndicator);

            spendingTypeContainer.addView(itemContainer);
        }

        int flexPercent = totalExpense > 0 ? (int) Math.round(flexibleSpending / totalExpense * 100) : 0;
        int essentialPercent = totalExpense > 0 ? (int) Math.round(essentialSpending / totalExpense * 100) : 0;

        StringBuilder msg = new StringBuilder();
        msg.append("📊 Оценка структуры расходов за выбранный период:\n")
                .append("• Обязательные / Базовые расходы: ").append(DB.money(essentialSpending)).append(" (").append(essentialPercent).append("%)\n")
                .append("• Гибкие расходы (Желания + Импульсивные): ").append(DB.money(flexibleSpending)).append(" (").append(flexPercent).append("%)\n\n");

        if (flexibleSpending > 0) {
            msg.append("💡 Гибкие расходы представляют собой область, где возможна оптимизация бюджета без влияния на базовые потребности.");
        } else {
            msg.append("👍 За выбранный период гибких и спонтанных трат не зафиксировано.");
        }

        advice.setText(msg.toString());
    }

    private void renderCategories(long start, long end, double totalExpense) {
        categories.removeAllViews();
        Cursor c = db.getCategoryBreakdown(start, end, selectedAccountId);

        if (c.getCount() == 0) {
            MaterialTextView emptyView = new MaterialTextView(this);
            emptyView.setText("За выбранный период расходов пока не зафиксировано.");
            emptyView.setTextColor(ContextCompat.getColor(this, R.color.muted));
            emptyView.setTextSize(14);
            emptyView.setGravity(Gravity.CENTER);
            categories.addView(emptyView);
        } else {
            while (c.moveToNext()) {
                String name = c.getString(0);
                double val = c.getDouble(1);

                int percent = totalExpense > 0 ? (int) Math.round(val / totalExpense * 100) : 0;

                LinearLayout itemContainer = new LinearLayout(this);
                itemContainer.setOrientation(LinearLayout.VERTICAL);
                itemContainer.setPadding(0, 6, 0, 14);

                LinearLayout textRow = new LinearLayout(this);
                textRow.setOrientation(LinearLayout.HORIZONTAL);

                MaterialTextView categoryText = new MaterialTextView(this);
                categoryText.setText(name);
                categoryText.setTextSize(15);
                categoryText.setTypeface(null, Typeface.BOLD);
                categoryText.setTextColor(ContextCompat.getColor(this, R.color.text));
                LinearLayout.LayoutParams nameParams = new LinearLayout.LayoutParams(
                        0, LinearLayout.LayoutParams.WRAP_CONTENT, 1.0f);
                categoryText.setLayoutParams(nameParams);

                MaterialTextView valText = new MaterialTextView(this);
                valText.setText(DB.money(val) + " (" + percent + "%)");
                valText.setTextSize(15);
                valText.setTextColor(ContextCompat.getColor(this, R.color.text));

                textRow.addView(categoryText);
                textRow.addView(valText);
                itemContainer.addView(textRow);

                LinearProgressIndicator progressIndicator = new LinearProgressIndicator(this);
                LinearLayout.LayoutParams progressParams = new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
                progressParams.setMargins(0, 6, 0, 0);
                progressIndicator.setLayoutParams(progressParams);
                progressIndicator.setTrackCornerRadius(4);
                progressIndicator.setTrackThickness(6);
                progressIndicator.setMax(100);
                progressIndicator.setProgress(percent);
                itemContainer.addView(progressIndicator);

                categories.addView(itemContainer);
            }
        }
        c.close();
    }
}
