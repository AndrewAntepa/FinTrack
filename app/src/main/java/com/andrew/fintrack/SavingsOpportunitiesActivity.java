package com.andrew.fintrack;

import android.graphics.Typeface;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.widget.ArrayAdapter;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;

import com.andrew.fintrack.intelligence.calculator.SavingsOpportunityAnalyzer;
import com.andrew.fintrack.intelligence.model.SavingsOpportunity;
import com.google.android.material.appbar.MaterialToolbar;
import com.google.android.material.bottomsheet.BottomSheetDialog;
import com.google.android.material.card.MaterialCardView;
import com.google.android.material.chip.Chip;
import com.google.android.material.chip.ChipGroup;
import com.google.android.material.textfield.MaterialAutoCompleteTextView;
import com.google.android.material.textview.MaterialTextView;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.List;
import java.util.Locale;

public class SavingsOpportunitiesActivity extends AppCompatActivity {
    private static final String[] TIMEFRAMES = {
            "Текущий месяц",
            "Прошлый месяц",
            "Последние 3 месяца",
            "Последние 6 месяцев",
            "Текущий год"
    };

    private DB db;

    private MaterialAutoCompleteTextView timeframeSpinner, accountSpinner;
    private TextView tvTotalPotentialMonthly, tvTotalPotentialAnnual;
    private TextView headHighPotential, headRecurring, headOtherOpportunities;
    private LinearLayout containerHighPotential, containerRecurring, containerOtherOpportunities, emptyStateView;

    private List<Account> accountsList = new ArrayList<>();
    private long selectedAccountId = 0; // 0 = all accounts
    private int selectedTimeframeIndex = 0; // 0 = current month

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_savings_opportunities);

        db = new DB(this);

        MaterialToolbar toolbar = findViewById(R.id.toolbar);
        toolbar.setNavigationOnClickListener(v -> finish());

        timeframeSpinner = findViewById(R.id.timeframeSpinner);
        accountSpinner = findViewById(R.id.accountSpinner);

        tvTotalPotentialMonthly = findViewById(R.id.tvTotalPotentialMonthly);
        tvTotalPotentialAnnual = findViewById(R.id.tvTotalPotentialAnnual);

        headHighPotential = findViewById(R.id.headHighPotential);
        headRecurring = findViewById(R.id.headRecurring);
        headOtherOpportunities = findViewById(R.id.headOtherOpportunities);

        containerHighPotential = findViewById(R.id.containerHighPotential);
        containerRecurring = findViewById(R.id.containerRecurring);
        containerOtherOpportunities = findViewById(R.id.containerOtherOpportunities);
        emptyStateView = findViewById(R.id.emptyStateView);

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
        for (Account a : accountsList) accNames.add(a.getName());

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
        long[] range = getTimeframeRange(selectedTimeframeIndex);
        long start = range[0];
        long end = range[1];

        List<SavingsOpportunity> opportunities = SavingsOpportunityAnalyzer.analyze(db, start, end, selectedAccountId);

        double totalMonthlyPotential = SavingsOpportunityAnalyzer.calculateTotalMonthlyPotential(opportunities);
        double totalAnnualPotential = totalMonthlyPotential * 12.0;

        tvTotalPotentialMonthly.setText("≈ " + DB.money(totalMonthlyPotential) + " / месяц");
        tvTotalPotentialAnnual.setText("≈ " + DB.money(totalAnnualPotential) + " / год");

        renderOpportunities(opportunities);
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

    private void renderOpportunities(List<SavingsOpportunity> list) {
        containerHighPotential.removeAllViews();
        containerRecurring.removeAllViews();
        containerOtherOpportunities.removeAllViews();

        if (list == null || list.isEmpty()) {
            emptyStateView.setVisibility(View.VISIBLE);
            headHighPotential.setVisibility(View.GONE);
            headRecurring.setVisibility(View.GONE);
            headOtherOpportunities.setVisibility(View.GONE);
            return;
        }

        emptyStateView.setVisibility(View.GONE);

        int highCount = 0;
        int recCount = 0;
        int otherCount = 0;

        for (SavingsOpportunity opp : list) {
            MaterialCardView cardView = createOpportunityCard(opp);

            if (opp.getPriority() == SavingsOpportunity.Priority.HIGH && opp.getType() != SavingsOpportunity.Type.RECURRING_SUBSCRIPTION) {
                containerHighPotential.addView(cardView);
                highCount++;
            } else if (opp.getType() == SavingsOpportunity.Type.RECURRING_SUBSCRIPTION) {
                containerRecurring.addView(cardView);
                recCount++;
            } else {
                containerOtherOpportunities.addView(cardView);
                otherCount++;
            }
        }

        headHighPotential.setVisibility(highCount > 0 ? View.VISIBLE : View.GONE);
        headRecurring.setVisibility(recCount > 0 ? View.VISIBLE : View.GONE);
        headOtherOpportunities.setVisibility(otherCount > 0 ? View.VISIBLE : View.GONE);
    }

    private MaterialCardView createOpportunityCard(SavingsOpportunity opp) {
        MaterialCardView cardView = new MaterialCardView(this);
        LinearLayout.LayoutParams cardParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        cardParams.setMargins(0, 0, 0, 10);
        cardView.setLayoutParams(cardParams);
        cardView.setRadius(16f);
        cardView.setCardElevation(1f);
        cardView.setStrokeWidth(1);
        cardView.setStrokeColor(ContextCompat.getColor(this, R.color.line));

        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        layout.setPadding(16, 14, 16, 14);

        // Header Row
        LinearLayout titleRow = new LinearLayout(this);
        titleRow.setOrientation(LinearLayout.HORIZONTAL);
        titleRow.setGravity(Gravity.CENTER_VERTICAL);

        MaterialTextView titleText = new MaterialTextView(this);
        titleText.setText(opp.getTitle());
        titleText.setTextSize(15);
        titleText.setTypeface(null, Typeface.BOLD);
        titleText.setTextColor(ContextCompat.getColor(this, R.color.text));
        LinearLayout.LayoutParams tLp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1.0f);
        titleText.setLayoutParams(tLp);
        titleRow.addView(titleText);

        MaterialTextView arrowText = new MaterialTextView(this);
        arrowText.setText(" > ");
        arrowText.setTextSize(16);
        arrowText.setTypeface(null, Typeface.BOLD);
        arrowText.setTextColor(ContextCompat.getColor(this, R.color.muted));
        titleRow.addView(arrowText);

        layout.addView(titleRow);

        // Description
        MaterialTextView descText = new MaterialTextView(this);
        descText.setText(opp.getDescription());
        descText.setTextSize(13);
        descText.setTextColor(ContextCompat.getColor(this, R.color.muted));
        LinearLayout.LayoutParams dLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        dLp.setMargins(0, 4, 0, 0);
        descText.setLayoutParams(dLp);
        layout.addView(descText);

        // Potential Row
        LinearLayout potRow = new LinearLayout(this);
        potRow.setOrientation(LinearLayout.HORIZONTAL);
        potRow.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams pLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        pLp.setMargins(0, 10, 0, 0);
        potRow.setLayoutParams(pLp);

        MaterialTextView potLabel = new MaterialTextView(this);
        potLabel.setText("Потенциал экономии: ");
        potLabel.setTextSize(13);
        potLabel.setTextColor(ContextCompat.getColor(this, R.color.text));

        MaterialTextView potVal = new MaterialTextView(this);
        potVal.setText("≈ " + DB.money(opp.getPotentialMonthlySaving()) + " / мес");
        potVal.setTextSize(14);
        potVal.setTypeface(null, Typeface.BOLD);
        potVal.setTextColor(ContextCompat.getColor(this, R.color.income_green));

        potRow.addView(potLabel);
        potRow.addView(potVal);
        layout.addView(potRow);

        cardView.addView(layout);
        cardView.setOnClickListener(v -> showOpportunityDetailSheet(opp));

        return cardView;
    }

    private void showOpportunityDetailSheet(SavingsOpportunity opp) {
        BottomSheetDialog dialog = new BottomSheetDialog(this);
        View view = getLayoutInflater().inflate(R.layout.layout_savings_opportunity_detail, null);
        dialog.setContentView(view);

        TextView tvTitle = view.findViewById(R.id.tvDetailTitle);
        TextView tvCategory = view.findViewById(R.id.tvDetailCategoryBadge);
        TextView tvPriority = view.findViewById(R.id.tvDetailPriorityBadge);
        TextView tvReason = view.findViewById(R.id.tvDetailReason);

        TextView tvCurrent = view.findViewById(R.id.tvDetailCurrentAmount);
        TextView tvBaseline = view.findViewById(R.id.tvDetailBaselineAmount);

        ChipGroup chipGroup = view.findViewById(R.id.chipGroupPct);
        TextView tvCalcMonthly = view.findViewById(R.id.tvCalcMonthlySaving);
        TextView tvCalcAnnual = view.findViewById(R.id.tvCalcAnnualSaving);

        tvTitle.setText(opp.getTitle());
        tvCategory.setText("🏷️ " + opp.getCategory());
        tvPriority.setText(opp.getPriorityLabel());

        tvReason.setText(opp.getReason() + "\n\n" + opp.getCalculationExplanation());

        tvCurrent.setText(DB.money(opp.getCurrentAmount()));
        tvBaseline.setText(opp.getBaselineAmount() > 0 ? DB.money(opp.getBaselineAmount()) : "—");

        updateCalculatorResults(opp.getCurrentAmount(), 0.20, tvCalcMonthly, tvCalcAnnual);

        chipGroup.setOnCheckedStateChangeListener((group, checkedIds) -> {
            if (checkedIds.isEmpty()) return;
            int chipId = checkedIds.get(0);
            double pct = 0.20;
            if (chipId == R.id.chip10) pct = 0.10;
            else if (chipId == R.id.chip20) pct = 0.20;
            else if (chipId == R.id.chip30) pct = 0.30;
            else if (chipId == R.id.chip50) pct = 0.50;

            updateCalculatorResults(opp.getCurrentAmount(), pct, tvCalcMonthly, tvCalcAnnual);
        });

        dialog.show();
    }

    private void updateCalculatorResults(double currentAmount, double reductionPct, TextView tvMonthly, TextView tvAnnual) {
        double monthlySaving = Math.round(currentAmount * reductionPct);
        double annualSaving = monthlySaving * 12.0;

        tvMonthly.setText("≈ " + DB.money(monthlySaving) + " / мес");
        tvAnnual.setText("≈ " + DB.money(annualSaving) + " / год");
    }
}
