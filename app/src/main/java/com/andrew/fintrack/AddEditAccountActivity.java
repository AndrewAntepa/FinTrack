package com.andrew.fintrack;

import android.os.Bundle;
import android.view.View;
import android.widget.ArrayAdapter;
import android.widget.Toast;

import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;

import com.google.android.material.appbar.MaterialToolbar;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.textfield.MaterialAutoCompleteTextView;
import com.google.android.material.textfield.TextInputEditText;
import com.google.android.material.textfield.TextInputLayout;
import com.andrew.fintrack.sync.SyncRepository;

import java.util.Locale;

public class AddEditAccountActivity extends AppCompatActivity {
    public static final String EXTRA_ACCOUNT_ID = "extra_account_id";

    private DB db;
    private SyncRepository syncRepository;
    private long accountId = -1;

    private TextInputEditText nameEdit, balanceEdit, creditLimitEdit, descEdit;
    private TextInputLayout nameInputLayout, balanceInputLayout, creditLimitInputLayout;
    private MaterialAutoCompleteTextView typeSpinner;
    private MaterialButton btnSave, btnDelete;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_account);

        db = new DB(this);
        syncRepository = SyncRepository.getInstance(this);

        MaterialToolbar toolbar = findViewById(R.id.toolbar);
        toolbar.setNavigationOnClickListener(v -> finish());

        nameEdit = findViewById(R.id.accountName);
        nameInputLayout = findViewById(R.id.nameInputLayout);

        balanceEdit = findViewById(R.id.accountBalance);
        balanceInputLayout = findViewById(R.id.balanceInputLayout);

        creditLimitEdit = findViewById(R.id.accountCreditLimit);
        creditLimitInputLayout = findViewById(R.id.creditLimitInputLayout);

        descEdit = findViewById(R.id.accountDesc);
        typeSpinner = findViewById(R.id.accountType);
        btnSave = findViewById(R.id.btnSaveAccount);
        btnDelete = findViewById(R.id.btnDeleteAccount);

        ArrayAdapter<String> typeAdapter = new ArrayAdapter<>(
                this,
                android.R.layout.simple_dropdown_item_1line,
                DB.ACCOUNT_TYPES
        );
        typeSpinner.setAdapter(typeAdapter);
        typeSpinner.setText(DB.ACCOUNT_TYPES[0], false);

        typeSpinner.setOnItemClickListener((parent, view, position, id) -> updateFieldsForSelectedType());

        if (getIntent().hasExtra(EXTRA_ACCOUNT_ID)) {
            accountId = getIntent().getLongExtra(EXTRA_ACCOUNT_ID, -1);
        }

        if (accountId != -1) {
            toolbar.setTitle("Редактирование счёта");
            btnDelete.setVisibility(View.VISIBLE);
            loadAccount();
        } else {
            toolbar.setTitle("Новый счёт");
            btnDelete.setVisibility(View.GONE);
            updateFieldsForSelectedType();
        }

        btnSave.setOnClickListener(v -> saveAccount());
        btnDelete.setOnClickListener(v -> confirmDeleteAccount());
    }

    private void updateFieldsForSelectedType() {
        String selectedType = typeSpinner.getText() != null ? typeSpinner.getText().toString() : "";
        boolean isCreditCard = "Кредитная карта".equalsIgnoreCase(selectedType);

        if (isCreditCard) {
            creditLimitInputLayout.setVisibility(View.VISIBLE);
            balanceInputLayout.setHint("Текущая задолженность (₽)");
        } else {
            creditLimitInputLayout.setVisibility(View.GONE);
            balanceInputLayout.setHint("Текущий баланс (₽)");
        }
    }

    private void loadAccount() {
        Account acc = db.getAccount(accountId);
        if (acc != null) {
            nameEdit.setText(acc.getName());
            balanceEdit.setText(String.format(Locale.US, "%.2f", acc.getBalance()));
            descEdit.setText(acc.getDescription() != null ? acc.getDescription() : "");
            typeSpinner.setText(acc.getType(), false);

            if (acc.isCreditCard()) {
                creditLimitEdit.setText(String.format(Locale.US, "%.2f", acc.getCreditLimit()));
            }
            updateFieldsForSelectedType();
            balanceEdit.setEnabled(false);
            balanceInputLayout.setEnabled(false);
            balanceInputLayout.setHint("Баланс изменяется операциями");
        } else {
            Toast.makeText(this, "Счёт не найден", Toast.LENGTH_SHORT).show();
            finish();
        }
    }

    private void saveAccount() {
        nameInputLayout.setError(null);
        balanceInputLayout.setError(null);
        creditLimitInputLayout.setError(null);

        String name = nameEdit.getText() != null ? nameEdit.getText().toString().trim() : "";
        if (name.isEmpty()) {
            nameInputLayout.setError("Введите название счёта");
            return;
        }

        String type = typeSpinner.getText() != null ? typeSpinner.getText().toString() : DB.ACCOUNT_TYPES[0];
        boolean isCreditCard = "Кредитная карта".equalsIgnoreCase(type);

        String balStr = balanceEdit.getText() != null ? balanceEdit.getText().toString().replace(',', '.').trim() : "";
        double balance = 0;
        if (!balStr.isEmpty()) {
            try {
                balance = Double.parseDouble(balStr);
            } catch (Exception e) {
                balanceInputLayout.setError("Некорректная сумма");
                return;
            }
        }

        double creditLimit = 0;
        if (isCreditCard) {
            String limitStr = creditLimitEdit.getText() != null ? creditLimitEdit.getText().toString().replace(',', '.').trim() : "";
            try {
                creditLimit = Double.parseDouble(limitStr);
            } catch (Exception e) {
                creditLimitInputLayout.setError("Введите кредитный лимит");
                return;
            }

            if (creditLimit <= 0) {
                creditLimitInputLayout.setError("Кредитный лимит должен быть больше нуля");
                return;
            }

            if (balance > creditLimit && accountId == -1) {
                balanceInputLayout.setError("Задолженность не может превышать кредитный лимит");
                return;
            }
        }

        String desc = descEdit.getText() != null ? descEdit.getText().toString().trim() : "";
        String color = isCreditCard ? "#E11D48" : "#2563EB";

        final String finalName = name;
        final String finalType = type;
        final String finalDesc = desc;
        final String finalColor = color;
        final double finalCreditLimit = creditLimit;
        final long initialBalanceMinor = Math.round(balance * 100.0);

        if (accountId != -1) {
            Account oldAcc = db.getAccount(accountId);
            if (oldAcc != null && oldAcc.isCreditCard() && isCreditCard) {
                if (creditLimit < oldAcc.getUsedCredit()) {
                    creditLimitInputLayout.setError("Лимит не может быть меньше текущей задолженности (" + DB.money(oldAcc.getUsedCredit()) + ")");
                    return;
                }
            }

            final long existingId = accountId;
            runAsync(() -> syncRepository.updateAccount(existingId, finalName, finalDesc,
                    finalColor, finalCreditLimit), "Счёт обновлён");
        } else {
            runAsync(() -> syncRepository.createAccount(finalName, finalType, finalDesc,
                    finalColor, 0, finalCreditLimit, initialBalanceMinor), "Счёт создан");
        }
    }

    private void runAsync(Runnable action, String successMessage) {
        btnSave.setEnabled(false);
        new Thread(() -> {
            try {
                action.run();
                runOnUiThread(() -> {
                    btnSave.setEnabled(true);
                    Toast.makeText(this, successMessage, Toast.LENGTH_SHORT).show();
                    finish();
                });
            } catch (Exception e) {
                runOnUiThread(() -> {
                    btnSave.setEnabled(true);
                    String message = e.getMessage();
                    if (message == null || message.trim().isEmpty()) {
                        message = "Не удалось сохранить счёт";
                    }
                    Toast.makeText(this, message, Toast.LENGTH_LONG).show();
                });
            }
        }).start();
    }

    private void confirmDeleteAccount() {
        Account acc = db.getAccount(accountId);
        if (acc != null && acc.isCreditCard() && acc.getUsedCredit() > 0) {
            new AlertDialog.Builder(this)
                    .setTitle("Задолженность по карте")
                    .setMessage("На карте есть задолженность " + DB.money(acc.getUsedCredit()) + ". Погасите задолженность перед удалением счёта.")
                    .setPositiveButton("Понятно", null)
                    .show();
            return;
        }

        new AlertDialog.Builder(this)
                .setTitle("Удалить счёт?")
                .setMessage("Все операции этого счёта будут сохранены и перенесены на другой счёт.")
                .setPositiveButton("Удалить", (dialog, which) -> deleteAccountAsync(accountId))
                .setNegativeButton("Отмена", null)
                .show();
    }

    private void deleteAccountAsync(long id) {
        btnDelete.setEnabled(false);
        new Thread(() -> {
            try {
                syncRepository.deleteAccount(id);
                runOnUiThread(() -> {
                    btnDelete.setEnabled(true);
                    Toast.makeText(this, "Счёт удалён", Toast.LENGTH_SHORT).show();
                    finish();
                });
            } catch (Exception e) {
                runOnUiThread(() -> {
                    btnDelete.setEnabled(true);
                    Toast.makeText(this, "Нельзя удалить последний счёт", Toast.LENGTH_LONG).show();
                });
            }
        }).start();
    }
}
