package com.andrew.fintrack;

import android.os.Bundle;
import android.view.View;
import android.widget.ArrayAdapter;
import android.widget.Toast;

import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;

import com.google.android.material.appbar.MaterialToolbar;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.materialswitch.MaterialSwitch;
import com.google.android.material.textfield.MaterialAutoCompleteTextView;
import com.google.android.material.textfield.TextInputEditText;
import com.google.android.material.textfield.TextInputLayout;
import com.andrew.fintrack.sync.SyncRepository;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

public class AddEditBudgetActivity extends AppCompatActivity {
    public static final String EXTRA_BUDGET_ID = "extra_budget_id";

    private DB db;
    private SyncRepository syncRepository;
    private long budgetId = -1;

    private MaterialAutoCompleteTextView categorySpinner, accountSpinner;
    private TextInputEditText limitAmountEdit, thresholdEdit;
    private TextInputLayout limitInputLayout;
    private MaterialSwitch switchEnabled;
    private MaterialButton btnSave, btnDelete;

    private List<Account> accountsList = new ArrayList<>();
    private long selectedAccountId = 0; // 0 means all accounts

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_add_budget);

        db = new DB(this);
        syncRepository = SyncRepository.getInstance(this);

        MaterialToolbar toolbar = findViewById(R.id.toolbar);
        toolbar.setNavigationOnClickListener(v -> finish());

        categorySpinner = findViewById(R.id.categorySpinner);
        accountSpinner = findViewById(R.id.accountSpinner);
        limitAmountEdit = findViewById(R.id.limitAmount);
        limitInputLayout = findViewById(R.id.limitInputLayout);
        thresholdEdit = findViewById(R.id.thresholdEdit);
        switchEnabled = findViewById(R.id.switchEnabled);
        btnSave = findViewById(R.id.btnSaveBudget);
        btnDelete = findViewById(R.id.btnDeleteBudget);

        setupDropdowns();

        if (getIntent().hasExtra(EXTRA_BUDGET_ID)) {
            budgetId = getIntent().getLongExtra(EXTRA_BUDGET_ID, -1);
        }

        if (budgetId != -1) {
            toolbar.setTitle("Редактирование бюджета");
            btnDelete.setVisibility(View.VISIBLE);
            loadBudget();
        } else {
            toolbar.setTitle("Новый бюджет");
            btnDelete.setVisibility(View.GONE);
        }

        btnSave.setOnClickListener(v -> save());
        btnDelete.setOnClickListener(v -> confirmDelete());
    }

    private void setupDropdowns() {
        ArrayAdapter<String> catAdapter = new ArrayAdapter<>(
                this, android.R.layout.simple_dropdown_item_1line, DB.EXPENSES);
        categorySpinner.setAdapter(catAdapter);
        categorySpinner.setText(DB.EXPENSES[0], false);

        accountsList = db.getAllAccounts();
        List<String> accountNames = new ArrayList<>();
        accountNames.add("Все счета");
        for (Account a : accountsList) {
            accountNames.add(a.getName());
        }

        ArrayAdapter<String> accAdapter = new ArrayAdapter<>(
                this, android.R.layout.simple_dropdown_item_1line, accountNames);
        accountSpinner.setAdapter(accAdapter);
        accountSpinner.setText("Все счета", false);

        accountSpinner.setOnItemClickListener((parent, view, position, id) -> {
            if (position == 0) {
                selectedAccountId = 0;
            } else if (position - 1 < accountsList.size()) {
                selectedAccountId = accountsList.get(position - 1).getId();
            }
        });
    }

    private void loadBudget() {
        Budget b = db.getBudget(budgetId);
        if (b != null) {
            categorySpinner.setText(b.getCategory(), false);
            limitAmountEdit.setText(String.format(Locale.US, "%.2f", b.getLimitAmount()));
            thresholdEdit.setText(String.valueOf(b.getAlertThreshold()));
            switchEnabled.setChecked(b.isEnabled());

            selectedAccountId = b.getAccountId();
            if (selectedAccountId == 0) {
                accountSpinner.setText("Все счета", false);
            } else {
                accountSpinner.setText(b.getAccountName(), false);
            }
        } else {
            Toast.makeText(this, "Бюджет не найден", Toast.LENGTH_SHORT).show();
            finish();
        }
    }

    private void save() {
        limitInputLayout.setError(null);
        String s = limitAmountEdit.getText() != null ? limitAmountEdit.getText().toString().replace(',', '.').trim() : "";
        if (s.isEmpty()) {
            limitInputLayout.setError("Введите лимит");
            return;
        }

        double limit;
        try {
            limit = Double.parseDouble(s);
        } catch (Exception e) {
            limitInputLayout.setError("Некорректный лимит");
            return;
        }

        if (limit <= 0) {
            limitInputLayout.setError("Лимит должен быть больше 0");
            return;
        }

        String cat = categorySpinner.getText() != null ? categorySpinner.getText().toString() : DB.EXPENSES[0];

        String accName = accountSpinner.getText() != null ? accountSpinner.getText().toString() : "Все счета";
        if ("Все счета".equalsIgnoreCase(accName)) {
            selectedAccountId = 0;
        } else {
            for (Account a : accountsList) {
                if (a.getName().equalsIgnoreCase(accName)) {
                    selectedAccountId = a.getId();
                    break;
                }
            }
        }

        String threshStr = thresholdEdit.getText() != null ? thresholdEdit.getText().toString().trim() : "80";
        int threshold = 80;
        if (!threshStr.isEmpty()) {
            try {
                threshold = Integer.parseInt(threshStr);
            } catch (Exception ignored) {
            }
        }

        boolean enabled = switchEnabled.isChecked();

        final String finalCat = cat;
        final long finalAccountId = selectedAccountId;
        final boolean finalEnabled = enabled;
        final int finalThreshold = threshold;
        final double finalLimit = limit;
        final long finalBudgetId = budgetId;

        if (budgetId != -1) {
            runAsync(() -> {
                syncRepository.updateBudget(finalBudgetId, finalCat, finalLimit, finalAccountId,
                        finalEnabled, finalThreshold);
            }, "Бюджет обновлён");
        } else {
            runAsync(() -> {
                syncRepository.createBudget(finalCat, finalLimit, finalAccountId,
                        finalEnabled, finalThreshold);
            }, "Бюджет создан");
        }
    }

    private void runAsync(Runnable action, String successMessage) {
        setBusy(true);
        new Thread(() -> {
            try {
                action.run();
                runOnUiThread(() -> {
                    setBusy(false);
                    db.checkAndTriggerBudgetNotifications(this);
                    Toast.makeText(this, successMessage, Toast.LENGTH_SHORT).show();
                    finish();
                });
            } catch (Exception e) {
                runOnUiThread(() -> {
                    setBusy(false);
                    String message = e.getMessage();
                    Toast.makeText(this,
                            message == null || message.trim().isEmpty()
                                    ? "Не удалось сохранить бюджет" : message,
                            Toast.LENGTH_LONG).show();
                });
            }
        }).start();
    }

    private void setBusy(boolean busy) {
        btnSave.setEnabled(!busy);
        btnDelete.setEnabled(!busy);
    }

    private void confirmDelete() {
        new AlertDialog.Builder(this)
                .setTitle("Удалить бюджет?")
                .setMessage("Бюджет для этой категории будет удалён.")
                .setPositiveButton("Удалить", (dialog, which) ->
                        runAsync(() -> syncRepository.deleteBudget(budgetId), "Бюджет удалён"))
                .setNegativeButton("Отмена", null)
                .show();
    }
}
