package com.andrew.fintrack;

import android.app.DatePickerDialog;
import android.graphics.Typeface;
import android.os.Bundle;
import android.view.View;
import android.widget.ArrayAdapter;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;

import com.google.android.material.appbar.MaterialToolbar;
import com.google.android.material.card.MaterialCardView;
import com.google.android.material.progressindicator.LinearProgressIndicator;
import com.google.android.material.textfield.MaterialAutoCompleteTextView;
import com.google.android.material.textfield.TextInputEditText;
import com.google.android.material.textview.MaterialTextView;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Date;
import java.util.List;
import java.util.Locale;

public class BalanceHistoryActivity extends AppCompatActivity {
    private static final String[] TIMEFRAMES = {
            "Текущий месяц",
            "Прошлый месяц",
            "Последние 3 месяца",
            "Последние 6 месяцев",
            "Текущий год",
            "Прошлый год",
            "Произвольный период"
    };

    private DB db;

    private MaterialAutoCompleteTextView timeframeSpinner, accountSpinner;
    private LinearLayout customDateRangeLayout, chartBarsContainer;
    private TextInputEditText startDateEdit, endDateEdit;

    private TextView tvStartBalance, tvEndBalance, tvMaxBalance, tvMinBalance, tvPeriodChange;
    private TextView tvSelectedPointDate, tvSelectedPointBalance;

    private List<Account> accountsList = new ArrayList<>();
    private long selectedAccountId = 0; // 0 = all accounts
    private int selectedTimeframeIndex = 0; // 0 = current month

    private long customStartTimestamp = 0;
    private long customEndTimestamp = 0;

    private final SimpleDateFormat dateFormat = new SimpleDateFormat("dd.MM.yyyy", Locale.getDefault());
    private View selectedBarRow = null;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_balance_history);

        db = new DB(this);

        MaterialToolbar toolbar = findViewById(R.id.toolbar);
        toolbar.setNavigationOnClickListener(v -> finish());

        timeframeSpinner = findViewById(R.id.timeframeSpinner);
        accountSpinner = findViewById(R.id.accountSpinner);
        customDateRangeLayout = findViewById(R.id.customDateRangeLayout);
        chartBarsContainer = findViewById(R.id.chartBarsContainer);

        startDateEdit = findViewById(R.id.startDateEdit);
        endDateEdit = findViewById(R.id.endDateEdit);

        tvStartBalance = findViewById(R.id.tvStartBalance);
        tvEndBalance = findViewById(R.id.tvEndBalance);
        tvMaxBalance = findViewById(R.id.tvMaxBalance);
        tvMinBalance = findViewById(R.id.tvMinBalance);
        tvPeriodChange = findViewById(R.id.tvPeriodChange);

        tvSelectedPointDate = findViewById(R.id.tvSelectedPointDate);
        tvSelectedPointBalance = findViewById(R.id.tvSelectedPointBalance);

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
            if (position == 6) { // Custom date range
                customDateRangeLayout.setVisibility(View.VISIBLE);
                if (customStartTimestamp == 0) {
                    Calendar cal = Calendar.getInstance();
                    cal.add(Calendar.MONTH, -1);
                    customStartTimestamp = cal.getTimeInMillis();
                    customEndTimestamp = System.currentTimeMillis();
                    startDateEdit.setText(dateFormat.format(new Date(customStartTimestamp)));
                    endDateEdit.setText(dateFormat.format(new Date(customEndTimestamp)));
                }
            } else {
                customDateRangeLayout.setVisibility(View.GONE);
            }
            refresh();
        });

        startDateEdit.setOnClickListener(v -> {
            Calendar cal = Calendar.getInstance();
            if (customStartTimestamp > 0) cal.setTimeInMillis(customStartTimestamp);
            new DatePickerDialog(this, (view, year, month, day) -> {
                Calendar sel = Calendar.getInstance();
                sel.set(year, month, day, 0, 0, 0);
                customStartTimestamp = sel.getTimeInMillis();
                startDateEdit.setText(dateFormat.format(sel.getTime()));
                refresh();
            }, cal.get(Calendar.YEAR), cal.get(Calendar.MONTH), cal.get(Calendar.DAY_OF_MONTH)).show();
        });

        endDateEdit.setOnClickListener(v -> {
            Calendar cal = Calendar.getInstance();
            if (customEndTimestamp > 0) cal.setTimeInMillis(customEndTimestamp);
            new DatePickerDialog(this, (view, year, month, day) -> {
                Calendar sel = Calendar.getInstance();
                sel.set(year, month, day, 23, 59, 59);
                customEndTimestamp = sel.getTimeInMillis();
                endDateEdit.setText(dateFormat.format(sel.getTime()));
                refresh();
            }, cal.get(Calendar.YEAR), cal.get(Calendar.MONTH), cal.get(Calendar.DAY_OF_MONTH)).show();
        });

        accountsList = db.getAllAccounts();
        List<String> accNames = new ArrayList<>();
        accNames.add("Все счета (Общий баланс)");
        for (Account a : accountsList) {
            accNames.add(a.getName());
        }

        ArrayAdapter<String> accAdapter = new ArrayAdapter<>(
                this, android.R.layout.simple_dropdown_item_1line, accNames);
        accountSpinner.setAdapter(accAdapter);
        accountSpinner.setText("Все счета (Общий баланс)", false);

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
        long[] range = getTimeframeRange(selectedTimeframeIndex);
        long start = range[0];
        long end = range[1];

        BalanceHistoryResult historyResult = db.getBalanceHistoryDetails(start, end, selectedAccountId);

        tvStartBalance.setText(DB.money(historyResult.getStartBalance()));
        tvEndBalance.setText(DB.money(historyResult.getEndBalance()));
        tvMaxBalance.setText(DB.money(historyResult.getMaxBalance()));
        tvMinBalance.setText(DB.money(historyResult.getMinBalance()));

        double change = historyResult.getPeriodChange();
        String changeSign = change >= 0 ? "+ " : "";
        tvPeriodChange.setText(changeSign + DB.money(change));
        tvPeriodChange.setTextColor(ContextCompat.getColor(this, change >= 0 ? R.color.green : R.color.expense_red));

        renderChart(historyResult.getPoints(), historyResult.getMaxBalance());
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
            case 5: // Previous year
                cal.add(Calendar.YEAR, -1);
                cal.set(Calendar.DAY_OF_YEAR, 1);
                start = cal.getTimeInMillis();

                cal.set(Calendar.DAY_OF_YEAR, cal.getActualMaximum(Calendar.DAY_OF_YEAR));
                cal.set(Calendar.HOUR_OF_DAY, 23);
                cal.set(Calendar.MINUTE, 59);
                cal.set(Calendar.SECOND, 59);
                end = cal.getTimeInMillis();
                break;
            case 6: // Custom
                start = customStartTimestamp > 0 ? customStartTimestamp : cal.getTimeInMillis();
                end = customEndTimestamp > 0 ? customEndTimestamp : System.currentTimeMillis();
                break;
            case 0: // Current month
            default:
                cal.set(Calendar.DAY_OF_MONTH, 1);
                start = cal.getTimeInMillis();
                break;
        }

        return new long[]{start, end};
    }

    private void renderChart(List<DB.BalancePoint> points, double maxBal) {
        chartBarsContainer.removeAllViews();
        selectedBarRow = null;

        if (points == null || points.isEmpty()) {
            MaterialTextView emptyView = new MaterialTextView(this);
            emptyView.setText("Нет данных о балансе за выбранный период.");
            emptyView.setTextColor(ContextCompat.getColor(this, R.color.muted));
            emptyView.setTextSize(14);
            emptyView.setPadding(0, 32, 0, 32);
            chartBarsContainer.addView(emptyView);
            return;
        }

        double safeMax = Math.max(1.0, Math.abs(maxBal));

        int step = Math.max(1, points.size() / 30);

        for (int i = 0; i < points.size(); i += step) {
            final DB.BalancePoint pt = points.get(i);
            double bal = pt.getBalance();
            int percent = (int) Math.round(Math.max(0, bal) / safeMax * 100);

            MaterialCardView rowCard = new MaterialCardView(this);
            LinearLayout.LayoutParams cardParams = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            cardParams.setMargins(0, 0, 0, 8);
            rowCard.setLayoutParams(cardParams);
            rowCard.setRadius(10f);
            rowCard.setCardElevation(0f);
            rowCard.setStrokeWidth(1);
            rowCard.setStrokeColor(ContextCompat.getColor(this, R.color.line));

            LinearLayout itemLayout = new LinearLayout(this);
            itemLayout.setOrientation(LinearLayout.VERTICAL);
            itemLayout.setPadding(14, 10, 14, 10);

            LinearLayout textRow = new LinearLayout(this);
            textRow.setOrientation(LinearLayout.HORIZONTAL);

            MaterialTextView dateText = new MaterialTextView(this);
            dateText.setText(pt.getDateLabel());
            dateText.setTextSize(13);
            dateText.setTypeface(null, Typeface.BOLD);
            dateText.setTextColor(ContextCompat.getColor(this, R.color.text));
            LinearLayout.LayoutParams dLp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1.0f);
            dateText.setLayoutParams(dLp);

            MaterialTextView balText = new MaterialTextView(this);
            balText.setText(DB.money(bal));
            balText.setTextSize(13);
            balText.setTypeface(null, Typeface.BOLD);
            balText.setTextColor(ContextCompat.getColor(this, bal >= 0 ? R.color.text : R.color.expense_red));

            textRow.addView(dateText);
            textRow.addView(balText);
            itemLayout.addView(textRow);

            LinearProgressIndicator bar = new LinearProgressIndicator(this);
            LinearLayout.LayoutParams barLp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            barLp.setMargins(0, 6, 0, 0);
            bar.setLayoutParams(barLp);
            bar.setTrackCornerRadius(4);
            bar.setTrackThickness(6);
            bar.setMax(100);
            bar.setProgress(Math.max(2, percent));
            itemLayout.addView(bar);

            rowCard.addView(itemLayout);

            rowCard.setOnClickListener(v -> {
                if (selectedBarRow != null) {
                    ((MaterialCardView) selectedBarRow).setStrokeColor(ContextCompat.getColor(this, R.color.line));
                }
                selectedBarRow = rowCard;
                rowCard.setStrokeColor(ContextCompat.getColor(this, R.color.primary));

                tvSelectedPointDate.setText("Баланс на " + pt.getDateLabel());
                tvSelectedPointBalance.setText(DB.money(pt.getBalance()));
            });

            // Select latest point by default
            if (i + step >= points.size()) {
                tvSelectedPointDate.setText("Баланс на " + pt.getDateLabel() + " (Текущая точка)");
                tvSelectedPointBalance.setText(DB.money(pt.getBalance()));
            }

            chartBarsContainer.addView(rowCard);
        }
    }
}
