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
import com.google.android.material.materialswitch.MaterialSwitch;
import com.google.android.material.textfield.MaterialAutoCompleteTextView;
import com.google.android.material.textfield.TextInputEditText;
import com.andrew.fintrack.sync.SyncRepository;

import java.text.SimpleDateFormat;
import java.util.Calendar;
import java.util.Date;
import java.util.Locale;

public class AddEditGoalActivity extends AppCompatActivity {
    public static final String EXTRA_GOAL_ID = "extra_goal_id";

    private static final String[] PRIORITIES = {"Высокий", "Средний", "Низкий"};
    private static final String[] STATUSES = {"Активная", "Завершённая", "В архиве"};

    private DB db;
    private SyncRepository syncRepository;
    private long goalId = -1;

    private TextInputEditText etGoalName, etTargetAmount, etSavedAmount, etTargetDate, etDescription;
    private MaterialAutoCompleteTextView prioritySpinner, statusSpinner;
    private MaterialSwitch switchIncludeInTotal;
    private MaterialButton btnSaveGoal, btnDeleteGoal;

    private long selectedTargetDate = 0;
    private double loadedSavedAmount = 0;
    private final SimpleDateFormat dateFormat = new SimpleDateFormat("dd.MM.yyyy", Locale.getDefault());

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_add_edit_goal);

        db = new DB(this);
        syncRepository = SyncRepository.getInstance(this);

        MaterialToolbar toolbar = findViewById(R.id.toolbar);
        toolbar.setNavigationOnClickListener(v -> finish());

        etGoalName = findViewById(R.id.etGoalName);
        etTargetAmount = findViewById(R.id.etTargetAmount);
        etSavedAmount = findViewById(R.id.etSavedAmount);
        etTargetDate = findViewById(R.id.etTargetDate);
        etDescription = findViewById(R.id.etDescription);

        prioritySpinner = findViewById(R.id.prioritySpinner);
        statusSpinner = findViewById(R.id.statusSpinner);

        switchIncludeInTotal = findViewById(R.id.switchIncludeInTotal);
        btnSaveGoal = findViewById(R.id.btnSaveGoal);
        btnDeleteGoal = findViewById(R.id.btnDeleteGoal);

        setupSpinners();

        if (getIntent().hasExtra(EXTRA_GOAL_ID)) {
            goalId = getIntent().getLongExtra(EXTRA_GOAL_ID, -1);
        }

        if (goalId > 0) {
            toolbar.setTitle("Редактировать цель");
            btnDeleteGoal.setVisibility(View.VISIBLE);
            loadGoalData();
        } else {
            toolbar.setTitle("Новая финансовая цель");
            btnDeleteGoal.setVisibility(View.GONE);
        }

        etTargetDate.setOnClickListener(v -> {
            Calendar cal = Calendar.getInstance();
            if (selectedTargetDate > 0) cal.setTimeInMillis(selectedTargetDate);
            else cal.add(Calendar.MONTH, 6);

            new DatePickerDialog(this, (view, year, month, day) -> {
                Calendar sel = Calendar.getInstance();
                sel.set(year, month, day, 23, 59, 59);
                selectedTargetDate = sel.getTimeInMillis();
                etTargetDate.setText(dateFormat.format(sel.getTime()));
            }, cal.get(Calendar.YEAR), cal.get(Calendar.MONTH), cal.get(Calendar.DAY_OF_MONTH)).show();
        });

        btnSaveGoal.setOnClickListener(v -> saveGoal());
        btnDeleteGoal.setOnClickListener(v -> confirmDelete());
    }

    private void setupSpinners() {
        prioritySpinner.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_dropdown_item_1line, PRIORITIES));
        prioritySpinner.setText(PRIORITIES[1], false);

        statusSpinner.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_dropdown_item_1line, STATUSES));
        statusSpinner.setText(STATUSES[0], false);
    }

    private void loadGoalData() {
        Goal g = db.getGoal(goalId);
        if (g != null) {
            etGoalName.setText(g.getName());
            etTargetAmount.setText(String.format(Locale.US, "%.2f", g.getTargetAmount()));
            etSavedAmount.setText(String.format(Locale.US, "%.2f", g.getSavedAmount()));
            loadedSavedAmount = g.getSavedAmount();
            etSavedAmount.setEnabled(false);
            if (g.getTargetDate() > 0) {
                selectedTargetDate = g.getTargetDate();
                etTargetDate.setText(dateFormat.format(new Date(g.getTargetDate())));
            }
            etDescription.setText(g.getDescription() != null ? g.getDescription() : "");
            switchIncludeInTotal.setChecked(g.isIncludeInTotal());

            prioritySpinner.setText(g.getPriorityLabel(), false);

            if (g.isArchived()) statusSpinner.setText("В архиве", false);
            else if (g.isCompleted()) statusSpinner.setText("Завершённая", false);
            else statusSpinner.setText("Активная", false);
        }
    }

    private void saveGoal() {
        String name = etGoalName.getText() != null ? etGoalName.getText().toString().trim() : "";
        String targetStr = etTargetAmount.getText() != null ? etTargetAmount.getText().toString().replace(',', '.').trim() : "";
        String savedStr = etSavedAmount.getText() != null ? etSavedAmount.getText().toString().replace(',', '.').trim() : "";
        String desc = etDescription.getText() != null ? etDescription.getText().toString().trim() : "";
        boolean includeInTotal = switchIncludeInTotal.isChecked();

        if (name.isEmpty()) {
            Toast.makeText(this, "Введите название цели", Toast.LENGTH_SHORT).show();
            return;
        }

        double targetAmount = 0;
        try {
            targetAmount = Double.parseDouble(targetStr);
        } catch (Exception ignored) {}

        if (targetAmount <= 0) {
            Toast.makeText(this, "Введите корректную целевую сумму", Toast.LENGTH_SHORT).show();
            return;
        }

        double savedAmount = 0;
        try {
            if (!savedStr.isEmpty()) savedAmount = Double.parseDouble(savedStr);
        } catch (Exception ignored) {}

        String prioText = prioritySpinner.getText() != null ? prioritySpinner.getText().toString() : "Средний";
        String priority = "medium";
        if ("Высокий".equalsIgnoreCase(prioText)) priority = "high";
        if ("Низкий".equalsIgnoreCase(prioText)) priority = "low";

        String statusText = statusSpinner.getText() != null ? statusSpinner.getText().toString() : "Активная";
        String status = "active";
        if ("Завершённая".equalsIgnoreCase(statusText)) status = "completed";
        if ("В архиве".equalsIgnoreCase(statusText)) status = "archived";

        final double effectiveSaved = goalId > 0 ? loadedSavedAmount : savedAmount;
        boolean isCompleted = "completed".equalsIgnoreCase(status) || effectiveSaved >= targetAmount;

        final String finalName = name;
        final double finalTarget = targetAmount;
        final String finalDesc = desc;
        final boolean finalIncludeInTotal = includeInTotal;
        final String finalPriority = priority;
        final String finalStatus = status;
        final boolean finalCompleted = isCompleted;
        final long finalTargetDate = selectedTargetDate;

        if (goalId > 0) {
            final long existingId = goalId;
            runAsync(() -> syncRepository.updateGoal(existingId, finalName, finalTarget,
                    loadedSavedAmount, finalTargetDate, finalDesc, "🎯", true,
                    finalIncludeInTotal, finalCompleted, finalPriority, finalStatus),
                    "Цель обновлена");
        } else {
            final long accountId = db.getDefaultAccountId();
            if (savedAmount > 0) {
                Account account = db.getAccount(accountId);
                if (account == null || account.isCreditCard()
                        || account.getBalance() + 0.001 < savedAmount) {
                    Toast.makeText(this, "Недостаточно средств для начальной суммы цели", Toast.LENGTH_LONG).show();
                    return;
                }
            }
            final double initialSaved = savedAmount;
            runAsync(() -> {
                SyncRepository.SyncEntityRef ref = syncRepository.createGoal(
                        finalName, finalTarget, 0, finalTargetDate, finalDesc, "🎯",
                        true, finalIncludeInTotal, finalPriority, "active");
                if (initialSaved > 0) {
                    syncRepository.createGoalInitial(ref.getId(), accountId, initialSaved);
                }
            }, "Цель создана");
        }
    }

    private void runAsync(Runnable action, String successMessage) {
        btnSaveGoal.setEnabled(false);
        btnDeleteGoal.setEnabled(false);
        new Thread(() -> {
            try {
                action.run();
                runOnUiThread(() -> {
                    btnSaveGoal.setEnabled(true);
                    btnDeleteGoal.setEnabled(true);
                    Toast.makeText(this, successMessage, Toast.LENGTH_SHORT).show();
                    finish();
                });
            } catch (Exception e) {
                runOnUiThread(() -> {
                    btnSaveGoal.setEnabled(true);
                    btnDeleteGoal.setEnabled(true);
                    Toast.makeText(this, friendlyError(e), Toast.LENGTH_LONG).show();
                });
            }
        }).start();
    }

    private String friendlyError(Exception e) {
        String message = e.getMessage();
        if (message == null) {
            return "Не удалось сохранить цель";
        }
        if (message.contains("insufficient_funds")) {
            return "Недостаточно средств на счёте";
        }
        if (message.contains("insufficient_savings")) {
            return "Недостаточно накоплений";
        }
        if (message.contains("goal_has_savings")) {
            return "Сначала снимите все средства с цели";
        }
        return message.trim().isEmpty() ? "Не удалось сохранить цель" : message;
    }

    private void confirmDelete() {
        Goal goal = db.getGoal(goalId);
        if (goal != null && goal.getSavedAmount() > 0) {
            Toast.makeText(this, "Сначала снимите все средства с цели", Toast.LENGTH_LONG).show();
            return;
        }

        new AlertDialog.Builder(this)
                .setTitle("Удалить цель")
                .setMessage("Вы уверены, что хотите удалить эту цель? Записи об операциях и счетах не будут затронуты.")
                .setPositiveButton("Удалить", (dialog, which) ->
                        runAsync(() -> syncRepository.deleteGoal(goalId), "Цель удалена"))
                .setNegativeButton("Отмена", null)
                .show();
    }
}
