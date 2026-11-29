package com.andrew.fintrack;

import android.app.DatePickerDialog;
import android.animation.ObjectAnimator;
import android.animation.ValueAnimator;
import android.content.Intent;
import android.database.Cursor;
import android.graphics.Typeface;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.animation.LinearInterpolator;
import android.widget.ArrayAdapter;
import android.widget.EditText;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.Space;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;
import androidx.core.widget.NestedScrollView;
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout;
import androidx.work.ExistingPeriodicWorkPolicy;
import androidx.work.PeriodicWorkRequest;
import androidx.work.WorkManager;

import com.google.android.material.bottomsheet.BottomSheetDialog;
import com.google.android.material.textfield.MaterialAutoCompleteTextView;
import com.google.android.material.textfield.TextInputEditText;
import com.google.android.material.textfield.TextInputLayout;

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
import com.andrew.fintrack.auth.AuthManager;
import com.andrew.fintrack.auth.PairingActivity;
import com.andrew.fintrack.network.ApiClient;
import com.andrew.fintrack.network.ApiService;
import com.andrew.fintrack.network.dto.MeResponse;
import com.andrew.fintrack.sync.SyncScheduler;
import com.andrew.fintrack.sync.SyncState;
import com.google.android.material.appbar.MaterialToolbar;
import com.google.android.material.bottomnavigation.BottomNavigationView;
import com.google.android.material.bottomsheet.BottomSheetDialog;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.card.MaterialCardView;
import com.google.android.material.floatingactionbutton.ExtendedFloatingActionButton;
import com.google.android.material.progressindicator.LinearProgressIndicator;
import com.google.android.material.textfield.MaterialAutoCompleteTextView;
import com.google.android.material.textfield.TextInputEditText;
import com.google.android.material.textview.MaterialTextView;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.TimeUnit;

import retrofit2.Call;
import retrofit2.Callback;
import retrofit2.Response;

public class MainActivity extends AppCompatActivity {
    private static final String[] TIMEFRAMES = {
            "Текущий месяц",
            "Прошлый месяц",
            "Последние 3 месяца",
            "Последние 6 месяцев",
            "Текущий год"
    };

    private DB db;
    private FinancialAnalysisService analysisService;
    private AuthManager authManager;
    private boolean redirectingToPairing = false;

    // Root views
    private View containerHome, containerAnalytics, containerGoals, containerMore;
    private ExtendedFloatingActionButton fabAdd;
    private BottomNavigationView bottomNavigation;
    private NestedScrollView mainScrollView;
    private ImageView syncIcon;
    private SwipeRefreshLayout swipeRefresh;

    private Handler syncHandler;
    private Runnable syncPollRunnable;
    private ObjectAnimator syncRotationAnimator;
    private SyncState.Status lastSyncStatus = SyncState.Status.IDLE;
    private String lastSyncErrorShown = "";
    private boolean uiResumed;
    private boolean refreshAfterSync;
    private long lastHandledSyncAt;

    private final SyncState.Listener syncStateListener = (status, syncAt, pushCount, pullCount) -> {
        if (status == SyncState.Status.SUCCESS) {
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed()) {
                    return;
                }
                handleSyncSuccess(syncAt, pullCount);
            });
        }
    };

    // Home views
    private TextView tvMonth;
    private LinearLayout widgetsHostContainer;

    // Analytics views
    private MaterialAutoCompleteTextView analyticsTimeframeSpinner, analyticsAccountSpinner;
    private MaterialButton btnAnalyze;
    private View analyticsLoadingIndicator;
    private TextView tvAnalyticsIncome, tvAnalyticsExpense, tvAnalyticsNetBalance, tvAnalyticsSavingsRate;
    private LinearLayout chartTrendContainer, categoryContainer, aiInsightsContainer, recommendationsContainer, anomaliesContainer;
    private int analyticsTimeframeIndex = 0;
    private long analyticsAccountId = 0;
    private boolean isAnalyzing = false;

    // Goals views
    private TextView tvFreelyAvailableMoney, tvTotalReservedMoney, tvRecommendedMonthlySavings;
    private TextView tvOverallProgressText, tvConflictMessage, tvGoalExplanation;
    private LinearProgressIndicator progressOverallGoals;
    private View conflictWarningCard;
    private LinearLayout goalsListContainer;

    private int currentNavId = R.id.nav_home;
    private final SimpleDateFormat monthNameFormat = new SimpleDateFormat("LLL yyyy", Locale.getDefault());
    private final SimpleDateFormat dateFormat = new SimpleDateFormat("dd.MM.yyyy", Locale.getDefault());

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        authManager = AuthManager.getInstance(this);
        if (!authManager.isPaired()) {
            redirectToPairing();
            return;
        }
        SyncScheduler.schedulePeriodic(this);
        SyncScheduler.scheduleImmediate(this);

        setContentView(R.layout.activity_main);

        db = new DB(this);
        analysisService = new LocalFinancialAnalysisService();

        bindViews();
        setupHeaderButtons();
        setupBottomNavigation();
        setupAnalyticsSection();
        setupGoalsSection();
        setupMoreSection();

        scheduleRecurringWorker();
        verifyTokenAsync();
        setupSyncUi();
        SyncState.getInstance().addListener(syncStateListener);
    }

    private void bindViews() {
        containerHome = findViewById(R.id.containerHome);
        containerAnalytics = findViewById(R.id.containerAnalytics);
        containerGoals = findViewById(R.id.containerGoals);
        containerMore = findViewById(R.id.containerMore);

        fabAdd = findViewById(R.id.fabAdd);
        bottomNavigation = findViewById(R.id.bottomNavigation);
        mainScrollView = findViewById(R.id.mainScrollView);
        syncIcon = findViewById(R.id.syncIcon);
        swipeRefresh = findViewById(R.id.swipeRefresh);

        tvMonth = findViewById(R.id.tvMonth);
        widgetsHostContainer = findViewById(R.id.widgetsHostContainer);

        fabAdd.setOnClickListener(v -> startActivity(new Intent(this, AddTransactionActivity.class)));
    }

    private void setupHeaderButtons() {
        findViewById(R.id.btnSecurity).setOnClickListener(v ->
                startActivity(new Intent(this, SecurityActivity.class)));
        findViewById(R.id.btnBackup).setOnClickListener(v ->
                startActivity(new Intent(this, BackupActivity.class)));
        findViewById(R.id.btnCustomizeWidgets).setOnClickListener(v ->
                startActivity(new Intent(this, CustomizeDashboardActivity.class)));
    }

    private void setupBottomNavigation() {
        bottomNavigation.setOnItemSelectedListener(item -> {
            int itemId = item.getItemId();
            showSection(itemId);
            return true;
        });
    }

    private void showSection(int navId) {
        currentNavId = navId;

        containerHome.setVisibility(navId == R.id.nav_home ? View.VISIBLE : View.GONE);
        containerAnalytics.setVisibility(navId == R.id.nav_analytics ? View.VISIBLE : View.GONE);
        containerGoals.setVisibility(navId == R.id.nav_goals ? View.VISIBLE : View.GONE);
        containerMore.setVisibility(navId == R.id.nav_more ? View.VISIBLE : View.GONE);

        if (navId == R.id.nav_home) {
            fabAdd.show();
            refreshHome();
        } else {
            fabAdd.hide();
            if (navId == R.id.nav_analytics) {
                refreshAnalytics();
            } else if (navId == R.id.nav_goals) {
                refreshGoals();
            }
        }
    }

    // --- ANALYTICS SECTION SETUP ---

    private void setupAnalyticsSection() {
        View root = containerAnalytics;

        MaterialToolbar toolbar = root.findViewById(R.id.toolbar);
        if (toolbar != null) {
            toolbar.setNavigationIcon(null);
        }

        analyticsTimeframeSpinner = root.findViewById(R.id.timeframeSpinner);
        analyticsAccountSpinner = root.findViewById(R.id.accountSpinner);
        btnAnalyze = root.findViewById(R.id.btnAnalyze);
        analyticsLoadingIndicator = root.findViewById(R.id.loadingIndicator);

        tvAnalyticsIncome = root.findViewById(R.id.tvIncome);
        tvAnalyticsExpense = root.findViewById(R.id.tvExpense);
        tvAnalyticsNetBalance = root.findViewById(R.id.tvNetBalance);
        tvAnalyticsSavingsRate = root.findViewById(R.id.tvSavingsRate);

        chartTrendContainer = root.findViewById(R.id.chartTrendContainer);
        categoryContainer = root.findViewById(R.id.categoryContainer);
        aiInsightsContainer = root.findViewById(R.id.aiInsightsContainer);
        recommendationsContainer = root.findViewById(R.id.recommendationsContainer);
        anomaliesContainer = root.findViewById(R.id.anomaliesContainer);

        ArrayAdapter<String> tfAdapter = new ArrayAdapter<>(
                this, android.R.layout.simple_dropdown_item_1line, TIMEFRAMES);
        analyticsTimeframeSpinner.setAdapter(tfAdapter);
        analyticsTimeframeSpinner.setText(TIMEFRAMES[0], false);

        analyticsTimeframeSpinner.setOnItemClickListener((parent, view, position, id) -> {
            analyticsTimeframeIndex = position;
            refreshAnalytics();
        });

        List<Account> accounts = db.getAllAccounts();
        List<String> accNames = new ArrayList<>();
        accNames.add("Все счета");
        for (Account a : accounts) accNames.add(a.getName());

        ArrayAdapter<String> accAdapter = new ArrayAdapter<>(
                this, android.R.layout.simple_dropdown_item_1line, accNames);
        analyticsAccountSpinner.setAdapter(accAdapter);
        analyticsAccountSpinner.setText("Все счета", false);

        analyticsAccountSpinner.setOnItemClickListener((parent, view, position, id) -> {
            if (position == 0) {
                analyticsAccountId = 0;
            } else if (position - 1 < accounts.size()) {
                analyticsAccountId = accounts.get(position - 1).getId();
            }
            refreshAnalytics();
        });

        btnAnalyze.setOnClickListener(v -> runAnalyticsAsync());
    }

    private void refreshAnalytics() {
        if (isAnalyzing) return;
        runAnalyticsAsync();
    }

    private void runAnalyticsAsync() {
        if (isAnalyzing) return;

        isAnalyzing = true;
        btnAnalyze.setEnabled(false);
        analyticsLoadingIndicator.setVisibility(View.VISIBLE);

        long[] range = getAnalyticsTimeframeRange(analyticsTimeframeIndex);
        long start = range[0];
        long end = range[1];

        FinancialAnalysis analysis = FinancialAnalyzer.analyze(db, start, end, analyticsAccountId);

        renderAnalyticsOverview(analysis);
        renderAnalyticsTrendChart(analysis.getMonthlyTrend());
        renderAnalyticsTopCategories(analysis.getTopCategories());
        renderAnalyticsAnomaliesAndRecurring(analysis);

        new Thread(() -> {
            try {
                FinancialInsights insights = analysisService.generateInsights(analysis);
                runOnUiThread(() -> {
                    renderAiInsights(insights);
                    finishAnalytics();
                });
            } catch (Exception e) {
                runOnUiThread(() -> {
                    FinancialInsights fallback = new LocalFinancialAnalysisService().generateInsights(analysis);
                    renderAiInsights(fallback);
                    finishAnalytics();
                });
            }
        }).start();
    }

    private void finishAnalytics() {
        isAnalyzing = false;
        btnAnalyze.setEnabled(true);
        analyticsLoadingIndicator.setVisibility(View.GONE);
    }

    private long[] getAnalyticsTimeframeRange(int timeframeIndex) {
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

    private void renderAnalyticsOverview(FinancialAnalysis analysis) {
        tvAnalyticsIncome.setText("+ " + DB.money(analysis.getTotalIncome()));
        tvAnalyticsExpense.setText("− " + DB.money(analysis.getTotalExpenses()));

        double net = analysis.getNetBalance();
        tvAnalyticsNetBalance.setText(DB.money(net));
        tvAnalyticsNetBalance.setTextColor(ContextCompat.getColor(this, net >= 0 ? R.color.green : R.color.expense_red));

        tvAnalyticsSavingsRate.setText(String.format(Locale.getDefault(), "%.1f%%", analysis.getSavingsRate()));
    }

    private void renderAnalyticsTrendChart(List<MonthlyTrendStat> trendStats) {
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

    private void renderAnalyticsTopCategories(List<CategoryStat> categories) {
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

    private void renderAiInsights(FinancialInsights insights) {
        aiInsightsContainer.removeAllViews();
        recommendationsContainer.removeAllViews();

        if (insights == null) return;

        for (Insight ins : insights.getKeyInsights()) {
            MaterialCardView cardView = new MaterialCardView(this);
            LinearLayout.LayoutParams cardParams = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            cardParams.setMargins(0, 0, 0, 10);
            cardView.setLayoutParams(cardParams);
            cardView.setRadius(12f);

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

        for (Recommendation rec : insights.getRecommendations()) {
            MaterialCardView cardView = new MaterialCardView(this);
            LinearLayout.LayoutParams cardParams = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            cardParams.setMargins(0, 0, 0, 10);
            cardView.setLayoutParams(cardParams);
            cardView.setRadius(12f);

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

    private void renderAnalyticsAnomaliesAndRecurring(FinancialAnalysis analysis) {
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

    // --- GOALS SECTION SETUP ---

    private void setupGoalsSection() {
        View root = containerGoals;

        MaterialToolbar toolbar = root.findViewById(R.id.toolbar);
        if (toolbar != null) {
            toolbar.setNavigationIcon(null);
        }

        tvFreelyAvailableMoney = root.findViewById(R.id.tvFreelyAvailableMoney);
        tvTotalReservedMoney = root.findViewById(R.id.tvTotalReservedMoney);
        tvRecommendedMonthlySavings = root.findViewById(R.id.tvRecommendedMonthlySavings);

        tvOverallProgressText = root.findViewById(R.id.tvOverallProgressText);
        progressOverallGoals = root.findViewById(R.id.progressOverallGoals);

        conflictWarningCard = root.findViewById(R.id.conflictWarningCard);
        tvConflictMessage = root.findViewById(R.id.tvConflictMessage);

        tvGoalExplanation = root.findViewById(R.id.tvGoalExplanation);
        goalsListContainer = root.findViewById(R.id.goalsListContainer);

        root.findViewById(R.id.btnCreateGoal).setOnClickListener(v ->
                startActivity(new Intent(this, AddEditGoalActivity.class)));
    }

    private void refreshGoals() {
        double freelyAvailable = db.getFreelyAvailableMoney();
        double totalReserved = db.getTotalReservedGoalMoney();
        SavingsRecommendation rec = db.getSavingsRecommendation(0, 0, 0);

        tvFreelyAvailableMoney.setText(DB.money(freelyAvailable));
        tvTotalReservedMoney.setText(DB.money(totalReserved));
        tvRecommendedMonthlySavings.setText(DB.money(rec.getRecommendedMonthlySavings()) + " / мес");

        renderGoalsList(rec.getRecommendedMonthlySavings(), rec);
    }

    private void renderGoalsList(double totalAvailableSavings, SavingsRecommendation rec) {
        goalsListContainer.removeAllViews();
        List<Goal> goals = db.getAllGoals();

        double totalSavedAll = 0;
        double totalTargetAll = 0;
        double sumRequiredMonthly = 0;

        for (Goal g : goals) {
            if (!g.isArchived()) {
                totalSavedAll += g.getSavedAmount();
                totalTargetAll += g.getTargetAmount();

                if ("active".equalsIgnoreCase(g.getStatus()) && !g.isCompleted() && g.getTargetDate() > System.currentTimeMillis()) {
                    long diffMillis = g.getTargetDate() - System.currentTimeMillis();
                    double monthsRemaining = Math.max(1.0, diffMillis / (1000.0 * 60 * 60 * 24 * 30.4375));
                    sumRequiredMonthly += (g.getRemainingAmount() / monthsRemaining);
                }
            }
        }

        int overallPct = totalTargetAll > 0 ? (int) Math.round(totalSavedAll / totalTargetAll * 100) : 0;
        tvOverallProgressText.setText(DB.money(totalSavedAll) + " из " + DB.money(totalTargetAll) + " (" + overallPct + "%)");
        progressOverallGoals.setMax(100);
        progressOverallGoals.setProgress(Math.min(100, overallPct));

        if (sumRequiredMonthly > totalAvailableSavings && totalAvailableSavings > 0) {
            conflictWarningCard.setVisibility(View.VISIBLE);
            tvConflictMessage.setText("Сумма требуемых взносов по вашим целям (" + DB.money(sumRequiredMonthly) +
                    "/мес) превышает ваш свободный ресурс сбережений (" + DB.money(totalAvailableSavings) + "/мес).\n" +
                    "• Рекомендуется продлить целевые сроки целей\n• Уменьшить целевые суммы\n• Повысить приоритет ключевых целей");
        } else {
            conflictWarningCard.setVisibility(View.GONE);
        }

        Map<Long, Double> distribution = db.calculateSavingsDistribution(totalAvailableSavings);

        if (goals.isEmpty()) {
            MaterialTextView emptyView = new MaterialTextView(this);
            emptyView.setText("У вас пока нет созданных финансовых целей.\nНажмите «Создать новую цель», чтобы начать накопления.");
            emptyView.setTextSize(14);
            emptyView.setGravity(Gravity.CENTER);
            emptyView.setPadding(0, 32, 0, 32);
            emptyView.setTextColor(ContextCompat.getColor(this, R.color.muted));
            goalsListContainer.addView(emptyView);

            tvGoalExplanation.setText(rec.getExplanation());
            return;
        }

        StringBuilder overallExplanation = new StringBuilder();
        overallExplanation.append("📊 Рекомендуемое распределение сбережений (всего доступно ").append(DB.money(totalAvailableSavings)).append(" / мес):\n\n");

        for (Goal g : goals) {
            MaterialCardView cardView = new MaterialCardView(this);
            LinearLayout.LayoutParams cardParams = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            cardParams.setMargins(0, 0, 0, 14);
            cardView.setLayoutParams(cardParams);
            cardView.setRadius(16f);

            if (g.isArchived()) {
                cardView.setAlpha(0.6f);
            }

            LinearLayout layout = new LinearLayout(this);
            layout.setOrientation(LinearLayout.VERTICAL);
            layout.setPadding(18, 18, 18, 18);

            LinearLayout titleRow = new LinearLayout(this);
            titleRow.setOrientation(LinearLayout.HORIZONTAL);
            titleRow.setGravity(Gravity.CENTER_VERTICAL);

            MaterialTextView nameText = new MaterialTextView(this);
            nameText.setText((g.getIcon() != null ? g.getIcon() + " " : "🎯 ") + g.getName());
            nameText.setTextSize(18);
            nameText.setTypeface(null, Typeface.BOLD);
            nameText.setTextColor(ContextCompat.getColor(this, R.color.text));
            LinearLayout.LayoutParams nLp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1.0f);
            nameText.setLayoutParams(nLp);
            titleRow.addView(nameText);

            MaterialTextView prioBadge = new MaterialTextView(this);
            prioBadge.setText(" " + g.getPriorityLabel() + " ");
            prioBadge.setTextSize(11);
            prioBadge.setTypeface(null, Typeface.BOLD);
            prioBadge.setBackgroundResource(R.drawable.bg_income_badge);
            prioBadge.setTextColor(ContextCompat.getColor(this, R.color.text));
            prioBadge.setPadding(10, 4, 10, 4);
            titleRow.addView(prioBadge);

            if (g.isCompleted()) {
                MaterialTextView badge = new MaterialTextView(this);
                badge.setText(" 🎉 Достигнута");
                badge.setTextSize(11);
                badge.setTypeface(null, Typeface.BOLD);
                badge.setTextColor(ContextCompat.getColor(this, R.color.income_green));
                titleRow.addView(badge);
            } else if (g.isArchived()) {
                MaterialTextView badge = new MaterialTextView(this);
                badge.setText(" 📁 В архиве");
                badge.setTextSize(11);
                badge.setTextColor(ContextCompat.getColor(this, R.color.muted));
                titleRow.addView(badge);
            }

            layout.addView(titleRow);

            MaterialTextView settingBadge = new MaterialTextView(this);
            if (!g.isIncludeInTotal()) {
                settingBadge.setText("🔒 Средства зарезервированы (исключены из свободных)");
            } else {
                settingBadge.setText("🌐 Учитывается в общем балансе");
            }
            settingBadge.setTextSize(11);
            settingBadge.setTextColor(ContextCompat.getColor(this, R.color.muted));
            LinearLayout.LayoutParams settingsLp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            settingsLp.setMargins(0, 4, 0, 0);
            settingBadge.setLayoutParams(settingsLp);
            layout.addView(settingBadge);

            MaterialTextView progressText = new MaterialTextView(this);
            progressText.setText(DB.money(g.getSavedAmount()) + " из " + DB.money(g.getTargetAmount()) +
                    " (" + g.getPercentCompleted() + "%)");
            progressText.setTextSize(15);
            progressText.setTypeface(null, Typeface.BOLD);
            progressText.setTextColor(ContextCompat.getColor(this, R.color.primary));
            LinearLayout.LayoutParams ptParams = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            ptParams.setMargins(0, 10, 0, 0);
            progressText.setLayoutParams(ptParams);
            layout.addView(progressText);

            LinearProgressIndicator bar = new LinearProgressIndicator(this);
            LinearLayout.LayoutParams bParams = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            bParams.setMargins(0, 8, 0, 0);
            bar.setLayoutParams(bParams);
            bar.setTrackCornerRadius(4);
            bar.setTrackThickness(8);
            bar.setMax(100);
            bar.setProgress(Math.min(100, g.getPercentCompleted()));
            layout.addView(bar);

            MaterialTextView remainingText = new MaterialTextView(this);
            remainingText.setText("Осталось накопить: " + DB.money(g.getRemainingAmount()));
            remainingText.setTextSize(13);
            remainingText.setTextColor(ContextCompat.getColor(this, R.color.muted));
            LinearLayout.LayoutParams remParams = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            remParams.setMargins(0, 6, 0, 0);
            remainingText.setLayoutParams(remParams);
            layout.addView(remainingText);

            if (g.getTargetDate() > 0) {
                MaterialTextView dateText = new MaterialTextView(this);
                dateText.setText("Целевой срок: " + DB.date(g.getTargetDate()));
                dateText.setTextSize(13);
                dateText.setTextColor(ContextCompat.getColor(this, R.color.muted));
                layout.addView(dateText);
            }

            Double allocObj = distribution.get(g.getId());
            double alloc = allocObj != null ? allocObj : 0.0;

            if (alloc > 0 && !g.isCompleted() && "active".equalsIgnoreCase(g.getStatus())) {
                MaterialTextView recText = new MaterialTextView(this);
                recText.setText("💡 Рекомендуемый взнос: " + DB.money(alloc) + " / мес");
                recText.setTextSize(13);
                recText.setTypeface(null, Typeface.BOLD);
                recText.setTextColor(ContextCompat.getColor(this, R.color.green));
                LinearLayout.LayoutParams rLp = new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
                rLp.setMargins(0, 6, 0, 0);
                recText.setLayoutParams(rLp);
                layout.addView(recText);

                overallExplanation.append("• «").append(g.getName()).append("» (Приоритет: ").append(g.getPriorityLabel())
                        .append("): ").append(DB.money(alloc)).append(" / мес\n");
            }

            LinearLayout actionsRow = new LinearLayout(this);
            actionsRow.setOrientation(LinearLayout.HORIZONTAL);
            LinearLayout.LayoutParams actParams = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            actParams.setMargins(0, 14, 0, 0);
            actionsRow.setLayoutParams(actParams);

            MaterialButton btnAdd = new MaterialButton(this, null, com.google.android.material.R.attr.borderlessButtonStyle);
            btnAdd.setText("＋ Пополнить");
            btnAdd.setTextColor(ContextCompat.getColor(this, R.color.green));
            btnAdd.setOnClickListener(v -> showGoalTransferSheet(g, true));
            actionsRow.addView(btnAdd);

            MaterialButton btnSub = new MaterialButton(this, null, com.google.android.material.R.attr.borderlessButtonStyle);
            btnSub.setText("− Списать");
            btnSub.setTextColor(ContextCompat.getColor(this, R.color.expense_red));
            btnSub.setOnClickListener(v -> showGoalTransferSheet(g, false));
            actionsRow.addView(btnSub);

            layout.addView(actionsRow);
            cardView.addView(layout);

            cardView.setOnClickListener(v -> {
                Intent intent = new Intent(this, AddEditGoalActivity.class);
                intent.putExtra(AddEditGoalActivity.EXTRA_GOAL_ID, g.getId());
                startActivity(intent);
            });

            goalsListContainer.addView(cardView);
        }

        tvGoalExplanation.setText(overallExplanation.toString().trim());
    }

    private void showGoalTransferSheet(Goal goal, boolean isDeposit) {
        List<Account> accounts = db.getAllAccounts();
        if (accounts.isEmpty()) {
            Toast.makeText(this, "У вас нет доступных счетов для перевода", Toast.LENGTH_LONG).show();
            return;
        }

        BottomSheetDialog dialog = new BottomSheetDialog(this);
        View view = getLayoutInflater().inflate(R.layout.layout_goal_transfer_sheet, null);
        dialog.setContentView(view);

        TextView tvTitle = view.findViewById(R.id.tvTransferGoalTitle);
        TextView tvGoalName = view.findViewById(R.id.tvTransferGoalName);
        TextView tvGoalSavedInfo = view.findViewById(R.id.tvTransferGoalSavedInfo);
        TextInputLayout accountInputLayout = view.findViewById(R.id.accountInputLayout);
        MaterialAutoCompleteTextView spinnerAccount = view.findViewById(R.id.spinnerTransferAccount);
        TextInputEditText etAmount = view.findViewById(R.id.etTransferAmount);

        tvTitle.setText(isDeposit ? "Пополнить цель" : "Снять из цели");
        tvGoalName.setText((goal.getIcon() != null ? goal.getIcon() + " " : "🎯 ") + goal.getName());
        tvGoalSavedInfo.setText("Накоплено: " + DB.money(goal.getSavedAmount()) + " из " + DB.money(goal.getTargetAmount()));
        accountInputLayout.setHint(isDeposit ? "Счёт списывания" : "Счёт зачисления");

        List<String> accountLabels = new ArrayList<>();
        for (Account a : accounts) {
            accountLabels.add(a.getName() + " (" + DB.money(a.isCreditCard() ? a.getAvailableCredit() : a.getBalance()) + ")");
        }

        ArrayAdapter<String> adapter = new ArrayAdapter<>(this, android.R.layout.simple_dropdown_item_1line, accountLabels);
        spinnerAccount.setAdapter(adapter);
        spinnerAccount.setText(accountLabels.get(0), false);

        view.findViewById(R.id.btnConfirmGoalTransfer).setOnClickListener(v -> {
            String amountStr = etAmount.getText() != null ? etAmount.getText().toString().replace(',', '.').trim() : "";
            double amount = 0;
            try {
                if (!amountStr.isEmpty()) amount = Double.parseDouble(amountStr);
            } catch (Exception ignored) {}

            if (amount <= 0) {
                Toast.makeText(this, "Введите корректную сумму", Toast.LENGTH_SHORT).show();
                return;
            }

            String selectedAccountLabel = spinnerAccount.getText() != null ? spinnerAccount.getText().toString() : "";
            long selectedAccountId = -1;
            Account selectedAccount = null;

            for (Account a : accounts) {
                String label = a.getName() + " (" + DB.money(a.isCreditCard() ? a.getAvailableCredit() : a.getBalance()) + ")";
                if (label.equalsIgnoreCase(selectedAccountLabel) || selectedAccountLabel.startsWith(a.getName())) {
                    selectedAccountId = a.getId();
                    selectedAccount = a;
                    break;
                }
            }

            if (selectedAccountId <= 0 || selectedAccount == null) {
                Toast.makeText(this, "Выберите счёт", Toast.LENGTH_SHORT).show();
                return;
            }

            if (isDeposit) {
                double available = selectedAccount.isCreditCard() ? selectedAccount.getAvailableCredit() : selectedAccount.getBalance();
                if (amount > available + 0.001) {
                    Toast.makeText(this, "Недостаточно средств на счёте «" + selectedAccount.getName() + "»", Toast.LENGTH_LONG).show();
                    return;
                }
            } else {
                if (amount > goal.getSavedAmount() + 0.001) {
                    Toast.makeText(this, "Сумма снятия не может превышать накопленную сумму цели (" + DB.money(goal.getSavedAmount()) + ")", Toast.LENGTH_LONG).show();
                    return;
                }
            }

            boolean success = db.transferGoalMoney(selectedAccountId, goal.getId(), amount, isDeposit);
            if (success) {
                Toast.makeText(this, isDeposit ? "Цель пополнена!" : "Средства со снятия переведены на счёт!", Toast.LENGTH_SHORT).show();
                dialog.dismiss();
                refreshGoals();
            } else {
                Toast.makeText(this, " Ошибка выполнения операции", Toast.LENGTH_SHORT).show();
            }
        });

        dialog.show();
    }

    // --- SYNC UI ---

    private void setupSyncUi() {
        syncHandler = new Handler(Looper.getMainLooper());

        syncIcon.setOnClickListener(v -> {
            SyncState.getInstance().setSyncing();
            refreshAfterSync = true;
            renderSyncState();
            Toast.makeText(this, getString(R.string.sync_syncing), Toast.LENGTH_SHORT).show();
            SyncScheduler.scheduleImmediate(this);
        });

        swipeRefresh.setColorSchemeColors(ContextCompat.getColor(this, R.color.primary));
        swipeRefresh.setOnRefreshListener(() -> {
            SyncState.getInstance().setSyncing();
            refreshAfterSync = true;
            renderSyncState();
            SyncScheduler.scheduleImmediate(this);
            syncHandler.postDelayed(() -> {
                if (SyncState.getInstance().getStatus() == SyncState.Status.SYNCING) {
                    swipeRefresh.setRefreshing(false);
                }
            }, 3000);
        });

        syncPollRunnable = new Runnable() {
            @Override
            public void run() {
                renderSyncState();
                if (syncHandler != null) {
                    syncHandler.postDelayed(this, 2000);
                }
            }
        };
        syncHandler.post(syncPollRunnable);
        renderSyncState();
    }

    private void renderSyncState() {
        SyncState.Status status = SyncState.getInstance().getStatus();
        int iconRes;
        int colorRes;

        switch (status) {
            case SYNCING:
                iconRes = R.drawable.ic_sync;
                colorRes = R.color.primary;
                break;
            case SUCCESS:
                iconRes = R.drawable.ic_cloud_done;
                colorRes = R.color.income_green;
                break;
            case ERROR:
                iconRes = R.drawable.ic_error;
                colorRes = R.color.expense_red;
                break;
            case NOT_PAIRED:
            case OFFLINE:
            case IDLE:
            default:
                iconRes = R.drawable.ic_cloud_off;
                colorRes = R.color.muted;
                break;
        }

        syncIcon.setImageResource(iconRes);
        syncIcon.setColorFilter(ContextCompat.getColor(this, colorRes));
        setSyncSpinning(status == SyncState.Status.SYNCING);

        if (status != SyncState.Status.SYNCING) {
            swipeRefresh.setRefreshing(false);
        }

        if (status == SyncState.Status.ERROR) {
            String error = SyncState.getInstance().getLastError();
            String message = error == null || error.trim().isEmpty()
                    ? getString(R.string.sync_error) : error;
            if (lastSyncStatus != SyncState.Status.ERROR || !message.equals(lastSyncErrorShown)) {
                Toast.makeText(this, message, Toast.LENGTH_LONG).show();
            }
            lastSyncErrorShown = message;
        } else if (status == SyncState.Status.OFFLINE) {
            if (lastSyncStatus != SyncState.Status.OFFLINE) {
                Toast.makeText(this, getString(R.string.sync_offline), Toast.LENGTH_SHORT).show();
            }
            lastSyncErrorShown = "";
        } else if (status == SyncState.Status.NOT_PAIRED) {
            if (lastSyncStatus != SyncState.Status.NOT_PAIRED) {
                Toast.makeText(this, getString(R.string.sync_not_paired), Toast.LENGTH_SHORT).show();
            }
            lastSyncErrorShown = "";
        } else if (status == SyncState.Status.SUCCESS || status == SyncState.Status.IDLE) {
            lastSyncErrorShown = "";
        }

        lastSyncStatus = status;
    }

    private void handleSyncSuccess(long syncAt, int pullCount) {
        if (syncAt <= 0 || syncAt == lastHandledSyncAt) {
            return;
        }
        lastHandledSyncAt = syncAt;
        if (!uiResumed) {
            refreshAfterSync = false;
            return;
        }
        boolean shouldRefresh = shouldRefreshAfterSync(pullCount, refreshAfterSync);
        refreshAfterSync = false;
        swipeRefresh.setRefreshing(false);
        if (shouldRefresh) {
            // Re-reads the database for the currently visible section.
            showSection(currentNavId);
        }
    }

    static boolean shouldRefreshAfterSync(int pullCount, boolean refreshRequested) {
        return pullCount > 0 || refreshRequested;
    }

    private void setSyncSpinning(boolean spinning) {
        if (spinning) {
            if (syncRotationAnimator == null) {
                syncRotationAnimator = ObjectAnimator.ofFloat(syncIcon, View.ROTATION, 0f, 360f);
                syncRotationAnimator.setDuration(1000);
                syncRotationAnimator.setRepeatCount(ValueAnimator.INFINITE);
                syncRotationAnimator.setInterpolator(new LinearInterpolator());
                syncRotationAnimator.start();
            }
        } else {
            if (syncRotationAnimator != null) {
                syncRotationAnimator.cancel();
                syncRotationAnimator = null;
            }
            syncIcon.setRotation(0f);
        }
    }

    @Override
    protected void onDestroy() {
        SyncState.getInstance().removeListener(syncStateListener);
        if (syncHandler != null) {
            if (syncPollRunnable != null) {
                syncHandler.removeCallbacks(syncPollRunnable);
            }
            syncHandler.removeCallbacksAndMessages(null);
            syncHandler = null;
        }
        if (syncRotationAnimator != null) {
            syncRotationAnimator.cancel();
            syncRotationAnimator = null;
        }
        super.onDestroy();
    }

    // --- MORE SECTION SETUP ---

    private void setupMoreSection() {
        View root = containerMore;

        root.findViewById(R.id.btnMenuIntelligence).setOnClickListener(v ->
                showSection(R.id.nav_analytics));

        View btnSavingsOpp = root.findViewById(R.id.btnMenuSavingsOpportunities);
        if (btnSavingsOpp != null) {
            btnSavingsOpp.setOnClickListener(v ->
                    startActivity(new Intent(this, SavingsOpportunitiesActivity.class)));
        }

        root.findViewById(R.id.btnMenuMoneyFlow).setOnClickListener(v ->
                startActivity(new Intent(this, MoneyFlowActivity.class)));

        root.findViewById(R.id.btnMenuBalanceHistory).setOnClickListener(v ->
                startActivity(new Intent(this, BalanceHistoryActivity.class)));

        root.findViewById(R.id.btnMenuSearch).setOnClickListener(v ->
                startActivity(new Intent(this, SearchTransactionsActivity.class)));

        root.findViewById(R.id.btnMenuFavorites).setOnClickListener(v ->
                startActivity(new Intent(this, FavoritesActivity.class)));

        View btnDebts = root.findViewById(R.id.btnMenuDebts);
        if (btnDebts != null) {
            btnDebts.setOnClickListener(v ->
                    startActivity(new Intent(this, DebtsActivity.class)));
        }

        root.findViewById(R.id.btnMenuRecurring).setOnClickListener(v ->
                startActivity(new Intent(this, RecurringActivity.class)));

        root.findViewById(R.id.btnMenuBudgets).setOnClickListener(v ->
                startActivity(new Intent(this, BudgetsActivity.class)));

        root.findViewById(R.id.btnMenuCalendar).setOnClickListener(v ->
                startActivity(new Intent(this, CalendarActivity.class)));

        root.findViewById(R.id.btnMenuAccounts).setOnClickListener(v ->
                startActivity(new Intent(this, AccountsListActivity.class)));

        View btnAppFeatures = root.findViewById(R.id.btnMenuAppFeatures);
        if (btnAppFeatures != null) {
            btnAppFeatures.setOnClickListener(v ->
                    startActivity(new Intent(this, AppFeaturesActivity.class)));
        }

        root.findViewById(R.id.btnMenuSecurity).setOnClickListener(v ->
                startActivity(new Intent(this, SecurityActivity.class)));

        root.findViewById(R.id.btnMenuBackup).setOnClickListener(v ->
                startActivity(new Intent(this, BackupActivity.class)));

        root.findViewById(R.id.btnMenuCustomize).setOnClickListener(v ->
                startActivity(new Intent(this, CustomizeDashboardActivity.class)));

        View btnPairDevice = root.findViewById(R.id.btnMenuPairDevice);
        if (btnPairDevice != null) {
            btnPairDevice.setOnClickListener(v ->
                    startActivity(new Intent(this, PairingActivity.class)));
        }

        View btnServerSettings = root.findViewById(R.id.btnMenuServerSettings);
        if (btnServerSettings != null) {
            btnServerSettings.setOnClickListener(v ->
                    startActivity(new Intent(this, ServerSettingsActivity.class)));
        }

        View btnUnpairDevice = root.findViewById(R.id.btnMenuUnpairDevice);
        if (btnUnpairDevice != null) {
            btnUnpairDevice.setVisibility(authManager.isPaired() ? View.VISIBLE : View.GONE);
            btnUnpairDevice.setOnClickListener(v -> unpairDevice());
        }
    }

    private void verifyTokenAsync() {
        if (!authManager.isPaired()) {
            redirectToPairing();
            return;
        }

        ApiService service = ApiClient.getService(this);
        service.me().enqueue(new Callback<MeResponse>() {
            @Override
            public void onResponse(Call<MeResponse> call, Response<MeResponse> response) {
                if (response.code() == 401) {
                    authManager.clearSession();
                    redirectToPairing();
                }
            }

            @Override
            public void onFailure(Call<MeResponse> call, Throwable t) {
                // Offline-first: keep working locally and retry on the next start.
            }
        });
    }

    private void unpairDevice() {
        ApiService service = ApiClient.getService(this);
        service.logout().enqueue(new Callback<Void>() {
            @Override
            public void onResponse(Call<Void> call, Response<Void> response) {
                completeUnpair();
            }

            @Override
            public void onFailure(Call<Void> call, Throwable t) {
                completeUnpair();
            }
        });
    }

    private void completeUnpair() {
        runOnUiThread(() -> {
            AuthManager.getInstance(this).clearSession();
            redirectToPairing();
        });
    }

    private void redirectToPairing() {
        if (redirectingToPairing) {
            return;
        }
        redirectingToPairing = true;
        Intent intent = new Intent(this, PairingActivity.class);
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
        startActivity(intent);
        finish();
    }

    // --- WORKERS & BACKGROUND LIFECYCLE ---

    private void scheduleRecurringWorker() {
        try {
            PeriodicWorkRequest workRequest = new PeriodicWorkRequest.Builder(
                    RecurringPaymentWorker.class,
                    12, TimeUnit.HOURS
            ).build();
            WorkManager.getInstance(this).enqueueUniquePeriodicWork(
                    "RecurringPaymentWork",
                    ExistingPeriodicWorkPolicy.KEEP,
                    workRequest
            );
        } catch (Exception ignored) {
        }
    }

    @Override
    protected void onResume() {
        super.onResume();

        if (SecurityManager.shouldLockApp(this)) {
            startActivity(new Intent(this, LockScreenActivity.class));
            return;
        }

        uiResumed = true;
        db.processDueRecurringTransactions();
        db.checkAndTriggerBudgetNotifications(this);

        showSection(currentNavId);
        lastHandledSyncAt = SyncState.getInstance().getLastSyncAt();
    }

    @Override
    protected void onPause() {
        uiResumed = false;
        super.onPause();
    }

    @Override
    protected void onStop() {
        super.onStop();
        SecurityManager.onAppBackgrounded(this);
    }

    @Override
    public void onBackPressed() {
        if (currentNavId != R.id.nav_home) {
            bottomNavigation.setSelectedItemId(R.id.nav_home);
        } else {
            super.onBackPressed();
        }
    }

    private void refreshHome() {
        tvMonth.setText(new SimpleDateFormat("LLLL yyyy", Locale.getDefault()).format(new Date()));
        renderWidgets();
    }

    private void renderWidgets() {
        widgetsHostContainer.removeAllViews();
        List<String> order = DashboardWidgetManager.getWidgetOrder(this);

        for (String widgetId : order) {
            if (!DashboardWidgetManager.isWidgetVisible(this, widgetId)) {
                continue;
            }

            switch (widgetId) {
                case DashboardWidgetManager.WIDGET_TOTAL_MONEY:
                    widgetsHostContainer.addView(createTotalMoneyWidget());
                    break;
                case DashboardWidgetManager.WIDGET_ACCOUNT_BALANCES:
                    widgetsHostContainer.addView(createAccountBalancesWidget());
                    break;
                case DashboardWidgetManager.WIDGET_MONTHLY_FLOW:
                    widgetsHostContainer.addView(createMonthlyFlowWidget());
                    break;
                case DashboardWidgetManager.WIDGET_END_OF_MONTH_FORECAST:
                    widgetsHostContainer.addView(createForecastWidget());
                    break;
                case DashboardWidgetManager.WIDGET_MONTHLY_BUDGET:
                    widgetsHostContainer.addView(createMonthlyBudgetWidget());
                    break;
                case DashboardWidgetManager.WIDGET_SAVINGS_RECOMMENDATION:
                    widgetsHostContainer.addView(createSavingsRecommendationWidget());
                    break;
                case DashboardWidgetManager.WIDGET_BUDGET_WARNINGS:
                    View warningCard = createBudgetWarningsWidget();
                    if (warningCard != null) {
                        widgetsHostContainer.addView(warningCard);
                    }
                    break;
                case DashboardWidgetManager.WIDGET_RECENT_TRANSACTIONS:
                    widgetsHostContainer.addView(createRecentTransactionsWidget());
                    break;
            }
        }
    }

    // 1. Total Money Widget
    private View createTotalMoneyWidget() {
        MaterialCardView card = new MaterialCardView(this);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        params.setMargins(0, 0, 0, 14);
        card.setLayoutParams(params);

        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        layout.setPadding(20, 20, 20, 20);

        MaterialTextView label = new MaterialTextView(this);
        label.setText("Всего денег (Общий баланс)");
        label.setTextColor(ContextCompat.getColor(this, R.color.muted));
        label.setTextSize(14);
        label.setTypeface(null, Typeface.BOLD);
        layout.addView(label);

        MaterialTextView val = new MaterialTextView(this);
        val.setText(DB.money(db.getTotalPositiveBalance()));
        val.setTextSize(34);
        val.setTypeface(null, Typeface.BOLD);
        val.setTextColor(ContextCompat.getColor(this, R.color.text));
        LinearLayout.LayoutParams valParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        valParams.setMargins(0, 6, 0, 0);
        val.setLayoutParams(valParams);
        layout.addView(val);

        MaterialTextView sub = new MaterialTextView(this);
        sub.setText("Сумма счетов с положительным балансом");
        sub.setTextColor(ContextCompat.getColor(this, R.color.muted));
        sub.setTextSize(12);
        layout.addView(sub);

        card.addView(layout);
        card.setOnClickListener(v -> startActivity(new Intent(this, BalanceHistoryActivity.class)));
        return card;
    }

    // 2. Account Balances Widget (2-Column Grid)
    private View createAccountBalancesWidget() {
        LinearLayout container = new LinearLayout(this);
        container.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        params.setMargins(0, 0, 0, 14);
        container.setLayoutParams(params);

        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);

        MaterialTextView title = new MaterialTextView(this);
        title.setText("Счета и кошельки");
        title.setTextSize(20);
        title.setTypeface(null, Typeface.BOLD);
        title.setTextColor(ContextCompat.getColor(this, R.color.text));
        title.setOnClickListener(v -> startActivity(new Intent(this, AccountsListActivity.class)));
        LinearLayout.LayoutParams tParams = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1.0f);
        title.setLayoutParams(tParams);
        header.addView(title);

        MaterialTextView btnAdd = new MaterialTextView(this);
        btnAdd.setText("Все счета >");
        btnAdd.setTextSize(14);
        btnAdd.setTypeface(null, Typeface.BOLD);
        btnAdd.setTextColor(ContextCompat.getColor(this, R.color.primary));
        btnAdd.setOnClickListener(v -> startActivity(new Intent(this, AccountsListActivity.class)));
        header.addView(btnAdd);

        container.addView(header);

        List<Account> accounts = db.getAllAccounts();

        if (accounts.isEmpty()) {
            MaterialCardView emptyCard = new MaterialCardView(this);
            LinearLayout.LayoutParams ecParams = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            ecParams.setMargins(0, 8, 0, 0);
            emptyCard.setLayoutParams(ecParams);

            LinearLayout emptyLayout = new LinearLayout(this);
            emptyLayout.setOrientation(LinearLayout.VERTICAL);
            emptyLayout.setPadding(20, 20, 20, 20);
            emptyLayout.setGravity(Gravity.CENTER);

            MaterialTextView emptyText = new MaterialTextView(this);
            emptyText.setText("У вас пока нет счетов");
            emptyText.setTextSize(15);
            emptyText.setTypeface(null, Typeface.BOLD);
            emptyText.setTextColor(ContextCompat.getColor(this, R.color.text));

            MaterialTextView emptySub = new MaterialTextView(this);
            emptySub.setText("Добавьте первый счёт, чтобы начать вести учёт");
            emptySub.setTextSize(13);
            emptySub.setTextColor(ContextCompat.getColor(this, R.color.muted));

            MaterialButton btnCreate = new MaterialButton(this);
            btnCreate.setText("＋ Добавить счёт");
            LinearLayout.LayoutParams btnLp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            btnLp.setMargins(0, 10, 0, 0);
            btnCreate.setLayoutParams(btnLp);
            btnCreate.setOnClickListener(v -> startActivity(new Intent(this, AddEditAccountActivity.class)));

            emptyLayout.addView(emptyText);
            emptyLayout.addView(emptySub);
            emptyLayout.addView(btnCreate);
            emptyCard.addView(emptyLayout);
            container.addView(emptyCard);
            return container;
        }

        // Vertical 2-Column Grid Container
        LinearLayout gridContainer = new LinearLayout(this);
        gridContainer.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams gridParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        gridParams.setMargins(0, 8, 0, 0);
        gridContainer.setLayoutParams(gridParams);

        float density = getResources().getDisplayMetrics().density;
        int gap = (int) (8 * density);

        for (int i = 0; i < accounts.size(); i += 2) {
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            LinearLayout.LayoutParams rowParams = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            rowParams.setMargins(0, 0, 0, gap);
            row.setLayoutParams(rowParams);

            // Card 1
            Account acc1 = accounts.get(i);
            MaterialCardView card1 = createSingleAccountCard(acc1);
            LinearLayout.LayoutParams cardParams1 = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1.0f);
            cardParams1.setMargins(0, 0, gap / 2, 0);
            card1.setLayoutParams(cardParams1);
            row.addView(card1);

            // Card 2 or Spacer
            if (i + 1 < accounts.size()) {
                Account acc2 = accounts.get(i + 1);
                MaterialCardView card2 = createSingleAccountCard(acc2);
                LinearLayout.LayoutParams cardParams2 = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1.0f);
                cardParams2.setMargins(gap / 2, 0, 0, 0);
                card2.setLayoutParams(cardParams2);
                row.addView(card2);
            } else {
                Space spacer = new Space(this);
                LinearLayout.LayoutParams spacerParams = new LinearLayout.LayoutParams(0, 1, 1.0f);
                spacerParams.setMargins(gap / 2, 0, 0, 0);
                spacer.setLayoutParams(spacerParams);
                row.addView(spacer);
            }

            gridContainer.addView(row);
        }

        container.addView(gridContainer);
        return container;
    }

    private MaterialCardView createSingleAccountCard(Account acc) {
        MaterialCardView cardView = new MaterialCardView(this);
        cardView.setRadius(16f);
        cardView.setCardElevation(1f);
        cardView.setStrokeWidth(1);
        cardView.setStrokeColor(ContextCompat.getColor(this, R.color.line));

        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(14, 12, 14, 12);

        MaterialTextView nameText = new MaterialTextView(this);
        nameText.setText((acc.isCreditCard() ? "💳 " : "💳 ") + acc.getName());
        nameText.setTextSize(14);
        nameText.setTypeface(null, Typeface.BOLD);
        nameText.setTextColor(ContextCompat.getColor(this, R.color.text));
        nameText.setMaxLines(1);
        nameText.setEllipsize(android.text.TextUtils.TruncateAt.END);

        MaterialTextView typeText = new MaterialTextView(this);
        if (acc.isCreditCard()) {
            typeText.setText("Лимит: " + DB.money(acc.getCreditLimit()));
        } else {
            typeText.setText(acc.getType());
        }
        typeText.setTextSize(11);
        typeText.setTextColor(ContextCompat.getColor(this, R.color.muted));
        typeText.setMaxLines(1);
        typeText.setEllipsize(android.text.TextUtils.TruncateAt.END);

        MaterialTextView balanceText = new MaterialTextView(this);
        if (acc.isCreditCard()) {
            balanceText.setText("Долг: " + DB.money(acc.getUsedCredit()));
            balanceText.setTextColor(ContextCompat.getColor(this, acc.getUsedCredit() > 0 ? R.color.expense_red : R.color.income_green));
        } else {
            balanceText.setText(DB.money(acc.getBalance()));
            balanceText.setTextColor(ContextCompat.getColor(this, acc.getBalance() >= 0 ? R.color.text : R.color.expense_red));
        }
        balanceText.setTextSize(15);
        balanceText.setTypeface(null, Typeface.BOLD);
        balanceText.setMaxLines(1);
        balanceText.setEllipsize(android.text.TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams balParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        balParams.setMargins(0, 6, 0, 0);
        balanceText.setLayoutParams(balParams);

        content.addView(nameText);
        content.addView(typeText);
        content.addView(balanceText);

        if (acc.isCreditCard()) {
            MaterialTextView availText = new MaterialTextView(this);
            availText.setText("Доступно: " + DB.money(acc.getAvailableCredit()));
            availText.setTextSize(11);
            availText.setTextColor(ContextCompat.getColor(this, R.color.muted));
            availText.setMaxLines(1);
            availText.setEllipsize(android.text.TextUtils.TruncateAt.END);
            content.addView(availText);

            LinearProgressIndicator bar = new LinearProgressIndicator(this);
            LinearLayout.LayoutParams bParams = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            bParams.setMargins(0, 6, 0, 0);
            bar.setLayoutParams(bParams);
            bar.setTrackCornerRadius(2);
            bar.setTrackThickness(4);
            bar.setMax(100);
            bar.setProgress(Math.min(100, (int) Math.round(acc.getCreditUtilization())));
            content.addView(bar);
        }

        cardView.addView(content);

        cardView.setOnClickListener(v -> {
            if (acc.isCreditCard()) {
                showCreditCardDetailsSheet(acc);
            } else {
                Intent intent = new Intent(this, AddEditAccountActivity.class);
                intent.putExtra(AddEditAccountActivity.EXTRA_ACCOUNT_ID, acc.getId());
                startActivity(intent);
            }
        });

        return cardView;
    }

    private void showCreditCardDetailsSheet(Account card) {
        BottomSheetDialog dialog = new BottomSheetDialog(this);
        View view = getLayoutInflater().inflate(R.layout.layout_credit_card_details, null);
        dialog.setContentView(view);

        TextView tvName = view.findViewById(R.id.tvCardName);
        TextView tvDebt = view.findViewById(R.id.tvCardDebt);
        TextView tvAvailable = view.findViewById(R.id.tvCardAvailable);
        TextView tvLimit = view.findViewById(R.id.tvCardLimit);
        TextView tvUtilization = view.findViewById(R.id.tvUtilizationText);
        LinearProgressIndicator progress = view.findViewById(R.id.progressUtilization);

        TextView tvPurchases = view.findViewById(R.id.tvMonthPurchases);
        TextView tvRepayments = view.findViewById(R.id.tvMonthRepayments);
        TextView tvNetChange = view.findViewById(R.id.tvMonthNetDebtChange);

        tvName.setText("💳 " + card.getName());
        tvDebt.setText(DB.money(card.getUsedCredit()));
        tvAvailable.setText(DB.money(card.getAvailableCredit()));
        tvLimit.setText(DB.money(card.getCreditLimit()));

        int utilPct = (int) Math.round(card.getCreditUtilization());
        progress.setMax(100);
        progress.setProgress(Math.min(100, utilPct));
        tvUtilization.setText("Использовано " + utilPct + "% кредитного лимита");

        Calendar cal = Calendar.getInstance();
        cal.set(Calendar.DAY_OF_MONTH, 1);
        cal.set(Calendar.HOUR_OF_DAY, 0);
        cal.set(Calendar.MINUTE, 0);
        cal.set(Calendar.SECOND, 0);
        long startMonth = cal.getTimeInMillis();

        cal.set(Calendar.DAY_OF_MONTH, cal.getActualMaximum(Calendar.DAY_OF_MONTH));
        cal.set(Calendar.HOUR_OF_DAY, 23);
        cal.set(Calendar.MINUTE, 59);
        cal.set(Calendar.SECOND, 59);
        long endMonth = cal.getTimeInMillis();

        CreditCardStats stats = db.getCreditCardStats(card.getId(), startMonth, endMonth);
        if (stats != null) {
            tvPurchases.setText(DB.money(stats.getPurchasesThisMonth()));
            tvRepayments.setText(DB.money(stats.getRepaymentsThisMonth()));
            tvNetChange.setText((stats.getNetDebtChange() >= 0 ? "+" : "") + DB.money(stats.getNetDebtChange()));
        }

        view.findViewById(R.id.btnEditCard).setOnClickListener(v -> {
            dialog.dismiss();
            Intent intent = new Intent(this, AddEditAccountActivity.class);
            intent.putExtra(AddEditAccountActivity.EXTRA_ACCOUNT_ID, card.getId());
            startActivity(intent);
        });

        view.findViewById(R.id.btnRepayDebt).setOnClickListener(v -> {
            dialog.dismiss();
            showCreditCardRepaymentDialog(card);
        });

        dialog.show();
    }

    private void showCreditCardRepaymentDialog(Account creditCard) {
        List<Account> allAccounts = db.getAllAccounts();
        List<Account> payingAccounts = new ArrayList<>();
        List<String> payingAccountNames = new ArrayList<>();

        for (Account a : allAccounts) {
            if (!a.isCreditCard()) {
                payingAccounts.add(a);
                payingAccountNames.add(a.getName() + " (" + DB.money(a.getBalance()) + ")");
            }
        }

        if (payingAccounts.isEmpty()) {
            Toast.makeText(this, "У вас нет доступных счетов для погашения кредитной карты", Toast.LENGTH_LONG).show();
            return;
        }

        BottomSheetDialog dialog = new BottomSheetDialog(this);
        View view = getLayoutInflater().inflate(R.layout.layout_repay_credit_card_sheet, null);
        dialog.setContentView(view);

        TextView tvDebt = view.findViewById(R.id.tvRepayDebtAmount);
        MaterialAutoCompleteTextView spinnerSource = view.findViewById(R.id.spinnerSourceAccount);
        TextInputEditText etAmount = view.findViewById(R.id.etRepayAmount);

        tvDebt.setText(DB.money(creditCard.getUsedCredit()));

        ArrayAdapter<String> adapter = new ArrayAdapter<>(this, android.R.layout.simple_dropdown_item_1line, payingAccountNames);
        spinnerSource.setAdapter(adapter);
        spinnerSource.setText(payingAccountNames.get(0), false);

        etAmount.setText(String.format(Locale.US, "%.2f", creditCard.getUsedCredit()));

        view.findViewById(R.id.btnRepayFull).setOnClickListener(v -> {
            etAmount.setText(String.format(Locale.US, "%.2f", creditCard.getUsedCredit()));
        });

        view.findViewById(R.id.btnConfirmRepayment).setOnClickListener(v -> {
            String amountStr = etAmount.getText() != null ? etAmount.getText().toString().replace(',', '.').trim() : "";
            double amount = 0;
            try {
                if (!amountStr.isEmpty()) amount = Double.parseDouble(amountStr);
            } catch (Exception ignored) {}

            if (amount <= 0) {
                Toast.makeText(this, "Введите корректную сумму", Toast.LENGTH_SHORT).show();
                return;
            }

            if (amount > creditCard.getUsedCredit() + 0.01) {
                Toast.makeText(this, "Сумма погашения не может превышать текущую задолженность (" + DB.money(creditCard.getUsedCredit()) + ")", Toast.LENGTH_LONG).show();
                return;
            }

            String selectedName = spinnerSource.getText().toString();
            long sourceAccountId = payingAccounts.get(0).getId();
            for (int i = 0; i < payingAccountNames.size(); i++) {
                if (payingAccountNames.get(i).equals(selectedName)) {
                    sourceAccountId = payingAccounts.get(i).getId();
                    break;
                }
            }

            Account sourceAcc = db.getAccount(sourceAccountId);
            if (sourceAcc != null && amount > sourceAcc.getBalance()) {
                Toast.makeText(this, "Недостаточно средств на счёте «" + sourceAcc.getName() + "»", Toast.LENGTH_LONG).show();
                return;
            }

            db.addCreditCardRepayment(sourceAccountId, creditCard.getId(), amount, System.currentTimeMillis(), "Погашение задолженности по карте " + creditCard.getName());
            Toast.makeText(this, "Задолженность успешно погашена!", Toast.LENGTH_SHORT).show();
            dialog.dismiss();
            refreshHome();
        });

        dialog.show();
    }

    // 3. Monthly Income & Expense Flow Widget
    private View createMonthlyFlowWidget() {
        MaterialCardView card = new MaterialCardView(this);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        params.setMargins(0, 0, 0, 14);
        card.setLayoutParams(params);

        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        layout.setPadding(20, 16, 20, 16);

        MaterialTextView label = new MaterialTextView(this);
        label.setText("Доходы и расходы за месяц");
        label.setTextColor(ContextCompat.getColor(this, R.color.text));
        label.setTextSize(16);
        label.setTypeface(null, Typeface.BOLD);
        layout.addView(label);

        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams rParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        rParams.setMargins(0, 12, 0, 0);
        row.setLayoutParams(rParams);

        // Income Box
        LinearLayout incBox = new LinearLayout(this);
        incBox.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams incParams = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1.0f);
        incBox.setLayoutParams(incParams);
        incBox.setBackgroundResource(R.drawable.bg_income_badge);
        incBox.setPadding(12, 12, 12, 12);

        MaterialTextView incLabel = new MaterialTextView(this);
        incLabel.setText("Доходы");
        incLabel.setTextColor(ContextCompat.getColor(this, R.color.income_on_container));
        incLabel.setTextSize(12);
        incLabel.setTypeface(null, Typeface.BOLD);
        incBox.addView(incLabel);

        MaterialTextView incVal = new MaterialTextView(this);
        incVal.setText("+ " + DB.money(db.monthSum("income")));
        incVal.setTextColor(ContextCompat.getColor(this, R.color.income_green));
        incVal.setTextSize(16);
        incVal.setTypeface(null, Typeface.BOLD);
        incBox.addView(incVal);

        row.addView(incBox);

        Space space = new Space(this);
        LinearLayout.LayoutParams sParams = new LinearLayout.LayoutParams((int) (12 * getResources().getDisplayMetrics().density), 1);
        space.setLayoutParams(sParams);
        row.addView(space);

        // Expense Box
        LinearLayout expBox = new LinearLayout(this);
        expBox.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams expParams = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1.0f);
        expBox.setLayoutParams(expParams);
        expBox.setBackgroundResource(R.drawable.bg_expense_badge);
        expBox.setPadding(12, 12, 12, 12);

        MaterialTextView expLabel = new MaterialTextView(this);
        expLabel.setText("Расходы");
        expLabel.setTextColor(ContextCompat.getColor(this, R.color.expense_on_container));
        expLabel.setTextSize(12);
        expLabel.setTypeface(null, Typeface.BOLD);
        expBox.addView(expLabel);

        MaterialTextView expVal = new MaterialTextView(this);
        expVal.setText("− " + DB.money(db.monthSum("expense")));
        expVal.setTextColor(ContextCompat.getColor(this, R.color.expense_red));
        expVal.setTextSize(16);
        expVal.setTypeface(null, Typeface.BOLD);
        expBox.addView(expVal);

        row.addView(expBox);

        layout.addView(row);
        card.addView(layout);
        return card;
    }

    // 4. End-of-month Forecast Widget
    private View createForecastWidget() {
        FinancialForecast forecast = db.getFinancialForecast();

        MaterialCardView card = new MaterialCardView(this);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        params.setMargins(0, 0, 0, 14);
        card.setLayoutParams(params);

        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        layout.setPadding(20, 18, 20, 18);

        LinearLayout head = new LinearLayout(this);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);

        MaterialTextView title = new MaterialTextView(this);
        title.setText("Прогноз на конец месяца");
        title.setTextSize(18);
        title.setTypeface(null, Typeface.BOLD);
        title.setTextColor(ContextCompat.getColor(this, R.color.text));
        LinearLayout.LayoutParams tParams = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1.0f);
        title.setLayoutParams(tParams);
        head.addView(title);

        if (forecast.isLimitedData()) {
            MaterialTextView badge = new MaterialTextView(this);
            badge.setText("Ограниченные данные");
            badge.setTextSize(11);
            badge.setBackgroundResource(R.drawable.bg_expense_badge);
            badge.setTextColor(ContextCompat.getColor(this, R.color.expense_on_container));
            badge.setPadding(12, 4, 12, 4);
            head.addView(badge);
        }
        layout.addView(head);

        MaterialTextView val = new MaterialTextView(this);
        val.setText(DB.money(forecast.getEstimatedEndOfMonthBalance()));
        val.setTextSize(28);
        val.setTypeface(null, Typeface.BOLD);
        val.setTextColor(ContextCompat.getColor(this, forecast.getEstimatedEndOfMonthBalance() >= 0 ? R.color.primary : R.color.expense_red));
        LinearLayout.LayoutParams vParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        vParams.setMargins(0, 6, 0, 0);
        val.setLayoutParams(vParams);
        layout.addView(val);

        MaterialTextView sub = new MaterialTextView(this);
        sub.setText("Предполагаемый остаток средств (" + DB.money(forecast.getAverageDailySpending()) + "/день, осталось " + forecast.getDaysRemaining() + " дн.)");
        sub.setTextColor(ContextCompat.getColor(this, R.color.muted));
        sub.setTextSize(12);
        layout.addView(sub);

        card.addView(layout);
        return card;
    }

    // 5. Monthly Budget Widget
    private View createMonthlyBudgetWidget() {
        List<Budget> budgets = db.getAllBudgets();
        double totalLimit = 0;
        double totalSpent = 0;
        for (Budget b : budgets) {
            if (b.isEnabled()) {
                totalLimit += b.getLimitAmount();
                totalSpent += db.getMonthSpentForBudget(b.getCategory(), b.getAccountId());
            }
        }

        MaterialCardView card = new MaterialCardView(this);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        params.setMargins(0, 0, 0, 14);
        card.setLayoutParams(params);

        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        layout.setPadding(20, 18, 20, 18);

        MaterialTextView title = new MaterialTextView(this);
        title.setText("Месячный бюджет и остаток");
        title.setTextSize(18);
        title.setTypeface(null, Typeface.BOLD);
        title.setTextColor(ContextCompat.getColor(this, R.color.text));
        layout.addView(title);

        MaterialTextView info = new MaterialTextView(this);
        info.setText("Использовано " + DB.money(totalSpent) + " из " + DB.money(totalLimit));
        info.setTextSize(14);
        info.setTextColor(ContextCompat.getColor(this, R.color.muted));
        LinearLayout.LayoutParams iParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        iParams.setMargins(0, 6, 0, 0);
        info.setLayoutParams(iParams);
        layout.addView(info);

        int percent = totalLimit > 0 ? (int) Math.round(totalSpent / totalLimit * 100) : 0;
        LinearProgressIndicator bar = new LinearProgressIndicator(this);
        LinearLayout.LayoutParams bParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        bParams.setMargins(0, 10, 0, 0);
        bar.setLayoutParams(bParams);
        bar.setTrackCornerRadius(4);
        bar.setTrackThickness(8);
        bar.setMax(100);
        bar.setProgress(Math.min(100, percent));
        layout.addView(bar);

        card.addView(layout);
        card.setOnClickListener(v -> startActivity(new Intent(this, BudgetsActivity.class)));
        return card;
    }

    // 6. Savings Recommendation Widget
    private View createSavingsRecommendationWidget() {
        SavingsRecommendation rec = db.getSavingsRecommendation(0, 0, 0);

        MaterialCardView card = new MaterialCardView(this);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        params.setMargins(0, 0, 0, 14);
        card.setLayoutParams(params);

        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        layout.setPadding(20, 18, 20, 18);

        MaterialTextView title = new MaterialTextView(this);
        title.setText("Рекомендация сбережений");
        title.setTextSize(18);
        title.setTypeface(null, Typeface.BOLD);
        title.setTextColor(ContextCompat.getColor(this, R.color.text));
        layout.addView(title);

        MaterialTextView val = new MaterialTextView(this);
        val.setText(DB.money(rec.getRecommendedMonthlySavings()) + " / мес (" + DB.money(rec.getRecommendedWeeklySavings()) + " / нед)");
        val.setTextSize(16);
        val.setTypeface(null, Typeface.BOLD);
        val.setTextColor(ContextCompat.getColor(this, R.color.green));
        LinearLayout.LayoutParams vParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        vParams.setMargins(0, 6, 0, 0);
        val.setLayoutParams(vParams);
        layout.addView(val);

        MaterialTextView sub = new MaterialTextView(this);
        sub.setText("Безопасная норма откладывания (20% свободного дохода)");
        sub.setTextColor(ContextCompat.getColor(this, R.color.muted));
        sub.setTextSize(12);
        layout.addView(sub);

        card.addView(layout);
        card.setOnClickListener(v -> showSection(R.id.nav_goals));
        return card;
    }

    // 7. Budget Warnings Widget
    private View createBudgetWarningsWidget() {
        List<Budget> budgets = db.getAllBudgets();
        List<String> warnings = new ArrayList<>();

        for (Budget b : budgets) {
            if (!b.isEnabled()) continue;
            double spent = db.getMonthSpentForBudget(b.getCategory(), b.getAccountId());
            if (b.getLimitAmount() <= 0) continue;

            int percent = (int) Math.round(spent / b.getLimitAmount() * 100);
            if (percent >= b.getAlertThreshold()) {
                if (percent >= 100) {
                    warnings.add("⚠️ Превышен бюджет на «" + b.getCategory() + "»: " + percent + "%");
                } else {
                    warnings.add("⚡ Достигнут лимит на «" + b.getCategory() + "»: " + percent + "%");
                }
            }
        }

        if (warnings.isEmpty()) return null;

        MaterialCardView card = new MaterialCardView(this);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        params.setMargins(0, 0, 0, 14);
        card.setLayoutParams(params);
        card.setCardBackgroundColor(ContextCompat.getColor(this, R.color.expense_container));

        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        layout.setPadding(18, 16, 18, 16);

        MaterialTextView title = new MaterialTextView(this);
        title.setText("Предупреждения по бюджетам");
        title.setTextSize(16);
        title.setTypeface(null, Typeface.BOLD);
        title.setTextColor(ContextCompat.getColor(this, R.color.expense_on_container));
        layout.addView(title);

        for (String w : warnings) {
            MaterialTextView wText = new MaterialTextView(this);
            wText.setText(w);
            wText.setTextSize(13);
            wText.setTextColor(ContextCompat.getColor(this, R.color.expense_on_container));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            lp.setMargins(0, 4, 0, 0);
            wText.setLayoutParams(lp);
            layout.addView(wText);
        }

        card.addView(layout);
        card.setOnClickListener(v -> startActivity(new Intent(this, BudgetsActivity.class)));
        return card;
    }

    // 8. Recent Transactions Widget with Date Grouping (Today, Yesterday, Earlier)
    private View createRecentTransactionsWidget() {
        LinearLayout container = new LinearLayout(this);
        container.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        params.setMargins(0, 0, 0, 14);
        container.setLayoutParams(params);

        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);

        MaterialTextView title = new MaterialTextView(this);
        title.setText("Последние операции");
        title.setTextSize(20);
        title.setTypeface(null, Typeface.BOLD);
        title.setTextColor(ContextCompat.getColor(this, R.color.text));
        LinearLayout.LayoutParams tParams = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1.0f);
        title.setLayoutParams(tParams);
        header.addView(title);

        MaterialTextView btnSearch = new MaterialTextView(this);
        btnSearch.setText("🔍 Поиск и фильтры");
        btnSearch.setTextSize(14);
        btnSearch.setTypeface(null, Typeface.BOLD);
        btnSearch.setTextColor(ContextCompat.getColor(this, R.color.primary));
        btnSearch.setOnClickListener(v -> startActivity(new Intent(this, SearchTransactionsActivity.class)));
        header.addView(btnSearch);

        container.addView(header);

        LinearLayout list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams lParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lParams.setMargins(0, 10, 0, 0);
        list.setLayoutParams(lParams);

        Cursor c = db.recent();
        if (c.getCount() == 0) {
            MaterialTextView emptyView = new MaterialTextView(this);
            emptyView.setText("Пока нет зарегистрированных операций.");
            emptyView.setTextSize(14);
            emptyView.setGravity(Gravity.CENTER);
            emptyView.setPadding(0, 24, 0, 24);
            emptyView.setTextColor(ContextCompat.getColor(this, R.color.muted));
            list.addView(emptyView);
        } else {
            String currentGroupHeader = "";

            Calendar nowCal = Calendar.getInstance();
            Calendar todayStart = (Calendar) nowCal.clone();
            todayStart.set(Calendar.HOUR_OF_DAY, 0);
            todayStart.set(Calendar.MINUTE, 0);
            todayStart.set(Calendar.SECOND, 0);
            todayStart.set(Calendar.MILLISECOND, 0);
            long todayStartMs = todayStart.getTimeInMillis();

            Calendar yestStart = (Calendar) todayStart.clone();
            yestStart.add(Calendar.DAY_OF_YEAR, -1);
            long yestStartMs = yestStart.getTimeInMillis();

            while (c.moveToNext()) {
                long txId = c.getLong(0);
                double amount = c.getDouble(1);
                String rawType = c.getString(2);
                boolean isIncome = "income".equals(rawType);
                String category = c.getString(3);
                String note = c.getString(4);
                long dateMs = c.getLong(5);
                String accountName = c.getString(7);
                boolean isRecurring = c.getInt(9) == 1;

                int tgtIdx = c.getColumnIndex("target_account_name");
                String targetAccountName = (tgtIdx >= 0 && !c.isNull(tgtIdx)) ? c.getString(tgtIdx) : "";

                int accTypeIdx = c.getColumnIndex("account_type");
                String accountType = (accTypeIdx >= 0 && !c.isNull(accTypeIdx)) ? c.getString(accTypeIdx) : "";
                boolean isCreditCardAccount = "Кредитная карта".equalsIgnoreCase(accountType) || "CREDIT_CARD".equalsIgnoreCase(accountType);

                String groupHeader;
                if (dateMs >= todayStartMs) {
                    groupHeader = "Сегодня";
                } else if (dateMs >= yestStartMs) {
                    groupHeader = "Вчера";
                } else {
                    groupHeader = "Ранее";
                }

                if (!groupHeader.equals(currentGroupHeader)) {
                    currentGroupHeader = groupHeader;
                    MaterialTextView groupTitle = new MaterialTextView(this);
                    groupTitle.setText(groupHeader);
                    groupTitle.setTextSize(13);
                    groupTitle.setTypeface(null, Typeface.BOLD);
                    groupTitle.setTextColor(ContextCompat.getColor(this, R.color.muted));
                    LinearLayout.LayoutParams gLp = new LinearLayout.LayoutParams(
                            LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
                    gLp.setMargins(0, 8, 0, 4);
                    groupTitle.setLayoutParams(gLp);
                    list.addView(groupTitle);
                }

                MaterialCardView cardView = new MaterialCardView(this);
                LinearLayout.LayoutParams cardParams = new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT
                );
                cardParams.setMargins(0, 0, 0, 8);
                cardView.setLayoutParams(cardParams);

                LinearLayout rowLayout = new LinearLayout(this);
                rowLayout.setOrientation(LinearLayout.HORIZONTAL);
                rowLayout.setPadding(16, 14, 16, 14);
                rowLayout.setGravity(Gravity.CENTER_VERTICAL);

                View iconView = new View(this);
                LinearLayout.LayoutParams iconParams = new LinearLayout.LayoutParams(12, 12);
                iconParams.setMargins(0, 0, 14, 0);
                iconView.setLayoutParams(iconParams);
                if ("credit_payment".equalsIgnoreCase(rawType) || "transfer".equalsIgnoreCase(rawType)) {
                    iconView.setBackgroundResource(R.drawable.bg_income_badge);
                } else {
                    iconView.setBackgroundResource(isIncome ? R.drawable.bg_income_badge : R.drawable.bg_expense_badge);
                }
                rowLayout.addView(iconView);

                LinearLayout detailsLayout = new LinearLayout(this);
                detailsLayout.setOrientation(LinearLayout.VERTICAL);
                LinearLayout.LayoutParams detailsParams = new LinearLayout.LayoutParams(
                        0, LinearLayout.LayoutParams.WRAP_CONTENT, 1.0f);
                detailsLayout.setLayoutParams(detailsParams);

                LinearLayout titleRow = new LinearLayout(this);
                titleRow.setOrientation(LinearLayout.HORIZONTAL);
                titleRow.setGravity(Gravity.CENTER_VERTICAL);

                MaterialTextView categoryText = new MaterialTextView(this);
                if ("credit_payment".equalsIgnoreCase(rawType)) {
                    categoryText.setText("Погашение кредитки: " + accountName + (targetAccountName != null && !targetAccountName.isEmpty() ? " → " + targetAccountName : ""));
                } else if ("transfer".equalsIgnoreCase(rawType)) {
                    categoryText.setText("↔ Перевод: " + accountName + (targetAccountName != null && !targetAccountName.isEmpty() ? " → " + targetAccountName : ""));
                } else if (isCreditCardAccount && "expense".equalsIgnoreCase(rawType)) {
                    categoryText.setText("Покупка по кредитке: " + category + " • " + accountName);
                } else {
                    categoryText.setText(category + " • " + accountName);
                }
                categoryText.setTextSize(15);
                categoryText.setTypeface(null, Typeface.BOLD);
                categoryText.setTextColor(ContextCompat.getColor(this, R.color.text));
                titleRow.addView(categoryText);

                if (isRecurring) {
                    ImageView repeatIcon = new ImageView(this);
                    LinearLayout.LayoutParams repeatParams = new LinearLayout.LayoutParams(
                            (int) (16 * getResources().getDisplayMetrics().density),
                            (int) (16 * getResources().getDisplayMetrics().density)
                    );
                    repeatParams.setMargins((int) (6 * getResources().getDisplayMetrics().density), 0, 0, 0);
                    repeatIcon.setLayoutParams(repeatParams);
                    repeatIcon.setImageResource(R.drawable.ic_repeat);
                    titleRow.addView(repeatIcon);
                }

                detailsLayout.addView(titleRow);

                MaterialTextView subText = new MaterialTextView(this);
                String details = DB.date(dateMs) + (note == null || note.trim().isEmpty() ? "" : " • " + note);
                subText.setText(details);
                subText.setTextSize(13);
                subText.setTextColor(ContextCompat.getColor(this, R.color.muted));
                detailsLayout.addView(subText);

                rowLayout.addView(detailsLayout);

                MaterialTextView amountText = new MaterialTextView(this);
                if ("credit_payment".equalsIgnoreCase(rawType) || "transfer".equalsIgnoreCase(rawType)) {
                    amountText.setText(DB.money(amount));
                    amountText.setTextColor(ContextCompat.getColor(this, R.color.primary));
                } else if (isCreditCardAccount && "expense".equalsIgnoreCase(rawType)) {
                    amountText.setText("− " + DB.money(amount));
                    amountText.setTextColor(ContextCompat.getColor(this, R.color.expense_red));
                } else {
                    String sign = isIncome ? "+ " : "− ";
                    amountText.setText(sign + DB.money(amount));
                    amountText.setTextColor(ContextCompat.getColor(this, isIncome ? R.color.green : R.color.expense_red));
                }
                amountText.setTextSize(15);
                amountText.setTypeface(null, Typeface.BOLD);
                rowLayout.addView(amountText);

                ImageView editIcon = new ImageView(this);
                LinearLayout.LayoutParams editParams = new LinearLayout.LayoutParams(
                        (int) (20 * getResources().getDisplayMetrics().density),
                        (int) (20 * getResources().getDisplayMetrics().density)
                );
                editParams.setMargins((int) (10 * getResources().getDisplayMetrics().density), 0, 0, 0);
                editIcon.setLayoutParams(editParams);
                editIcon.setImageResource(R.drawable.ic_edit);
                editIcon.setAlpha(0.6f);
                rowLayout.addView(editIcon);

                cardView.addView(rowLayout);

                cardView.setOnClickListener(v -> {
                    Intent intent = new Intent(this, AddTransactionActivity.class);
                    intent.putExtra(AddTransactionActivity.EXTRA_TX_ID, txId);
                    startActivity(intent);
                });

                list.addView(cardView);
            }
        }
        c.close();

        container.addView(list);
        return container;
    }
}
