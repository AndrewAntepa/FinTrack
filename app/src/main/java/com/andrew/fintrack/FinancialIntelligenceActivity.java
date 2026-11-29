package com.andrew.fintrack;

import android.graphics.Typeface;
import android.os.Bundle;
import android.view.View;
import android.widget.ArrayAdapter;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;

import com.andrew.fintrack.intelligence.calculator.FinancialAnalyzer;
import com.andrew.fintrack.intelligence.model.AnomalousExpense;
import com.andrew.fintrack.intelligence.model.CategoryStat;
import com.andrew.fintrack.intelligence.model.FinancialAnalysis;
import com.andrew.fintrack.intelligence.model.FinancialInsights;
import com.andrew.fintrack.intelligence.model.Insight;
import com.andrew.fintrack.intelligence.model.MonthlyTrendStat;
import com.andrew.fintrack.intelligence.model.Recommendation;
import com.andrew.fintrack.intelligence.model.RecurringStat;
import com.andrew.fintrack.intelligence.service.FinancialAnalysisService;
import com.andrew.fintrack.intelligence.service.LocalFinancialAnalysisService;
import com.google.android.material.appbar.MaterialToolbar;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.card.MaterialCardView;
import com.google.android.material.progressindicator.LinearProgressIndicator;
import com.google.android.material.textfield.MaterialAutoCompleteTextView;
import com.google.android.material.textview.MaterialTextView;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.List;
import java.util.Locale;

public class FinancialIntelligenceActivity extends AppCompatActivity {
    private static final String[] TIMEFRAMES = {
            "Текущий месяц",
            "Прошлый месяц",
            "Последние 3 месяца",
            "Последние 6 месяцев",
            "Текущий год"
    };

    private DB db;
    private FinancialAnalysisService analysisService;

    private MaterialAutoCompleteTextView timeframeSpinner, accountSpinner;
    private MaterialButton btnAnalyze;
    private View loadingIndicator;

    private TextView tvIncome, tvExpense, tvNetBalance, tvSavingsRate;
    private LinearLayout chartTrendContainer, categoryContainer, aiInsightsContainer, recommendationsContainer, anomaliesContainer;

    private List<Account> accountsList = new ArrayList<>();
    private long selectedAccountId = 0; // 0 = all accounts
    private int selectedTimeframeIndex = 0; // 0 = current month
    private boolean isAnalyzing = false;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_financial_intelligence);

        db = new DB(this);
        analysisService = new LocalFinancialAnalysisService();

        MaterialToolbar toolbar = findViewById(R.id.toolbar);
        toolbar.setNavigationOnClickListener(v -> finish());

        timeframeSpinner = findViewById(R.id.timeframeSpinner);
        accountSpinner = findViewById(R.id.accountSpinner);
        btnAnalyze = findViewById(R.id.btnAnalyze);
        loadingIndicator = findViewById(R.id.loadingIndicator);

        tvIncome = findViewById(R.id.tvIncome);
        tvExpense = findViewById(R.id.tvExpense);
        tvNetBalance = findViewById(R.id.tvNetBalance);
        tvSavingsRate = findViewById(R.id.tvSavingsRate);

        chartTrendContainer = findViewById(R.id.chartTrendContainer);
        categoryContainer = findViewById(R.id.categoryContainer);
        aiInsightsContainer = findViewById(R.id.aiInsightsContainer);
        recommendationsContainer = findViewById(R.id.recommendationsContainer);
        anomaliesContainer = findViewById(R.id.anomaliesContainer);

        setupFilters();

        btnAnalyze.setOnClickListener(v -> runAnalysis());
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
        accountSpinner.setAdapter(accAdapter);
        accountSpinner.setText("Все счета", false);

        accountSpinner.setOnItemClickListener((parent, view, position, id) -> {
            if (position == 0) {
                selectedAccountId = 0;
            } else if (position - 1 < accountsList.size()) {
                selectedAccountId = accountsList.get(position - 1).getId();
            }
            refresh();
        });
    }

    private void refresh() {
        if (isAnalyzing) return;
        runAnalysis();
    }

    private void runAnalysis() {
        if (isAnalyzing) return;

        isAnalyzing = true;
        btnAnalyze.setEnabled(false);
        loadingIndicator.setVisibility(View.VISIBLE);

        long[] range = getTimeframeRange(selectedTimeframeIndex);
        long start = range[0];
        long end = range[1];

        // 1. Local Deterministic Analysis (Objective Metrics)
        FinancialAnalysis analysis = FinancialAnalyzer.analyze(db, start, end, selectedAccountId);

        renderOverview(analysis);
        renderTrendChart(analysis.getMonthlyTrend());
        renderTopCategories(analysis.getTopCategories());
        renderAnomaliesAndRecurring(analysis);

        // 2. Local Financial Insights Generation (Async)
        new Thread(() -> {
            try {
                FinancialInsights insights = analysisService.generateInsights(analysis);
                runOnUiThread(() -> {
                    renderFinancialInsights(insights);
                    finishAnalysis();
                });
            } catch (Exception e) {
                runOnUiThread(() -> {
                    FinancialInsights fallback = new LocalFinancialAnalysisService().generateInsights(analysis);
                    renderFinancialInsights(fallback);
                    finishAnalysis();
                });
            }
        }).start();
    }

    private void finishAnalysis() {
        isAnalyzing = false;
        btnAnalyze.setEnabled(true);
        loadingIndicator.setVisibility(View.GONE);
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

    private void renderOverview(FinancialAnalysis analysis) {
        tvIncome.setText("+ " + DB.money(analysis.getTotalIncome()));
        tvExpense.setText("− " + DB.money(analysis.getTotalExpenses()));

        double net = analysis.getNetBalance();
        tvNetBalance.setText(DB.money(net));
        tvNetBalance.setTextColor(ContextCompat.getColor(this, net >= 0 ? R.color.green : R.color.expense_red));

        tvSavingsRate.setText(String.format(Locale.getDefault(), "%.1f%%", analysis.getSavingsRate()));
    }

    private void renderTrendChart(List<MonthlyTrendStat> trendStats) {
        chartTrendContainer.removeAllViews();

        if (trendStats == null || trendStats.isEmpty()) {
            MaterialTextView emptyView = new MaterialTextView(this);
            emptyView.setText("За выбранный период данных не найдено.");
            emptyView.setTextColor(ContextCompat.getColor(this, R.color.muted));
            chartTrendContainer.addView(emptyView);
            return;
        }

        double maxExp = 1.0;
        for (MonthlyTrendStat m : trendStats) {
            if (m.getExpense() > maxExp) maxExp = m.getExpense();
        }

        for (MonthlyTrendStat m : trendStats) {
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.VERTICAL);
            row.setPadding(0, 4, 0, 8);

            LinearLayout labelRow = new LinearLayout(this);
            labelRow.setOrientation(LinearLayout.HORIZONTAL);

            MaterialTextView nameText = new MaterialTextView(this);
            nameText.setText(m.getMonthLabel());
            nameText.setTextSize(13);
            nameText.setTypeface(null, Typeface.BOLD);
            nameText.setTextColor(ContextCompat.getColor(this, R.color.text));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1.0f);
            nameText.setLayoutParams(lp);

            MaterialTextView valText = new MaterialTextView(this);
            valText.setText(DB.money(m.getExpense()));
            valText.setTextSize(13);
            valText.setTextColor(ContextCompat.getColor(this, R.color.text));

            labelRow.addView(nameText);
            labelRow.addView(valText);
            row.addView(labelRow);

            int pct = (int) Math.round(m.getExpense() / maxExp * 100);
            LinearProgressIndicator bar = new LinearProgressIndicator(this);
            LinearLayout.LayoutParams barLp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            barLp.setMargins(0, 4, 0, 0);
            bar.setLayoutParams(barLp);
            bar.setTrackCornerRadius(4);
            bar.setTrackThickness(6);
            bar.setMax(100);
            bar.setProgress(Math.max(2, pct));
            row.addView(bar);

            chartTrendContainer.addView(row);
        }
    }

    private void renderTopCategories(List<CategoryStat> categories) {
        categoryContainer.removeAllViews();

        if (categories == null || categories.isEmpty()) {
            MaterialTextView emptyView = new MaterialTextView(this);
            emptyView.setText("Нет трат по категориям за период.");
            emptyView.setTextColor(ContextCompat.getColor(this, R.color.muted));
            categoryContainer.addView(emptyView);
            return;
        }

        for (CategoryStat cat : categories) {
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.VERTICAL);
            row.setPadding(0, 4, 0, 10);

            LinearLayout textRow = new LinearLayout(this);
            textRow.setOrientation(LinearLayout.HORIZONTAL);

            MaterialTextView nameText = new MaterialTextView(this);
            nameText.setText(cat.getCategoryName() + " (" + cat.getTxCount() + " опер.)");
            nameText.setTextSize(14);
            nameText.setTypeface(null, Typeface.BOLD);
            nameText.setTextColor(ContextCompat.getColor(this, R.color.text));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1.0f);
            nameText.setLayoutParams(lp);

            MaterialTextView valText = new MaterialTextView(this);
            valText.setText(DB.money(cat.getTotalAmount()) + " (" + Math.round(cat.getPercentageShare()) + "%)");
            valText.setTextSize(14);
            valText.setTextColor(ContextCompat.getColor(this, R.color.text));

            textRow.addView(nameText);
            textRow.addView(valText);
            row.addView(textRow);

            LinearProgressIndicator bar = new LinearProgressIndicator(this);
            LinearLayout.LayoutParams barLp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            barLp.setMargins(0, 4, 0, 0);
            bar.setLayoutParams(barLp);
            bar.setTrackCornerRadius(4);
            bar.setTrackThickness(6);
            bar.setMax(100);
            bar.setProgress((int) Math.round(cat.getPercentageShare()));
            row.addView(bar);

            categoryContainer.addView(row);
        }
    }

    private void renderFinancialInsights(FinancialInsights insights) {
        aiInsightsContainer.removeAllViews();
        recommendationsContainer.removeAllViews();

        if (insights == null) return;

        // Key Insights
        for (Insight ins : insights.getKeyInsights()) {
            MaterialCardView cardView = new MaterialCardView(this);
            LinearLayout.LayoutParams cardParams = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            cardParams.setMargins(0, 0, 0, 10);
            cardView.setLayoutParams(cardParams);
            cardView.setRadius(12f);
            cardView.setCardElevation(1f);
            cardView.setStrokeWidth(1);
            cardView.setStrokeColor(ContextCompat.getColor(this, R.color.line));

            LinearLayout layout = new LinearLayout(this);
            layout.setOrientation(LinearLayout.VERTICAL);
            layout.setPadding(16, 14, 16, 14);

            MaterialTextView titleText = new MaterialTextView(this);
            titleText.setText(ins.getTitle());
            titleText.setTextSize(15);
            titleText.setTypeface(null, Typeface.BOLD);

            if ("warning".equalsIgnoreCase(ins.getSeverity())) {
                titleText.setTextColor(ContextCompat.getColor(this, R.color.expense_red));
            } else if ("positive".equalsIgnoreCase(ins.getSeverity())) {
                titleText.setTextColor(ContextCompat.getColor(this, R.color.income_green));
            } else {
                titleText.setTextColor(ContextCompat.getColor(this, R.color.text));
            }

            MaterialTextView descText = new MaterialTextView(this);
            descText.setText(ins.getDescription());
            descText.setTextSize(13);
            descText.setTextColor(ContextCompat.getColor(this, R.color.muted));
            LinearLayout.LayoutParams dLp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            dLp.setMargins(0, 4, 0, 0);
            descText.setLayoutParams(dLp);

            layout.addView(titleText);
            layout.addView(descText);
            cardView.addView(layout);

            aiInsightsContainer.addView(cardView);
        }

        // Recommendations with WHY explanation
        for (Recommendation rec : insights.getRecommendations()) {
            MaterialCardView cardView = new MaterialCardView(this);
            LinearLayout.LayoutParams cardParams = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            cardParams.setMargins(0, 0, 0, 10);
            cardView.setLayoutParams(cardParams);
            cardView.setRadius(12f);
            cardView.setCardElevation(1f);
            cardView.setStrokeWidth(1);
            cardView.setStrokeColor(ContextCompat.getColor(this, R.color.line));

            LinearLayout layout = new LinearLayout(this);
            layout.setOrientation(LinearLayout.VERTICAL);
            layout.setPadding(16, 14, 16, 14);

            MaterialTextView titleText = new MaterialTextView(this);
            titleText.setText("💡 " + rec.getTitle());
            titleText.setTextSize(15);
            titleText.setTypeface(null, Typeface.BOLD);
            titleText.setTextColor(ContextCompat.getColor(this, R.color.text));

            MaterialTextView descText = new MaterialTextView(this);
            descText.setText(rec.getDescription());
            descText.setTextSize(13);
            descText.setTextColor(ContextCompat.getColor(this, R.color.text));
            LinearLayout.LayoutParams dLp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            dLp.setMargins(0, 4, 0, 0);
            descText.setLayoutParams(dLp);

            MaterialTextView reasonText = new MaterialTextView(this);
            reasonText.setText("Причина: " + rec.getReasonWhy());
            reasonText.setTextSize(12);
            reasonText.setTextColor(ContextCompat.getColor(this, R.color.muted));
            LinearLayout.LayoutParams rLp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            rLp.setMargins(0, 4, 0, 0);
            reasonText.setLayoutParams(rLp);

            layout.addView(titleText);
            layout.addView(descText);
            layout.addView(reasonText);

            cardView.addView(layout);
            recommendationsContainer.addView(cardView);
        }
    }

    private void renderAnomaliesAndRecurring(FinancialAnalysis analysis) {
        anomaliesContainer.removeAllViews();

        boolean hasAnomalies = !analysis.getUnusualTransactions().isEmpty();
        boolean hasRecurring = !analysis.getRecurringExpenses().isEmpty();

        if (!hasAnomalies && !hasRecurring) {
            MaterialTextView emptyView = new MaterialTextView(this);
            emptyView.setText("Аномальных трат и активных регулярных подписок не обнаружено.");
            emptyView.setTextColor(ContextCompat.getColor(this, R.color.muted));
            emptyView.setTextSize(14);
            anomaliesContainer.addView(emptyView);
            return;
        }

        if (hasAnomalies) {
            MaterialTextView headAnom = new MaterialTextView(this);
            headAnom.setText("⚠️ Необычные крупные расходы");
            headAnom.setTextSize(14);
            headAnom.setTypeface(null, Typeface.BOLD);
            headAnom.setTextColor(ContextCompat.getColor(this, R.color.expense_red));
            anomaliesContainer.addView(headAnom);

            for (AnomalousExpense a : analysis.getUnusualTransactions()) {
                MaterialTextView item = new MaterialTextView(this);
                item.setText("• " + a.getCategory() + ": " + DB.money(a.getAmount()) +
                        (a.getNote() != null && !a.getNote().trim().isEmpty() ? " (" + a.getNote() + ")" : ""));
                item.setTextSize(13);
                item.setTextColor(ContextCompat.getColor(this, R.color.text));
                anomaliesContainer.addView(item);
            }
        }

        if (hasRecurring) {
            MaterialTextView headRec = new MaterialTextView(this);
            headRec.setText(hasAnomalies ? "\n🔄 Регулярные платежи" : "🔄 Регулярные платежи");
            headRec.setTextSize(14);
            headRec.setTypeface(null, Typeface.BOLD);
            headRec.setTextColor(ContextCompat.getColor(this, R.color.primary));
            anomaliesContainer.addView(headRec);

            for (RecurringStat r : analysis.getRecurringExpenses()) {
                MaterialTextView item = new MaterialTextView(this);
                item.setText("• " + r.getCategory() + ": " + DB.money(r.getTotalAmount()) + " / мес (" + r.getActiveCount() + " плат.)");
                item.setTextSize(13);
                item.setTextColor(ContextCompat.getColor(this, R.color.text));
                anomaliesContainer.addView(item);
            }
        }
    }
}
