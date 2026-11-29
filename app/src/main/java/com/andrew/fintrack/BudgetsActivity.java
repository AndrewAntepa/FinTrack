package com.andrew.fintrack;

import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.os.Bundle;
import android.view.Gravity;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;

import com.google.android.material.appbar.MaterialToolbar;
import com.google.android.material.card.MaterialCardView;
import com.google.android.material.materialswitch.MaterialSwitch;
import com.google.android.material.progressindicator.LinearProgressIndicator;
import com.google.android.material.textview.MaterialTextView;

import java.util.List;

public class BudgetsActivity extends AppCompatActivity {
    private DB db;
    private TextView tvBudgetsSummary, tvBudgetsSpentTotal;
    private LinearLayout budgetsList;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_budgets);

        db = new DB(this);

        MaterialToolbar toolbar = findViewById(R.id.toolbar);
        toolbar.setNavigationOnClickListener(v -> finish());

        tvBudgetsSummary = findViewById(R.id.tvBudgetsSummary);
        tvBudgetsSpentTotal = findViewById(R.id.tvBudgetsSpentTotal);
        budgetsList = findViewById(R.id.budgetsList);

        findViewById(R.id.btnAddBudget).setOnClickListener(v ->
                startActivity(new Intent(this, AddEditBudgetActivity.class)));
    }

    @Override
    protected void onResume() {
        super.onResume();
        refresh();
    }

    private void refresh() {
        budgetsList.removeAllViews();
        List<Budget> list = db.getAllBudgets();

        double totalLimit = 0;
        double totalSpent = 0;

        if (list.isEmpty()) {
            tvBudgetsSummary.setText("0.00 ₽");
            tvBudgetsSpentTotal.setText("Потрачено: 0.00 ₽");

            MaterialTextView emptyView = new MaterialTextView(this);
            emptyView.setText("Бюджеты пока не созданы.\nУстановите лимит на еду, развлечения или другие категории.");
            emptyView.setTextSize(14);
            emptyView.setGravity(Gravity.CENTER);
            emptyView.setPadding(0, 32, 0, 32);
            emptyView.setTextColor(ContextCompat.getColor(this, R.color.muted));
            budgetsList.addView(emptyView);
        } else {
            for (Budget b : list) {
                double spent = db.getMonthSpentForBudget(b.getCategory(), b.getAccountId());
                if (b.isEnabled()) {
                    totalLimit += b.getLimitAmount();
                    totalSpent += spent;
                }

                MaterialCardView cardView = new MaterialCardView(this);
                LinearLayout.LayoutParams cardParams = new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT
                );
                cardParams.setMargins(0, 0, 0, 14);
                cardView.setLayoutParams(cardParams);
                cardView.setRadius(14f);
                cardView.setCardElevation(2f);
                cardView.setStrokeWidth(1);
                cardView.setStrokeColor(ContextCompat.getColor(this, R.color.line));

                LinearLayout content = new LinearLayout(this);
                content.setOrientation(LinearLayout.VERTICAL);
                content.setPadding(18, 16, 18, 16);

                // Header Row: Category / Account restriction & Switch
                LinearLayout headerRow = new LinearLayout(this);
                headerRow.setOrientation(LinearLayout.HORIZONTAL);
                headerRow.setGravity(Gravity.CENTER_VERTICAL);

                LinearLayout titleLayout = new LinearLayout(this);
                titleLayout.setOrientation(LinearLayout.VERTICAL);
                LinearLayout.LayoutParams titleParams = new LinearLayout.LayoutParams(
                        0, LinearLayout.LayoutParams.WRAP_CONTENT, 1.0f);
                titleLayout.setLayoutParams(titleParams);

                MaterialTextView categoryText = new MaterialTextView(this);
                categoryText.setText(b.getCategory());
                categoryText.setTextSize(17);
                categoryText.setTypeface(null, Typeface.BOLD);
                categoryText.setTextColor(ContextCompat.getColor(this, R.color.text));
                titleLayout.addView(categoryText);

                MaterialTextView accountText = new MaterialTextView(this);
                accountText.setText("Счёт: " + b.getAccountName());
                accountText.setTextSize(13);
                accountText.setTextColor(ContextCompat.getColor(this, R.color.muted));
                titleLayout.addView(accountText);

                headerRow.addView(titleLayout);

                MaterialSwitch enableSwitch = new MaterialSwitch(this);
                enableSwitch.setChecked(b.isEnabled());
                enableSwitch.setOnCheckedChangeListener((buttonView, isChecked) -> {
                    db.setBudgetEnabled(b.getId(), isChecked);
                    refresh();
                });
                headerRow.addView(enableSwitch);

                content.addView(headerRow);

                // Stats Row: Spent vs Limit & Percentage
                double limit = b.getLimitAmount();
                double remaining = limit - spent;
                int percent = limit > 0 ? (int) Math.round(spent / limit * 100) : 0;

                LinearLayout statsRow = new LinearLayout(this);
                statsRow.setOrientation(LinearLayout.HORIZONTAL);
                LinearLayout.LayoutParams statsParams = new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
                statsParams.setMargins(0, 12, 0, 0);
                statsRow.setLayoutParams(statsParams);

                MaterialTextView spentText = new MaterialTextView(this);
                LinearLayout.LayoutParams spentParams = new LinearLayout.LayoutParams(
                        0, LinearLayout.LayoutParams.WRAP_CONTENT, 1.0f);
                spentText.setLayoutParams(spentParams);
                spentText.setText("Потрачено: " + DB.money(spent) + " из " + DB.money(limit));
                spentText.setTextSize(14);
                spentText.setTextColor(ContextCompat.getColor(this, R.color.text));
                statsRow.addView(spentText);

                MaterialTextView percentText = new MaterialTextView(this);
                percentText.setText(percent + "%");
                percentText.setTextSize(15);
                percentText.setTypeface(null, Typeface.BOLD);

                // Warning Color States
                int indicatorColor;
                String statusMessage;

                if (percent >= 100) {
                    indicatorColor = ContextCompat.getColor(this, R.color.expense_red); // Exceeded 100%+
                    percentText.setTextColor(indicatorColor);
                    statusMessage = "⚠️ Бюджет превышен на " + DB.money(spent - limit) + "!";
                } else if (percent >= 90) {
                    indicatorColor = Color.parseColor("#EA580C"); // Critical 90–99%
                    percentText.setTextColor(indicatorColor);
                    statusMessage = "🚨 Внимание: использовано " + percent + "% бюджета!";
                } else if (percent >= 75) {
                    indicatorColor = Color.parseColor("#D97706"); // Warning 75–89%
                    percentText.setTextColor(indicatorColor);
                    statusMessage = "⚡ Вы потратили " + percent + "% бюджета на категорию «" + b.getCategory() + "».";
                } else {
                    indicatorColor = ContextCompat.getColor(this, R.color.income_green); // Normal < 75%
                    percentText.setTextColor(indicatorColor);
                    statusMessage = "👍 В пределах нормы (осталось " + DB.money(remaining) + ").";
                }

                statsRow.addView(percentText);
                content.addView(statsRow);

                // Progress Indicator
                LinearProgressIndicator progress = new LinearProgressIndicator(this);
                LinearLayout.LayoutParams progressParams = new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
                progressParams.setMargins(0, 8, 0, 0);
                progress.setLayoutParams(progressParams);
                progress.setTrackCornerRadius(4);
                progress.setTrackThickness(8);
                progress.setMax(100);
                progress.setProgress(Math.min(100, percent));
                progress.setIndicatorColor(indicatorColor);
                content.addView(progress);

                // Status Message Text
                MaterialTextView msgText = new MaterialTextView(this);
                LinearLayout.LayoutParams msgParams = new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
                msgParams.setMargins(0, 8, 0, 0);
                msgText.setLayoutParams(msgParams);
                msgText.setText(statusMessage);
                msgText.setTextSize(13);
                msgText.setTextColor(indicatorColor);
                content.addView(msgText);

                cardView.addView(content);

                cardView.setOnClickListener(v -> {
                    Intent intent = new Intent(this, AddEditBudgetActivity.class);
                    intent.putExtra(AddEditBudgetActivity.EXTRA_BUDGET_ID, b.getId());
                    startActivity(intent);
                });

                budgetsList.addView(cardView);
            }

            tvBudgetsSummary.setText(DB.money(totalLimit));
            tvBudgetsSpentTotal.setText("Использовано в сумме: " + DB.money(totalSpent) + " из " + DB.money(totalLimit));
        }
    }
}
