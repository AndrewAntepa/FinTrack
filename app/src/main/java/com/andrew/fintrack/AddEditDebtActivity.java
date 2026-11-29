package com.andrew.fintrack;

import android.os.Bundle;
import android.view.View;
import android.widget.Toast;

import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;

import com.google.android.material.appbar.MaterialToolbar;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.button.MaterialButtonToggleGroup;
import com.google.android.material.textfield.TextInputEditText;
import com.andrew.fintrack.sync.SyncRepository;

import java.util.List;
import java.util.Locale;

public class AddEditDebtActivity extends AppCompatActivity {
    public static final String EXTRA_DEBT_ID = "extra_debt_id";

    private DB db;
    private SyncRepository syncRepository;
    private long debtId = -1;

    private MaterialButtonToggleGroup toggleDebtType;
    private TextInputEditText etPersonName, etAmount, etDescription;
    private MaterialButton btnSaveDebt, btnDeleteDebt;

    private String currentType = Debt.TYPE_OWED_TO_ME;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_add_edit_debt);

        db = new DB(this);
        syncRepository = SyncRepository.getInstance(this);

        MaterialToolbar toolbar = findViewById(R.id.toolbar);
        toolbar.setNavigationOnClickListener(v -> finish());

        toggleDebtType = findViewById(R.id.toggleDebtType);
        etPersonName = findViewById(R.id.etPersonName);
        etAmount = findViewById(R.id.etAmount);
        etDescription = findViewById(R.id.etDescription);

        btnSaveDebt = findViewById(R.id.btnSaveDebt);
        btnDeleteDebt = findViewById(R.id.btnDeleteDebt);

        toggleDebtType.addOnButtonCheckedListener((group, checkedId, isChecked) -> {
            if (isChecked) {
                if (checkedId == R.id.btnIOwe) {
                    currentType = Debt.TYPE_I_OWE;
                } else {
                    currentType = Debt.TYPE_OWED_TO_ME;
                }
            }
        });

        if (getIntent().hasExtra(EXTRA_DEBT_ID)) {
            debtId = getIntent().getLongExtra(EXTRA_DEBT_ID, -1);
        }

        if (debtId > 0) {
            toolbar.setTitle("Редактировать долг");
            loadDebtData();
            btnDeleteDebt.setVisibility(View.VISIBLE);
            btnSaveDebt.setText("Обновить запись");
        }

        btnSaveDebt.setOnClickListener(v -> saveDebt());
        btnDeleteDebt.setOnClickListener(v -> confirmDelete());
    }

    private void loadDebtData() {
        Debt d = db.getDebt(debtId);
        if (d != null) {
            etPersonName.setText(d.getPersonName());
            etAmount.setText(String.format(Locale.US, "%.2f", d.getOriginalAmount()));
            etDescription.setText(d.getDescription() != null ? d.getDescription() : "");

            if (d.isIOwe()) {
                toggleDebtType.check(R.id.btnIOwe);
                currentType = Debt.TYPE_I_OWE;
            } else {
                toggleDebtType.check(R.id.btnOwedToMe);
                currentType = Debt.TYPE_OWED_TO_ME;
            }
        }
    }

    private void saveDebt() {
        String name = etPersonName.getText() != null ? etPersonName.getText().toString().trim() : "";
        String amountStr = etAmount.getText() != null ? etAmount.getText().toString().replace(',', '.').trim() : "";
        String desc = etDescription.getText() != null ? etDescription.getText().toString().trim() : "";

        if (name.isEmpty()) {
            Toast.makeText(this, "Введите имя человека или контакт", Toast.LENGTH_SHORT).show();
            return;
        }

        double amount = 0;
        try {
            if (!amountStr.isEmpty()) amount = Double.parseDouble(amountStr);
        } catch (Exception ignored) {}

        if (amount <= 0) {
            Toast.makeText(this, "Введите корректную сумму долга", Toast.LENGTH_SHORT).show();
            return;
        }

        if (debtId > 0) {
            final long existingId = debtId;
            runAsync(() -> syncRepository.updateDebt(existingId, name, desc),
                    "Запись о долге обновлена");
        } else {
            final String finalName = name;
            final String finalDesc = desc;
            final double finalAmount = amount;
            final String finalType = currentType;
            runAsync(() -> syncRepository.createDebt(finalName, finalType, finalAmount, finalDesc),
                    "Запись о долге создана");
        }
    }

    private void runAsync(Runnable action, String successMessage) {
        btnSaveDebt.setEnabled(false);
        btnDeleteDebt.setEnabled(false);
        new Thread(() -> {
            try {
                action.run();
                runOnUiThread(() -> {
                    btnSaveDebt.setEnabled(true);
                    btnDeleteDebt.setEnabled(true);
                    Toast.makeText(this, successMessage, Toast.LENGTH_SHORT).show();
                    finish();
                });
            } catch (Exception e) {
                runOnUiThread(() -> {
                    btnSaveDebt.setEnabled(true);
                    btnDeleteDebt.setEnabled(true);
                    String message = e.getMessage();
                    if (message != null && message.contains("has_repayments")) {
                        message = "Нельзя удалить долг с погашениями";
                    }
                    Toast.makeText(this,
                            message == null || message.trim().isEmpty()
                                    ? "Не удалось сохранить долг" : message,
                            Toast.LENGTH_LONG).show();
                });
            }
        }).start();
    }

    private void confirmDelete() {
        List<DebtRepayment> repayments = db.getRepaymentsForDebt(debtId);
        if (repayments != null && !repayments.isEmpty()) {
            Toast.makeText(this, "Нельзя удалить долг с погашениями", Toast.LENGTH_LONG).show();
            return;
        }

        new AlertDialog.Builder(this)
                .setTitle("Удалить запись о долге")
                .setMessage("Вы уверены, что хотите удалить эту запись?")
                .setPositiveButton("Удалить", (dialog, which) ->
                        runAsync(() -> syncRepository.deleteDebt(debtId), "Запись о долге удалена"))
                .setNegativeButton("Отмена", null)
                .show();
    }
}
