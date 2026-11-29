package com.andrew.fintrack.v4.fragments;

import android.app.DatePickerDialog;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;
import androidx.core.content.ContextCompat;
import androidx.fragment.app.Fragment;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.andrew.fintrack.v4.util.FormatUtil;
import com.andrew.fintrack.Account;
import com.andrew.fintrack.DB;
import com.andrew.fintrack.Goal;
import com.andrew.fintrack.R;
import com.andrew.fintrack.SavingsRecommendation;
import com.andrew.fintrack.sync.SyncRepository;
import com.andrew.fintrack.v4.adapters.GoalsAdapter;
import com.andrew.fintrack.v4.theme.ThemeManager;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.materialswitch.MaterialSwitch;
import com.google.android.material.textfield.MaterialAutoCompleteTextView;
import com.google.android.material.textfield.TextInputEditText;
import com.google.android.material.textfield.TextInputLayout;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/** Planning → Goals: summary, goal cards and deposit/withdraw/edit dialogs. */
public final class GoalsFragment extends Fragment {
    private static final String[] PRIORITIES = {"Высокий", "Средний", "Низкий"};

    private DB db;
    private SyncRepository syncRepository;
    private GoalsAdapter adapter;
    private RecyclerView recycler;
    private TextView summaryAmount;
    private TextView summarySubtitle;
    private TextView emptyView;
    private ProgressBar summaryProgress;
    private final List<Account> accounts = new ArrayList<>();

    private final SimpleDateFormat dateFormat =
            new SimpleDateFormat("dd.MM.yyyy", Locale.getDefault());
    private final SimpleDateFormat syncDateFormat =
            new SimpleDateFormat("yyyy-MM-dd", Locale.US);

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        return inflater.inflate(R.layout.fragment_goals, container, false);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        summaryAmount = view.findViewById(R.id.goalsSummaryAmount);
        summarySubtitle = view.findViewById(R.id.goalsSummarySubtitle);
        summaryProgress = view.findViewById(R.id.goalsSummaryProgress);
        emptyView = view.findViewById(R.id.goalsEmpty);
        recycler = view.findViewById(R.id.goalsRecycler);

        db = new DB(requireContext().getApplicationContext());
        syncRepository = SyncRepository.getInstance(requireContext());
        accounts.clear();
        accounts.addAll(db.getAllAccounts());

        adapter = new GoalsAdapter(this::showGoalDetails);
        recycler.setLayoutManager(new LinearLayoutManager(requireContext()));
        recycler.setAdapter(adapter);
        view.findViewById(R.id.newGoalButton).setOnClickListener(v -> showGoalForm(null));
    }

    @Override
    public void onResume() {
        super.onResume();
        if (db != null && getView() != null) {
            refresh();
        }
    }

    @Override
    public void onDestroyView() {
        recycler.setAdapter(null);
        if (db != null) {
            db.close();
            db = null;
        }
        summaryAmount = null;
        summarySubtitle = null;
        summaryProgress = null;
        emptyView = null;
        recycler = null;
        super.onDestroyView();
    }

    private void refresh() {
        if (db == null || getView() == null) {
            return;
        }
        List<Goal> goals = db.getAllGoals();
        adapter.submit(goals);

        double totalTarget = 0;
        double totalSaved = 0;
        for (Goal goal : goals) {
            totalTarget += Math.max(0, goal.getTargetAmount());
            totalSaved += Math.max(0, goal.getSavedAmount());
        }
        int percent = totalTarget > 0
                ? (int) Math.round(totalSaved / totalTarget * 100) : 0;
        int barPercent = Math.max(0, Math.min(100, percent));

        SavingsRecommendation recommendation = db.getSavingsRecommendation(0, 0, 0);
        summaryAmount.setText(FormatUtil.money(totalSaved));
        summarySubtitle.setText(percent + "% от общей суммы целей · рекомендуется "
                + FormatUtil.money(recommendation.getRecommendedMonthlySavings()) + "/мес");
        summaryProgress.setProgress(barPercent);
        emptyView.setVisibility(goals.isEmpty() ? View.VISIBLE : View.GONE);
    }

    private void showGoalDetails(Goal goal) {
        View view = LayoutInflater.from(requireContext())
                .inflate(R.layout.dialog_goal_details, null, false);
        TextView title = view.findViewById(R.id.goalDetailsTitle);
        TextView meta = view.findViewById(R.id.goalDetailsMeta);
        TextView remaining = view.findViewById(R.id.goalDetailsRemaining);
        TextView date = view.findViewById(R.id.goalDetailsDate);
        ProgressBar progress = view.findViewById(R.id.goalDetailsProgress);

        title.setText(goal.getName());
        int percent = Math.max(0, Math.min(100, goal.getPercentCompleted()));
        meta.setText(FormatUtil.money(goal.getSavedAmount()) + " из "
                + FormatUtil.money(goal.getTargetAmount()) + " · " + percent + "%");
        remaining.setText("Осталось " + FormatUtil.money(goal.getRemainingAmount()));
        date.setText(goal.getTargetDate() > 0
                ? "до " + dateFormat.format(new Date(goal.getTargetDate()))
                : "Без срока");
        progress.setProgress(percent);
        progress.setProgressTintList(android.content.res.ColorStateList.valueOf(
                goal.isCompleted()
                        ? ThemeManager.outline(requireContext())
                        : ThemeManager.primary(requireContext())));

        AlertDialog dialog = new MaterialAlertDialogBuilder(requireContext())
                .setView(view)
                .create();
        view.findViewById(R.id.goalDetailsDeposit).setOnClickListener(v -> {
            dialog.dismiss();
            showGoalTransfer(goal, true);
        });
        view.findViewById(R.id.goalDetailsWithdraw).setOnClickListener(v -> {
            dialog.dismiss();
            showGoalTransfer(goal, false);
        });
        view.findViewById(R.id.goalDetailsEdit).setOnClickListener(v -> {
            dialog.dismiss();
            showGoalForm(goal);
        });
        view.findViewById(R.id.goalDetailsDelete).setOnClickListener(v -> {
            dialog.dismiss();
            confirmDeleteGoal(goal);
        });
        dialog.show();
    }

    private void showGoalForm(@Nullable Goal existing) {
        View view = LayoutInflater.from(requireContext())
                .inflate(R.layout.dialog_goal_form, null, false);
        TextInputLayout nameLayout = view.findViewById(R.id.goalNameLayout);
        TextInputLayout targetLayout = view.findViewById(R.id.goalTargetLayout);
        TextInputEditText nameInput = view.findViewById(R.id.goalNameInput);
        TextInputEditText targetInput = view.findViewById(R.id.goalTargetInput);
        TextInputEditText dateInput = view.findViewById(R.id.goalDateInput);
        TextInputLayout dateLayout = view.findViewById(R.id.goalDateLayout);
        MaterialAutoCompleteTextView priorityInput = view.findViewById(R.id.goalPriorityInput);
        TextInputEditText descriptionInput = view.findViewById(R.id.goalDescriptionInput);
        MaterialSwitch includeSwitch = view.findViewById(R.id.goalIncludeSwitch);
        TextInputEditText initialInput = view.findViewById(R.id.goalInitialInput);
        TextInputLayout initialLayout = view.findViewById(R.id.goalInitialLayout);
        TextInputLayout accountLayout = view.findViewById(R.id.goalAccountLayout);
        MaterialAutoCompleteTextView accountInput = view.findViewById(R.id.goalAccountInput);
        MaterialButton saveButton = view.findViewById(R.id.goalSaveButton);
        MaterialButton deleteButton = view.findViewById(R.id.goalDeleteButton);

        setupPriorityDropdown(priorityInput);

        final long[] selectedAccountId = {accounts.isEmpty() ? -1 : accounts.get(0).getId()};
        setupAccountDropdown(accountInput, selectedAccountId);
        final long[] selectedTargetDate = {existing == null ? 0 : existing.getTargetDate()};

        if (existing != null) {
            nameInput.setText(existing.getName());
            targetInput.setText(String.format(Locale.US, "%.2f", existing.getTargetAmount()));
            descriptionInput.setText(existing.getDescription() == null ? "" : existing.getDescription());
            includeSwitch.setChecked(existing.isIncludeInTotal());
            priorityInput.setText(existing.getPriorityLabel(), false);
            if (selectedTargetDate[0] > 0) {
                dateInput.setText(dateFormat.format(new Date(selectedTargetDate[0])));
            }
            initialLayout.setVisibility(View.GONE);
            accountLayout.setVisibility(View.GONE);
            deleteButton.setVisibility(View.VISIBLE);
        } else {
            initialLayout.setVisibility(View.VISIBLE);
            accountLayout.setVisibility(View.VISIBLE);
            deleteButton.setVisibility(View.GONE);
        }

        Runnable openDatePicker = () -> {
            Calendar initial = Calendar.getInstance();
            if (selectedTargetDate[0] > 0) {
                initial.setTimeInMillis(selectedTargetDate[0]);
            }
            new DatePickerDialog(requireContext(), (picker, year, month, day) -> {
                Calendar selected = Calendar.getInstance();
                selected.set(year, month, day, 12, 0, 0);
                selected.set(Calendar.MILLISECOND, 0);
                selectedTargetDate[0] = selected.getTimeInMillis();
                dateInput.setText(dateFormat.format(selected.getTime()));
            }, initial.get(Calendar.YEAR), initial.get(Calendar.MONTH),
                    initial.get(Calendar.DAY_OF_MONTH)).show();
        };
        dateInput.setOnClickListener(v -> openDatePicker.run());
        dateLayout.setEndIconOnClickListener(v -> openDatePicker.run());

        AlertDialog dialog = new MaterialAlertDialogBuilder(requireContext())
                .setTitle(existing == null ? "Новая цель" : "Редактировать цель")
                .setView(view)
                .create();

        saveButton.setOnClickListener(v -> {
            nameLayout.setError(null);
            targetLayout.setError(null);
            String name = textOf(nameInput);
            double target = parse(textOf(targetInput));
            if (name.isEmpty()) {
                nameLayout.setError("Введите название");
                return;
            }
            if (target <= 0) {
                targetLayout.setError("Введите сумму больше нуля");
                return;
            }
            String priority = priorityCode(textOf(priorityInput));
            String description = textOf(descriptionInput);
            boolean include = includeSwitch.isChecked();
            double initial = existing == null ? parse(textOf(initialInput)) : 0;
            long accountId = existing == null ? selectedAccountId[0] : -1;
            if (existing == null && initial > 0 && accountId <= 0) {
                Toast.makeText(requireContext(), "Выберите счёт для начальной суммы",
                        Toast.LENGTH_SHORT).show();
                return;
            }

            saveButton.setEnabled(false);
            new Thread(() -> {
                try {
                    if (existing != null) {
                        boolean completed = existing.getSavedAmount() >= target || existing.isCompleted();
                        String status = completed ? "completed" : existing.getStatus();
                        syncRepository.updateGoal(existing.getId(), name, target,
                                existing.getSavedAmount(), selectedTargetDate[0], description,
                                existing.getIcon(), true, include, completed, priority, status);
                    } else {
                        SyncRepository.SyncEntityRef ref = syncRepository.createGoal(
                                name, target, 0, selectedTargetDate[0], description,
                                "", true, include, priority, "active");
                        if (initial > 0) {
                            syncRepository.createGoalInitial(ref.getId(), accountId, initial);
                        }
                    }
                    showSuccess(dialog, saveButton, existing == null ? "Цель создана" : "Цель обновлена");
                } catch (Exception error) {
                    showFailure(saveButton, error);
                }
            }, "goal-save").start();
        });

        deleteButton.setOnClickListener(v -> {
            dialog.dismiss();
            confirmDeleteGoal(existing);
        });

        dialog.show();
    }

    private void showGoalTransfer(Goal goal, boolean deposit) {
        View view = LayoutInflater.from(requireContext())
                .inflate(R.layout.dialog_goal_transfer, null, false);
        TextInputLayout amountLayout = view.findViewById(R.id.goalTransferAmountLayout);
        TextInputEditText amountInput = view.findViewById(R.id.goalTransferAmount);
        TextInputLayout accountLayout = view.findViewById(R.id.goalTransferAccountLayout);
        MaterialAutoCompleteTextView accountInput = view.findViewById(R.id.goalTransferAccount);
        TextInputEditText dateInput = view.findViewById(R.id.goalTransferDate);
        TextInputLayout dateLayout = view.findViewById(R.id.goalTransferDateLayout);
        TextInputEditText noteInput = view.findViewById(R.id.goalTransferNote);
        MaterialButton saveButton = view.findViewById(R.id.goalTransferSave);
        MaterialButton cancelButton = view.findViewById(R.id.goalTransferCancel);

        final long[] selectedAccountId = {accounts.isEmpty() ? -1 : accounts.get(0).getId()};
        setupAccountDropdown(accountInput, selectedAccountId);
        final long[] selectedDate = {System.currentTimeMillis()};
        dateInput.setText(dateFormat.format(new Date(selectedDate[0])));

        Runnable openDatePicker = () -> {
            Calendar initial = Calendar.getInstance();
            initial.setTimeInMillis(selectedDate[0]);
            new DatePickerDialog(requireContext(), (picker, year, month, day) -> {
                Calendar selected = Calendar.getInstance();
                selected.set(year, month, day, 12, 0, 0);
                selected.set(Calendar.MILLISECOND, 0);
                selectedDate[0] = selected.getTimeInMillis();
                dateInput.setText(dateFormat.format(selected.getTime()));
            }, initial.get(Calendar.YEAR), initial.get(Calendar.MONTH),
                    initial.get(Calendar.DAY_OF_MONTH)).show();
        };
        dateInput.setOnClickListener(v -> openDatePicker.run());
        dateLayout.setEndIconOnClickListener(v -> openDatePicker.run());

        AlertDialog dialog = new MaterialAlertDialogBuilder(requireContext())
                .setTitle(deposit ? "Пополнить цель" : "Снять из цели")
                .setView(view)
                .create();

        cancelButton.setOnClickListener(v -> dialog.dismiss());
        saveButton.setOnClickListener(v -> {
            amountLayout.setError(null);
            accountLayout.setError(null);
            double amount = parse(textOf(amountInput));
            long accountId = selectedAccountId[0];
            if (amount <= 0) {
                amountLayout.setError("Введите сумму больше нуля");
                return;
            }
            if (accountId <= 0) {
                accountLayout.setError("Выберите счёт");
                return;
            }
            if (!deposit && amount > goal.getSavedAmount() + 0.001) {
                amountLayout.setError("В цели только " + FormatUtil.money(goal.getSavedAmount()));
                return;
            }

            String occurredOn = syncDateFormat.format(new Date(selectedDate[0]));
            String note = textOf(noteInput);
            saveButton.setEnabled(false);
            new Thread(() -> {
                try {
                    if (deposit) {
                        syncRepository.goalDeposit(goal.getId(), accountId, amount, occurredOn, note);
                    } else {
                        syncRepository.goalWithdraw(goal.getId(), accountId, amount, occurredOn, note);
                    }
                    showSuccess(dialog, saveButton, deposit ? "Цель пополнена" : "Средства сняты");
                } catch (Exception error) {
                    showFailure(saveButton, error);
                }
            }, "goal-transfer").start();
        });
        dialog.show();
    }

    private void confirmDeleteGoal(@Nullable Goal goal) {
        if (goal == null) {
            return;
        }
        if (goal.getSavedAmount() > 0) {
            Toast.makeText(requireContext(),
                    "Сначала снимите накопления из цели", Toast.LENGTH_LONG).show();
            return;
        }
        new MaterialAlertDialogBuilder(requireContext())
                .setTitle("Удалить цель?")
                .setMessage("Цель «" + goal.getName() + "» будет удалена.")
                .setPositiveButton("Удалить", (dialog, which) -> new Thread(() -> {
                    try {
                        syncRepository.deleteGoal(goal.getId());
                        if (getActivity() != null) {
                            getActivity().runOnUiThread(() -> {
                                if (isAdded()) {
                                    refresh();
                                    Toast.makeText(requireContext(),
                                            "Цель удалена", Toast.LENGTH_SHORT).show();
                                }
                            });
                        }
                    } catch (Exception error) {
                        if (getActivity() != null) {
                            getActivity().runOnUiThread(() -> {
                                if (isAdded()) {
                                    Toast.makeText(requireContext(),
                                            readableError(error), Toast.LENGTH_LONG).show();
                                }
                            });
                        }
                    }
                }, "goal-delete").start())
                .setNegativeButton("Отмена", null)
                .show();
    }

    private void setupAccountDropdown(MaterialAutoCompleteTextView input, long[] selectedId) {
        input.setOnClickListener(v -> {
            List<String> names = new ArrayList<>();
            for (Account account : accounts) {
                names.add(account.getName());
            }
            new MaterialAlertDialogBuilder(requireContext())
                    .setTitle("Счёт")
                    .setItems(names.toArray(new String[0]), (dialog, which) -> {
                        if (which >= 0 && which < accounts.size()) {
                            selectedId[0] = accounts.get(which).getId();
                            input.setText(accounts.get(which).getName(), false);
                        }
                    })
                    .show();
        });
        if (!accounts.isEmpty()) {
            selectedId[0] = accounts.get(0).getId();
            input.setText(accounts.get(0).getName(), false);
        }
    }

    private void setupPriorityDropdown(MaterialAutoCompleteTextView input) {
        input.setText(PRIORITIES[1], false);
        input.setOnClickListener(v -> new MaterialAlertDialogBuilder(requireContext())
                .setTitle("Приоритет")
                .setItems(PRIORITIES, (dialog, which) ->
                        input.setText(PRIORITIES[which], false))
                .show());
    }

    private void showSuccess(AlertDialog dialog, MaterialButton button, String message) {
        if (getActivity() == null) {
            return;
        }
        getActivity().runOnUiThread(() -> {
            if (!isAdded()) {
                return;
            }
            button.setEnabled(true);
            dialog.dismiss();
            refresh();
            Toast.makeText(requireContext(), message, Toast.LENGTH_SHORT).show();
        });
    }

    private void showFailure(MaterialButton button, Exception error) {
        if (getActivity() == null) {
            return;
        }
        getActivity().runOnUiThread(() -> {
            if (!isAdded()) {
                return;
            }
            button.setEnabled(true);
            Toast.makeText(requireContext(), readableError(error), Toast.LENGTH_LONG).show();
        });
    }

    private String readableError(Exception error) {
        String message = error.getMessage();
        if (message == null || message.trim().isEmpty()) {
            return "Не удалось выполнить операцию";
        }
        if (message.contains("insufficient_funds")) {
            return "Недостаточно средств на счёте";
        }
        if (message.contains("insufficient_savings")) {
            return "В цели недостаточно накоплений";
        }
        if (message.contains("Unable to create goal")) {
            return "Не удалось создать цель";
        }
        return message;
    }

    private String priorityCode(String label) {
        if ("Высокий".equalsIgnoreCase(label)) {
            return "high";
        }
        if ("Низкий".equalsIgnoreCase(label)) {
            return "low";
        }
        return "medium";
    }

    private double parse(String value) {
        if (value == null) {
            return 0;
        }
        String normalized = value.trim().replace(" ", "").replace(',', '.');
        try {
            return Double.parseDouble(normalized);
        } catch (NumberFormatException ignored) {
            return 0;
        }
    }

    private String textOf(TextView view) {
        return view.getText() == null ? "" : view.getText().toString().trim();
    }
}
