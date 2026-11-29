package com.andrew.fintrack;

import android.content.Intent;
import android.graphics.Typeface;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.widget.ArrayAdapter;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;

import com.google.android.material.appbar.MaterialToolbar;
import com.google.android.material.bottomsheet.BottomSheetDialog;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.card.MaterialCardView;
import com.google.android.material.progressindicator.LinearProgressIndicator;
import com.google.android.material.textfield.MaterialAutoCompleteTextView;
import com.google.android.material.textfield.TextInputEditText;
import com.google.android.material.textfield.TextInputLayout;
import com.google.android.material.textview.MaterialTextView;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

public class GoalActivity extends AppCompatActivity {
    private DB db;

    private TextView tvFreelyAvailableMoney, tvTotalReservedMoney, tvRecommendedMonthlySavings;
    private TextView tvOverallProgressText, tvConflictMessage, tvGoalExplanation;
    private LinearProgressIndicator progressOverallGoals;
    private View conflictWarningCard;
    private LinearLayout goalsListContainer;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_goal);

        db = new DB(this);

        MaterialToolbar toolbar = findViewById(R.id.toolbar);
        toolbar.setNavigationOnClickListener(v -> finish());

        tvFreelyAvailableMoney = findViewById(R.id.tvFreelyAvailableMoney);
        tvTotalReservedMoney = findViewById(R.id.tvTotalReservedMoney);
        tvRecommendedMonthlySavings = findViewById(R.id.tvRecommendedMonthlySavings);

        tvOverallProgressText = findViewById(R.id.tvOverallProgressText);
        progressOverallGoals = findViewById(R.id.progressOverallGoals);

        conflictWarningCard = findViewById(R.id.conflictWarningCard);
        tvConflictMessage = findViewById(R.id.tvConflictMessage);

        tvGoalExplanation = findViewById(R.id.tvGoalExplanation);
        goalsListContainer = findViewById(R.id.goalsListContainer);

        findViewById(R.id.btnCreateGoal).setOnClickListener(v ->
                startActivity(new Intent(this, AddEditGoalActivity.class)));
    }

    @Override
    protected void onResume() {
        super.onResume();
        refresh();
    }

    private void refresh() {
        double freelyAvailable = db.getFreelyAvailableMoney();
        double totalReserved = db.getTotalReservedGoalMoney();
        SavingsRecommendation rec = db.getSavingsRecommendation(0, 0, 0);

        tvFreelyAvailableMoney.setText(DB.money(freelyAvailable));
        tvTotalReservedMoney.setText(DB.money(totalReserved));
        tvRecommendedMonthlySavings.setText(DB.money(rec.getRecommendedMonthlySavings()) + " / мес");

        renderGoals(rec.getRecommendedMonthlySavings(), rec);
    }

    private void renderGoals(double totalAvailableSavings, SavingsRecommendation rec) {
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

        // Conflict Detection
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
            cardView.setCardElevation(2f);
            cardView.setStrokeWidth(1);
            cardView.setStrokeColor(ContextCompat.getColor(this, R.color.line));

            if (g.isArchived()) {
                cardView.setAlpha(0.6f);
            }

            LinearLayout layout = new LinearLayout(this);
            layout.setOrientation(LinearLayout.VERTICAL);
            layout.setPadding(18, 18, 18, 18);

            // Title Row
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

            // Priority Badge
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

            // Setting badge indicator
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

            // Progress text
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

            // Progress Bar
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

            // Recommended contribution for this goal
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

            // Target Date text
            if (g.getTargetDate() > 0) {
                MaterialTextView dateText = new MaterialTextView(this);
                dateText.setText("Целевой срок: " + DB.date(g.getTargetDate()));
                dateText.setTextSize(13);
                dateText.setTextColor(ContextCompat.getColor(this, R.color.muted));
                layout.addView(dateText);
            }

            // Action Buttons Row (Add money, Withdraw)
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
            btnSub.setText("− Снять");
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
                refresh();
            } else {
                Toast.makeText(this, " Ошибка выполнения операции", Toast.LENGTH_SHORT).show();
            }
        });

        dialog.show();
    }
}
