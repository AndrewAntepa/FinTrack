package com.andrew.fintrack;

import android.content.Intent;
import android.graphics.Typeface;
import android.os.Bundle;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.widget.ArrayAdapter;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.Space;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;

import com.google.android.material.appbar.MaterialToolbar;
import com.google.android.material.bottomsheet.BottomSheetDialog;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.card.MaterialCardView;
import com.google.android.material.progressindicator.LinearProgressIndicator;
import com.google.android.material.textfield.MaterialAutoCompleteTextView;
import com.google.android.material.textview.MaterialTextView;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

public class AccountsListActivity extends AppCompatActivity {

    private DB db;
    private TextView tvTotalOwnMoney, tvNetWorthSubtext;
    private LinearLayout accountsContainer, emptyStateView;
    private MaterialButton btnReorderAccounts, btnAddAccountHeader, btnAddAccountBottom, btnEmptyAddAccount;

    private boolean isReorderingMode = false;
    private List<Account> currentAccountsList = new ArrayList<>();

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_accounts_list);

        db = new DB(this);

        MaterialToolbar toolbar = findViewById(R.id.toolbar);
        toolbar.setNavigationOnClickListener(v -> finish());

        tvTotalOwnMoney = findViewById(R.id.tvTotalOwnMoney);
        tvNetWorthSubtext = findViewById(R.id.tvNetWorthSubtext);
        accountsContainer = findViewById(R.id.accountsContainer);
        emptyStateView = findViewById(R.id.emptyStateView);

        btnReorderAccounts = findViewById(R.id.btnReorderAccounts);
        btnAddAccountHeader = findViewById(R.id.btnAddAccountHeader);
        btnAddAccountBottom = findViewById(R.id.btnAddAccountBottom);
        btnEmptyAddAccount = findViewById(R.id.btnEmptyAddAccount);

        View.OnClickListener addAccountListener = v ->
                startActivity(new Intent(this, AddEditAccountActivity.class));

        btnAddAccountHeader.setOnClickListener(addAccountListener);
        btnAddAccountBottom.setOnClickListener(addAccountListener);
        btnEmptyAddAccount.setOnClickListener(addAccountListener);

        btnReorderAccounts.setOnClickListener(v -> toggleReorderingMode());
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (!isReorderingMode) {
            currentAccountsList = db.getAllAccounts();
        }
        refresh();
    }

    private void toggleReorderingMode() {
        if (isReorderingMode) {
            // Save order and exit reordering mode
            isReorderingMode = false;
            btnReorderAccounts.setText("Изменить порядок");

            List<Long> orderedIds = new ArrayList<>();
            for (Account a : currentAccountsList) {
                orderedIds.add(a.getId());
            }
            db.saveAccountOrder(orderedIds);
            Toast.makeText(this, "Порядок счетов сохранён", Toast.LENGTH_SHORT).show();
            refresh();
        } else {
            if (currentAccountsList.size() <= 1) {
                Toast.makeText(this, "Для изменения порядка необходимо минимум 2 счёта", Toast.LENGTH_SHORT).show();
                return;
            }
            isReorderingMode = true;
            btnReorderAccounts.setText("Готово");
            refresh();
        }
    }

    private void refresh() {
        if (!isReorderingMode) {
            currentAccountsList = db.getAllAccounts();
        }

        double totalOwnMoney = db.getTotalPositiveBalance();
        double netWorth = db.getTotalNetWorth();

        tvTotalOwnMoney.setText(DB.money(totalOwnMoney));

        if (netWorth < totalOwnMoney) {
            tvNetWorthSubtext.setText("Чистая финансовая позиция (за вычетом задолженности): " + DB.money(netWorth));
        } else {
            tvNetWorthSubtext.setText("Сумма счетов с положительным балансом (без учета кредитных лимитов)");
        }

        if (currentAccountsList.isEmpty()) {
            emptyStateView.setVisibility(View.VISIBLE);
            btnAddAccountBottom.setVisibility(View.GONE);
            btnReorderAccounts.setVisibility(View.GONE);
            return;
        }

        emptyStateView.setVisibility(View.GONE);
        btnAddAccountBottom.setVisibility(isReorderingMode ? View.GONE : View.VISIBLE);
        btnReorderAccounts.setVisibility(View.VISIBLE);

        renderAccountsGrid();
    }

    private void renderAccountsGrid() {
        accountsContainer.removeAllViews();

        float density = getResources().getDisplayMetrics().density;
        int gap = (int) (8 * density);

        for (int i = 0; i < currentAccountsList.size(); i += 2) {
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            LinearLayout.LayoutParams rowParams = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            rowParams.setMargins(0, 0, 0, gap);
            row.setLayoutParams(rowParams);

            Account acc1 = currentAccountsList.get(i);
            MaterialCardView card1 = createAccountCard(acc1, i);
            LinearLayout.LayoutParams cardParams1 = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1.0f);
            cardParams1.setMargins(0, 0, gap / 2, 0);
            card1.setLayoutParams(cardParams1);
            row.addView(card1);

            if (i + 1 < currentAccountsList.size()) {
                Account acc2 = currentAccountsList.get(i + 1);
                MaterialCardView card2 = createAccountCard(acc2, i + 1);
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

            accountsContainer.addView(row);
        }
    }

    private MaterialCardView createAccountCard(Account acc, int index) {
        MaterialCardView cardView = new MaterialCardView(this);
        cardView.setRadius(16f);
        cardView.setCardElevation(isReorderingMode ? 4f : 1f);
        cardView.setStrokeWidth(isReorderingMode ? 2 : 1);
        cardView.setStrokeColor(ContextCompat.getColor(this, isReorderingMode ? R.color.primary : R.color.line));

        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        layout.setPadding(14, 12, 14, 12);

        // Header Title Row
        LinearLayout titleRow = new LinearLayout(this);
        titleRow.setOrientation(LinearLayout.HORIZONTAL);
        titleRow.setGravity(Gravity.CENTER_VERTICAL);

        MaterialTextView nameText = new MaterialTextView(this);
        nameText.setText("💳 " + acc.getName());
        nameText.setTextSize(15);
        nameText.setTypeface(null, Typeface.BOLD);
        nameText.setTextColor(ContextCompat.getColor(this, R.color.text));
        nameText.setMaxLines(1);
        nameText.setEllipsize(android.text.TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams tLp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1.0f);
        nameText.setLayoutParams(tLp);
        titleRow.addView(nameText);

        MaterialTextView typeBadge = new MaterialTextView(this);
        typeBadge.setText(" " + acc.getType() + " ");
        typeBadge.setTextSize(10);
        typeBadge.setTypeface(null, Typeface.BOLD);
        typeBadge.setBackgroundResource(acc.isCreditCard() ? R.drawable.bg_expense_badge : R.drawable.bg_income_badge);
        typeBadge.setTextColor(ContextCompat.getColor(this, acc.isCreditCard() ? R.color.expense_on_container : R.color.text));
        typeBadge.setPadding(8, 2, 8, 2);
        titleRow.addView(typeBadge);

        layout.addView(titleRow);

        if (acc.isCreditCard()) {
            // Credit Card Details
            MaterialTextView debtText = new MaterialTextView(this);
            debtText.setText("Долг: " + DB.money(acc.getUsedCredit()));
            debtText.setTextSize(14);
            debtText.setTypeface(null, Typeface.BOLD);
            debtText.setTextColor(ContextCompat.getColor(this, acc.getUsedCredit() > 0 ? R.color.expense_red : R.color.income_green));
            LinearLayout.LayoutParams dLp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            dLp.setMargins(0, 6, 0, 0);
            debtText.setLayoutParams(dLp);
            layout.addView(debtText);

            LinearProgressIndicator bar = new LinearProgressIndicator(this);
            LinearLayout.LayoutParams bParams = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            bParams.setMargins(0, 6, 0, 0);
            bar.setLayoutParams(bParams);
            bar.setTrackCornerRadius(2);
            bar.setTrackThickness(4);
            bar.setMax(100);
            bar.setProgress((int) Math.round(acc.getCreditUtilization()));
            layout.addView(bar);

            MaterialTextView availText = new MaterialTextView(this);
            availText.setText("Доступно: " + DB.money(acc.getAvailableCredit()));
            availText.setTextSize(11);
            availText.setTextColor(ContextCompat.getColor(this, R.color.muted));
            availText.setMaxLines(1);
            availText.setEllipsize(android.text.TextUtils.TruncateAt.END);
            LinearLayout.LayoutParams aLp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            aLp.setMargins(0, 4, 0, 0);
            availText.setLayoutParams(aLp);
            layout.addView(availText);

        } else {
            // Normal Account Balance
            MaterialTextView balanceText = new MaterialTextView(this);
            balanceText.setText(DB.money(acc.getBalance()));
            balanceText.setTextSize(16);
            balanceText.setTypeface(null, Typeface.BOLD);
            balanceText.setTextColor(ContextCompat.getColor(this, acc.getBalance() >= 0 ? R.color.text : R.color.expense_red));
            LinearLayout.LayoutParams bLp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            bLp.setMargins(0, 6, 0, 0);
            balanceText.setLayoutParams(bLp);
            layout.addView(balanceText);
        }

        // Reordering Action Controls (In Reordering Mode)
        if (isReorderingMode) {
            LinearLayout reorderControlsRow = new LinearLayout(this);
            reorderControlsRow.setOrientation(LinearLayout.HORIZONTAL);
            LinearLayout.LayoutParams rcLp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            rcLp.setMargins(0, 8, 0, 0);
            reorderControlsRow.setLayoutParams(rcLp);

            MaterialButton btnMoveUp = new MaterialButton(this, null, com.google.android.material.R.attr.borderlessButtonStyle);
            btnMoveUp.setText("▲ Выше");
            btnMoveUp.setTextSize(11f);
            btnMoveUp.setEnabled(index > 0);
            btnMoveUp.setTextColor(ContextCompat.getColor(this, index > 0 ? R.color.primary : R.color.muted));
            btnMoveUp.setPadding(4, 0, 4, 0);
            btnMoveUp.setOnClickListener(v -> {
                if (index > 0) {
                    Collections.swap(currentAccountsList, index, index - 1);
                    renderAccountsGrid();
                }
            });
            reorderControlsRow.addView(btnMoveUp);

            MaterialButton btnMoveDown = new MaterialButton(this, null, com.google.android.material.R.attr.borderlessButtonStyle);
            btnMoveDown.setText("▼ Ниже");
            btnMoveDown.setTextSize(11f);
            btnMoveDown.setEnabled(index < currentAccountsList.size() - 1);
            btnMoveDown.setTextColor(ContextCompat.getColor(this, index < currentAccountsList.size() - 1 ? R.color.primary : R.color.muted));
            btnMoveDown.setPadding(4, 0, 4, 0);
            btnMoveDown.setOnClickListener(v -> {
                if (index < currentAccountsList.size() - 1) {
                    Collections.swap(currentAccountsList, index, index + 1);
                    renderAccountsGrid();
                }
            });
            reorderControlsRow.addView(btnMoveDown);

            layout.addView(reorderControlsRow);
        }

        cardView.addView(layout);

        cardView.setOnClickListener(v -> {
            if (isReorderingMode) {
                return;
            }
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
        com.google.android.material.textfield.TextInputEditText etAmount = view.findViewById(R.id.etRepayAmount);

        tvDebt.setText(DB.money(creditCard.getUsedCredit()));

        ArrayAdapter<String> adapter = new ArrayAdapter<>(this, android.R.layout.simple_dropdown_item_1line, payingAccountNames);
        spinnerSource.setAdapter(adapter);
        spinnerSource.setText(payingAccountNames.get(0), false);

        etAmount.setText(String.format(Locale.US, "%.2f", creditCard.getUsedCredit()));

        view.findViewById(R.id.btnRepayFull).setOnClickListener(v ->
                etAmount.setText(String.format(Locale.US, "%.2f", creditCard.getUsedCredit())));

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
            refresh();
        });

        dialog.show();
    }
}
