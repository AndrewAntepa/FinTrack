package com.andrew.fintrack;

import android.content.Intent;
import android.graphics.Typeface;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.widget.ArrayAdapter;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;

import com.google.android.material.appbar.MaterialToolbar;
import com.google.android.material.bottomsheet.BottomSheetDialog;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.button.MaterialButtonToggleGroup;
import com.google.android.material.card.MaterialCardView;
import com.google.android.material.progressindicator.LinearProgressIndicator;
import com.google.android.material.textfield.MaterialAutoCompleteTextView;
import com.google.android.material.textfield.TextInputEditText;
import com.google.android.material.textfield.TextInputLayout;
import com.google.android.material.textview.MaterialTextView;
import com.andrew.fintrack.sync.SyncRepository;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

public class DebtsActivity extends AppCompatActivity {
    private DB db;
    private SyncRepository syncRepository;

    private TextView tvTotalOwedToMe, tvTotalIOwe, tvNetDebtPosition;
    private MaterialButtonToggleGroup toggleFilterType;
    private LinearLayout debtsListContainer;
    private LinearLayout repaidSectionHeader, repaidListContainer;
    private TextView tvRepaidSectionTitle;
    private ImageView ivRepaidChevron;
    private MaterialButton btnAddDebt;

    private String filterType = "all"; // "all", "OWED_TO_ME", "I_OWE"
    private boolean isRepaidSectionExpanded = false;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_debts);

        db = new DB(this);
        syncRepository = SyncRepository.getInstance(this);

        MaterialToolbar toolbar = findViewById(R.id.toolbar);
        toolbar.setNavigationOnClickListener(v -> finish());

        tvTotalOwedToMe = findViewById(R.id.tvTotalOwedToMe);
        tvTotalIOwe = findViewById(R.id.tvTotalIOwe);
        tvNetDebtPosition = findViewById(R.id.tvNetDebtPosition);

        toggleFilterType = findViewById(R.id.toggleFilterType);
        debtsListContainer = findViewById(R.id.debtsListContainer);

        repaidSectionHeader = findViewById(R.id.repaidSectionHeader);
        repaidListContainer = findViewById(R.id.repaidListContainer);
        tvRepaidSectionTitle = findViewById(R.id.tvRepaidSectionTitle);
        ivRepaidChevron = findViewById(R.id.ivRepaidChevron);

        btnAddDebt = findViewById(R.id.btnAddDebt);
        btnAddDebt.setOnClickListener(v ->
                startActivity(new Intent(this, AddEditDebtActivity.class)));

        findViewById(R.id.btnToggleRepaidSection).setOnClickListener(v -> toggleRepaidSection());

        toggleFilterType.addOnButtonCheckedListener((group, checkedId, isChecked) -> {
            if (isChecked) {
                if (checkedId == R.id.btnFilterOwedToMe) {
                    filterType = Debt.TYPE_OWED_TO_ME;
                } else if (checkedId == R.id.btnFilterIOwe) {
                    filterType = Debt.TYPE_I_OWE;
                } else {
                    filterType = "all";
                }
                refresh();
            }
        });
    }

    @Override
    protected void onResume() {
        super.onResume();
        refresh();
    }

    private void toggleRepaidSection() {
        isRepaidSectionExpanded = !isRepaidSectionExpanded;
        repaidListContainer.setVisibility(isRepaidSectionExpanded ? View.VISIBLE : View.GONE);
        ivRepaidChevron.setRotation(isRepaidSectionExpanded ? 90f : 0f);
    }

    private void refresh() {
        // Summary totals calculated from OUTSTANDING / ACTIVE debts only
        double totalOwedToMe = db.getTotalOwedToMe();
        double totalIOwe = db.getTotalIOwe();
        double netPosition = totalOwedToMe - totalIOwe;

        tvTotalOwedToMe.setText(DB.money(totalOwedToMe));
        tvTotalIOwe.setText(DB.money(totalIOwe));
        tvNetDebtPosition.setText("Чистая позиция по активным долгам: " + (netPosition >= 0 ? "+" : "") + DB.money(netPosition));

        renderDebts();
    }

    private void renderDebts() {
        debtsListContainer.removeAllViews();
        repaidListContainer.removeAllViews();

        List<Debt> allDebts = db.getAllDebts();

        List<Debt> activeDebts = new ArrayList<>();
        List<Debt> repaidDebts = new ArrayList<>();

        for (Debt d : allDebts) {
            if ("all".equalsIgnoreCase(filterType) || d.getType().equalsIgnoreCase(filterType)) {
                if (d.isFullyRepaid()) {
                    repaidDebts.add(d);
                } else {
                    activeDebts.add(d);
                }
            }
        }

        // Render Active Debts List
        if (activeDebts.isEmpty()) {
            MaterialTextView emptyView = new MaterialTextView(this);
            emptyView.setText("Активных записей о долгах нет.\nНажмите «＋ Добавить долг», чтобы создать первую запись.");
            emptyView.setTextSize(14);
            emptyView.setGravity(Gravity.CENTER);
            emptyView.setPadding(0, 32, 0, 32);
            emptyView.setTextColor(ContextCompat.getColor(this, R.color.muted));
            debtsListContainer.addView(emptyView);
        } else {
            for (Debt d : activeDebts) {
                debtsListContainer.addView(createDebtCardView(d, false));
            }
        }

        // Render Repaid Debts Section
        if (repaidDebts.isEmpty()) {
            repaidSectionHeader.setVisibility(View.GONE);
        } else {
            repaidSectionHeader.setVisibility(View.VISIBLE);
            tvRepaidSectionTitle.setText("Погашенные долги (" + repaidDebts.size() + ")");
            for (Debt d : repaidDebts) {
                repaidListContainer.addView(createDebtCardView(d, true));
            }
        }
    }

    private View createDebtCardView(Debt d, boolean isRepaidItem) {
        MaterialCardView cardView = new MaterialCardView(this);
        LinearLayout.LayoutParams cardParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        cardParams.setMargins(0, 0, 0, 14);
        cardView.setLayoutParams(cardParams);
        cardView.setRadius(16f);
        cardView.setCardElevation(2f);
        cardView.setStrokeWidth(1);
        cardView.setStrokeColor(ContextCompat.getColor(this, R.color.line));

        if (isRepaidItem) {
            cardView.setAlpha(0.7f);
        }

        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        layout.setPadding(18, 18, 18, 18);

        // Title Row
        LinearLayout titleRow = new LinearLayout(this);
        titleRow.setOrientation(LinearLayout.HORIZONTAL);
        titleRow.setGravity(Gravity.CENTER_VERTICAL);

        MaterialTextView nameText = new MaterialTextView(this);
        nameText.setText("👤 " + d.getPersonName());
        nameText.setTextSize(18);
        nameText.setTypeface(null, Typeface.BOLD);
        nameText.setTextColor(ContextCompat.getColor(this, R.color.text));
        LinearLayout.LayoutParams nLp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1.0f);
        nameText.setLayoutParams(nLp);
        titleRow.addView(nameText);

        // Type Badge
        MaterialTextView typeBadge = new MaterialTextView(this);
        typeBadge.setText(d.isOwedToMe() ? " Мне должны " : " Я должен ");
        typeBadge.setTextSize(11);
        typeBadge.setTypeface(null, Typeface.BOLD);
        typeBadge.setBackgroundResource(d.isOwedToMe() ? R.drawable.bg_income_badge : R.drawable.bg_expense_badge);
        typeBadge.setTextColor(ContextCompat.getColor(this, d.isOwedToMe() ? R.color.text : R.color.expense_on_container));
        typeBadge.setPadding(10, 4, 10, 4);
        titleRow.addView(typeBadge);

        if (isRepaidItem) {
            MaterialTextView badge = new MaterialTextView(this);
            badge.setText(" 🎉 Погашен");
            badge.setTextSize(11);
            badge.setTypeface(null, Typeface.BOLD);
            badge.setTextColor(ContextCompat.getColor(this, R.color.income_green));
            titleRow.addView(badge);
        }

        layout.addView(titleRow);

        // Description if present
        if (d.getDescription() != null && !d.getDescription().trim().isEmpty()) {
            MaterialTextView descText = new MaterialTextView(this);
            descText.setText(d.getDescription());
            descText.setTextSize(12);
            descText.setTextColor(ContextCompat.getColor(this, R.color.muted));
            LinearLayout.LayoutParams descLp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            descLp.setMargins(0, 4, 0, 0);
            descText.setLayoutParams(descLp);
            layout.addView(descText);
        }

        // Remaining & Original Info Text
        MaterialTextView amountText = new MaterialTextView(this);
        if (isRepaidItem) {
            amountText.setText("Погашено полностью: " + DB.money(d.getOriginalAmount()));
        } else {
            amountText.setText("Осталось: " + DB.money(d.getRemainingAmount()) + " из " + DB.money(d.getOriginalAmount()));
        }
        amountText.setTextSize(15);
        amountText.setTypeface(null, Typeface.BOLD);
        amountText.setTextColor(ContextCompat.getColor(this, d.isOwedToMe() ? R.color.income_green : R.color.expense_red));
        LinearLayout.LayoutParams amtLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        amtLp.setMargins(0, 10, 0, 0);
        amountText.setLayoutParams(amtLp);
        layout.addView(amountText);

        // Progress Bar
        LinearProgressIndicator bar = new LinearProgressIndicator(this);
        LinearLayout.LayoutParams bParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        bParams.setMargins(0, 8, 0, 0);
        bar.setLayoutParams(bParams);
        bar.setTrackCornerRadius(4);
        bar.setTrackThickness(8);
        bar.setMax(100);
        bar.setProgress(Math.min(100, d.getPercentRepaid()));
        layout.addView(bar);

        // Action Row
        if (!isRepaidItem) {
            LinearLayout actionsRow = new LinearLayout(this);
            actionsRow.setOrientation(LinearLayout.HORIZONTAL);
            LinearLayout.LayoutParams actParams = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            actParams.setMargins(0, 14, 0, 0);
            actionsRow.setLayoutParams(actParams);

            MaterialButton btnRepay = new MaterialButton(this, null, com.google.android.material.R.attr.borderlessButtonStyle);
            if (d.isOwedToMe()) {
                btnRepay.setText("＋ Получить возврат");
                btnRepay.setTextColor(ContextCompat.getColor(this, R.color.green));
            } else {
                btnRepay.setText("− Погасить долг");
                btnRepay.setTextColor(ContextCompat.getColor(this, R.color.expense_red));
            }
            btnRepay.setOnClickListener(v -> showRepaymentSheet(d));
            actionsRow.addView(btnRepay);

            layout.addView(actionsRow);
        }

        cardView.addView(layout);

        cardView.setOnClickListener(v -> {
            Intent intent = new Intent(this, AddEditDebtActivity.class);
            intent.putExtra(AddEditDebtActivity.EXTRA_DEBT_ID, d.getId());
            startActivity(intent);
        });

        return cardView;
    }

    private void showRepaymentSheet(Debt debt) {
        List<Account> accounts = db.getAllAccounts();
        if (accounts.isEmpty()) {
            Toast.makeText(this, "У вас нет доступных счетов для проведения операции", Toast.LENGTH_LONG).show();
            return;
        }

        BottomSheetDialog dialog = new BottomSheetDialog(this);
        View view = getLayoutInflater().inflate(R.layout.layout_repay_debt_sheet, null);
        dialog.setContentView(view);

        TextView tvTitle = view.findViewById(R.id.tvRepayDebtTitle);
        TextView tvPersonName = view.findViewById(R.id.tvDebtPersonName);
        TextView tvRemainingInfo = view.findViewById(R.id.tvDebtRemainingInfo);
        TextInputLayout accountInputLayout = view.findViewById(R.id.accountInputLayout);
        MaterialAutoCompleteTextView spinnerAccount = view.findViewById(R.id.spinnerRepayAccount);
        TextInputEditText etAmount = view.findViewById(R.id.etRepayAmount);

        boolean isIOwe = debt.isIOwe();
        tvTitle.setText(isIOwe ? "Погасить долг" : "Получить возврат долга");
        tvPersonName.setText("👤 " + debt.getPersonName());
        tvRemainingInfo.setText("Остаток долга: " + DB.money(debt.getRemainingAmount()) + " из " + DB.money(debt.getOriginalAmount()));
        accountInputLayout.setHint(isIOwe ? "Счёт списывания" : "Счёт зачисления");

        List<String> accountLabels = new ArrayList<>();
        for (Account a : accounts) {
            accountLabels.add(a.getName() + " (" + DB.money(a.isCreditCard() ? a.getAvailableCredit() : a.getBalance()) + ")");
        }

        ArrayAdapter<String> adapter = new ArrayAdapter<>(this, android.R.layout.simple_dropdown_item_1line, accountLabels);
        spinnerAccount.setAdapter(adapter);
        spinnerAccount.setText(accountLabels.get(0), false);

        etAmount.setText(String.format(Locale.US, "%.2f", debt.getRemainingAmount()));

        view.findViewById(R.id.btnRepayFull).setOnClickListener(v ->
                etAmount.setText(String.format(Locale.US, "%.2f", debt.getRemainingAmount())));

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

            if (amount > debt.getRemainingAmount() + 0.01) {
                Toast.makeText(this, "Сумма операции не может превышать остаток долга (" + DB.money(debt.getRemainingAmount()) + ")", Toast.LENGTH_LONG).show();
                return;
            }

            String selectedLabel = spinnerAccount.getText() != null ? spinnerAccount.getText().toString() : "";
            long selectedAccountId = -1;
            Account selectedAccount = null;

            for (Account a : accounts) {
                String label = a.getName() + " (" + DB.money(a.isCreditCard() ? a.getAvailableCredit() : a.getBalance()) + ")";
                if (label.equalsIgnoreCase(selectedLabel) || selectedLabel.startsWith(a.getName())) {
                    selectedAccountId = a.getId();
                    selectedAccount = a;
                    break;
                }
            }

            if (selectedAccountId <= 0 || selectedAccount == null) {
                Toast.makeText(this, "Выберите счёт", Toast.LENGTH_SHORT).show();
                return;
            }

            if (isIOwe) {
                double available = selectedAccount.isCreditCard() ? selectedAccount.getAvailableCredit() : selectedAccount.getBalance();
                if (amount > available + 0.001) {
                    Toast.makeText(this, "Недостаточно средств на счёте «" + selectedAccount.getName() + "»", Toast.LENGTH_LONG).show();
                    return;
                }
            }

            final long finalAccountId = selectedAccountId;
            final double finalAmount = amount;
            final boolean finalIsIOwe = isIOwe;
            Toast.makeText(this, finalIsIOwe ? "Выплата по долгу сохраняется…" : "Возврат долга сохраняется…",
                    Toast.LENGTH_SHORT).show();
            new Thread(() -> {
                try {
                    syncRepository.createDebtRepayment(debt.getId(), finalAccountId, finalAmount,
                            System.currentTimeMillis(), null);
                    runOnUiThread(() -> {
                        Toast.makeText(this, finalIsIOwe
                                        ? "Выплата по долгу успешно зафиксирована!"
                                        : "Возврат долга зачислен на счёт!",
                                Toast.LENGTH_SHORT).show();
                        dialog.dismiss();
                        refresh();
                    });
                } catch (Exception e) {
                    runOnUiThread(() -> {
                        String message = e.getMessage();
                        if (message != null && message.contains("overpayment")) {
                            message = "Сумма операции не может превышать остаток долга";
                        }
                        Toast.makeText(this,
                                message == null || message.trim().isEmpty()
                                        ? "Ошибка выполнения операции" : message,
                                Toast.LENGTH_LONG).show();
                    });
                }
            }).start();
        });

        dialog.show();
    }
}
