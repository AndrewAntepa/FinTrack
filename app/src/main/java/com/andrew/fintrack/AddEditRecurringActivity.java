package com.andrew.fintrack;

import android.app.DatePickerDialog;
import android.os.Bundle;
import android.view.View;
import android.widget.ArrayAdapter;
import android.widget.Toast;

import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;

import com.google.android.material.appbar.MaterialToolbar;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.button.MaterialButtonToggleGroup;
import com.google.android.material.textfield.MaterialAutoCompleteTextView;
import com.google.android.material.textfield.TextInputEditText;
import com.google.android.material.textfield.TextInputLayout;
import com.andrew.fintrack.sync.SyncRepository;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Date;
import java.util.List;
import java.util.Locale;

public class AddEditRecurringActivity extends AppCompatActivity {
    public static final String EXTRA_RECURRING_ID = "extra_recurring_id";

    private DB db;
    private SyncRepository syncRepository;
    private long recurringId = -1;

    private MaterialAutoCompleteTextView accountSpinner, categorySpinner, frequencySpinner;
    private MaterialButtonToggleGroup typeToggleGroup;
    private TextInputEditText amountEdit, startDateEdit, endDateEdit, noteEdit;
    private TextInputLayout amountInputLayout;
    private MaterialButton btnSave, btnDelete;

    private boolean isExpense = true;
    private List<Account> accountsList = new ArrayList<>();
    private long selectedAccountId = -1;
    private long selectedStartDate = System.currentTimeMillis();
    private long selectedEndDate = 0;
    private boolean isActive = true;

    private final SimpleDateFormat dateFormat = new SimpleDateFormat("dd.MM.yyyy", Locale.getDefault());

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_add_recurring);

        db = new DB(this);
        syncRepository = SyncRepository.getInstance(this);

        MaterialToolbar toolbar = findViewById(R.id.toolbar);
        toolbar.setNavigationOnClickListener(v -> finish());

        accountSpinner = findViewById(R.id.accountSpinner);
        categorySpinner = findViewById(R.id.categorySpinner);
        frequencySpinner = findViewById(R.id.frequencySpinner);
        typeToggleGroup = findViewById(R.id.typeToggleGroup);
        amountEdit = findViewById(R.id.amount);
        amountInputLayout = findViewById(R.id.amountInputLayout);
        startDateEdit = findViewById(R.id.startDateEdit);
        endDateEdit = findViewById(R.id.endDateEdit);
        noteEdit = findViewById(R.id.note);
        btnSave = findViewById(R.id.btnSaveRecurring);
        btnDelete = findViewById(R.id.btnDeleteRecurring);

        setupDropdowns();
        setupDatePickers();

        typeToggleGroup.addOnButtonCheckedListener((group, checkedId, isChecked) -> {
            if (isChecked) {
                isExpense = (checkedId == R.id.expense);
                updateCats();
            }
        });
        updateCats();

        if (getIntent().hasExtra(EXTRA_RECURRING_ID)) {
            recurringId = getIntent().getLongExtra(EXTRA_RECURRING_ID, -1);
        }

        if (recurringId != -1) {
            toolbar.setTitle("Редактирование платежа");
            btnDelete.setVisibility(View.VISIBLE);
            loadData();
        } else {
            toolbar.setTitle("Новый регулярный платёж");
            btnDelete.setVisibility(View.GONE);
            startDateEdit.setText(dateFormat.format(new Date(selectedStartDate)));
        }

        btnSave.setOnClickListener(v -> save());
        btnDelete.setOnClickListener(v -> confirmDelete());
    }

    private void setupDropdowns() {
        accountsList = db.getAllAccounts();
        List<String> accountNames = new ArrayList<>();
        for (Account a : accountsList) {
            accountNames.add(a.getName());
        }
        ArrayAdapter<String> accAdapter = new ArrayAdapter<>(
                this, android.R.layout.simple_dropdown_item_1line, accountNames);
        accountSpinner.setAdapter(accAdapter);
        if (!accountsList.isEmpty()) {
            selectedAccountId = accountsList.get(0).getId();
            accountSpinner.setText(accountsList.get(0).getName(), false);
        }

        accountSpinner.setOnItemClickListener((parent, view, position, id) -> {
            if (position >= 0 && position < accountsList.size()) {
                selectedAccountId = accountsList.get(position).getId();
            }
        });

        ArrayAdapter<String> freqAdapter = new ArrayAdapter<>(
                this, android.R.layout.simple_dropdown_item_1line, DB.FREQUENCIES);
        frequencySpinner.setAdapter(freqAdapter);
        frequencySpinner.setText(DB.FREQUENCIES[0], false);
    }

    private void updateCats() {
        String[] categories = isExpense ? DB.EXPENSES : DB.INCOMES;
        ArrayAdapter<String> adapter = new ArrayAdapter<>(
                this, android.R.layout.simple_dropdown_item_1line, categories);
        categorySpinner.setAdapter(adapter);
        if (categories.length > 0) {
            categorySpinner.setText(categories[0], false);
        }
    }

    private void setupDatePickers() {
        startDateEdit.setOnClickListener(v -> {
            Calendar cal = Calendar.getInstance();
            cal.setTimeInMillis(selectedStartDate);
            new DatePickerDialog(this, (view, year, month, day) -> {
                Calendar selected = Calendar.getInstance();
                selected.set(year, month, day);
                selectedStartDate = selected.getTimeInMillis();
                startDateEdit.setText(dateFormat.format(selected.getTime()));
            }, cal.get(Calendar.YEAR), cal.get(Calendar.MONTH), cal.get(Calendar.DAY_OF_MONTH)).show();
        });

        endDateEdit.setOnClickListener(v -> {
            Calendar cal = Calendar.getInstance();
            if (selectedEndDate > 0) {
                cal.setTimeInMillis(selectedEndDate);
            }
            new DatePickerDialog(this, (view, year, month, day) -> {
                Calendar selected = Calendar.getInstance();
                selected.set(year, month, day);
                selectedEndDate = selected.getTimeInMillis();
                endDateEdit.setText(dateFormat.format(selected.getTime()));
            }, cal.get(Calendar.YEAR), cal.get(Calendar.MONTH), cal.get(Calendar.DAY_OF_MONTH)).show();
        });
    }

    private void loadData() {
        RecurringTransaction rt = db.getRecurringTransaction(recurringId);
        if (rt != null) {
            amountEdit.setText(String.format(Locale.US, "%.2f", rt.getAmount()));
            noteEdit.setText(rt.getNote() != null ? rt.getNote() : "");

            isExpense = "expense".equalsIgnoreCase(rt.getType());
            typeToggleGroup.check(isExpense ? R.id.expense : R.id.income);
            updateCats();
            categorySpinner.setText(rt.getCategory(), false);

            frequencySpinner.setText(rt.getFrequency(), false);
            selectedStartDate = rt.getStartDate();
            startDateEdit.setText(dateFormat.format(new Date(selectedStartDate)));

            selectedEndDate = rt.getEndDate();
            if (selectedEndDate > 0) {
                endDateEdit.setText(dateFormat.format(new Date(selectedEndDate)));
            } else {
                endDateEdit.setText("");
            }

            isActive = rt.isActive();
            selectedAccountId = rt.getAccountId();
            for (Account a : accountsList) {
                if (a.getId() == selectedAccountId) {
                    accountSpinner.setText(a.getName(), false);
                    break;
                }
            }
        } else {
            Toast.makeText(this, "Платёж не найден", Toast.LENGTH_SHORT).show();
            finish();
        }
    }

    private void save() {
        amountInputLayout.setError(null);
        String s = amountEdit.getText() != null ? amountEdit.getText().toString().replace(',', '.').trim() : "";
        if (s.isEmpty()) {
            amountInputLayout.setError("Введите сумму");
            return;
        }

        double val;
        try {
            val = Double.parseDouble(s);
        } catch (Exception e) {
            amountInputLayout.setError("Некорректная сумма");
            return;
        }

        if (val <= 0) {
            amountInputLayout.setError("Сумма должна быть больше 0");
            return;
        }

        String cat = categorySpinner.getText() != null ? categorySpinner.getText().toString() : "";
        if (cat.isEmpty()) {
            cat = isExpense ? DB.EXPENSES[0] : DB.INCOMES[0];
        }

        String freq = frequencySpinner.getText() != null ? frequencySpinner.getText().toString() : DB.FREQUENCIES[0];

        String accName = accountSpinner.getText() != null ? accountSpinner.getText().toString() : "";
        for (Account a : accountsList) {
            if (a.getName().equalsIgnoreCase(accName)) {
                selectedAccountId = a.getId();
                break;
            }
        }
        if (selectedAccountId == -1 && !accountsList.isEmpty()) {
            selectedAccountId = accountsList.get(0).getId();
        }

        String note = noteEdit.getText() != null ? noteEdit.getText().toString().trim() : "";
        String txType = isExpense ? "expense" : "income";

        final long finalAccountId = selectedAccountId;
        final long finalStart = selectedStartDate;
        final long finalEnd = selectedEndDate;
        final String finalCat = cat;
        final String finalFreq = freq;
        final String finalNote = note;
        final String finalType = txType;
        final double finalVal = val;
        final boolean finalActive = isActive;

        if (recurringId != -1) {
            final long existingId = recurringId;
            runAsync(() -> syncRepository.updateRecurringTransaction(existingId, finalVal,
                    finalType, finalCat, finalNote, finalAccountId, finalFreq,
                    finalStart, finalEnd, finalStart, finalActive),
                    "Регулярный платёж обновлён");
        } else {
            runAsync(() -> syncRepository.createRecurringTransaction(finalVal, finalType,
                            finalCat, finalNote, finalAccountId, finalFreq, finalStart, finalEnd),
                    "Регулярный платёж создан");
        }
    }

    private void runAsync(Runnable action, String successMessage) {
        btnSave.setEnabled(false);
        btnDelete.setEnabled(false);
        new Thread(() -> {
            try {
                action.run();
                runOnUiThread(() -> {
                    btnSave.setEnabled(true);
                    btnDelete.setEnabled(true);
                    Toast.makeText(this, successMessage, Toast.LENGTH_SHORT).show();
                    finish();
                });
            } catch (Exception e) {
                runOnUiThread(() -> {
                    btnSave.setEnabled(true);
                    btnDelete.setEnabled(true);
                    String message = e.getMessage();
                    Toast.makeText(this,
                            message == null || message.trim().isEmpty()
                                    ? "Не удалось сохранить регулярный платёж" : message,
                            Toast.LENGTH_LONG).show();
                });
            }
        }).start();
    }

    private void confirmDelete() {
        new AlertDialog.Builder(this)
                .setTitle("Удалить регулярный платёж?")
                .setMessage("Будущие автоматические списания прекратятся. Ужe созданные операции в истории сохранятся.")
                .setPositiveButton("Удалить", (dialog, which) ->
                        runAsync(() -> syncRepository.deleteRecurringTransaction(recurringId),
                                "Регулярный платёж удалён"))
                .setNegativeButton("Отмена", null)
                .show();
    }
}
