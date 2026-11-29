package com.andrew.fintrack.v4.fragments;

import android.app.DatePickerDialog;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;
import androidx.fragment.app.Fragment;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.andrew.fintrack.Account;
import com.andrew.fintrack.DB;
import com.andrew.fintrack.R;
import com.andrew.fintrack.RecurringTransaction;
import com.andrew.fintrack.sync.SyncRepository;
import com.andrew.fintrack.v4.adapters.RecurringAdapter;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.button.MaterialButtonToggleGroup;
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

/** Planning → Recurring: list, create/edit/delete and active toggle. */
public final class RecurringFragment extends Fragment {
    private DB db;
    private SyncRepository syncRepository;
    private RecurringAdapter adapter;
    private RecyclerView recycler;
    private TextView summary;
    private TextView emptyView;
    private final List<Account> accounts = new ArrayList<>();

    private final SimpleDateFormat dateFormat =
            new SimpleDateFormat("dd.MM.yyyy", Locale.getDefault());

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        return inflater.inflate(R.layout.fragment_recurring, container, false);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        summary = view.findViewById(R.id.recurringSummary);
        emptyView = view.findViewById(R.id.recurringEmpty);
        recycler = view.findViewById(R.id.recurringRecycler);

        db = new DB(requireContext().getApplicationContext());
        syncRepository = SyncRepository.getInstance(requireContext());
        accounts.clear();
        accounts.addAll(db.getAllAccounts());

        adapter = new RecurringAdapter(new RecurringAdapter.Listener() {
            @Override
            public void onRecurringClick(RecurringTransaction item) {
                showRecurringForm(item);
            }

            @Override
            public void onRecurringActiveChanged(RecurringTransaction item, boolean active) {
                toggleActive(item, active);
            }
        });
        recycler.setLayoutManager(new LinearLayoutManager(requireContext()));
        recycler.setAdapter(adapter);
        view.findViewById(R.id.newRecurringButton)
                .setOnClickListener(v -> showRecurringForm(null));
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
        summary = null;
        emptyView = null;
        recycler = null;
        super.onDestroyView();
    }

    private void refresh() {
        if (db == null || getView() == null) {
            return;
        }
        List<RecurringTransaction> items = db.getAllRecurringTransactions();
        adapter.submit(items);
        int active = 0;
        for (RecurringTransaction item : items) {
            if (item.isActive()) {
                active++;
            }
        }
        summary.setText("Активных регулярных: " + active + " из " + items.size());
        emptyView.setVisibility(items.isEmpty() ? View.VISIBLE : View.GONE);
    }

    private void toggleActive(RecurringTransaction item, boolean active) {
        new Thread(() -> {
            try {
                syncRepository.updateRecurring(item.getId(), item.getAmount(), item.getType(),
                        item.getCategory(), item.getNote(), item.getAccountId(),
                        item.getFrequency(), item.getStartDate(), item.getEndDate(),
                        item.getNextDate(), active);
                if (getActivity() != null) {
                    getActivity().runOnUiThread(() -> {
                        if (isAdded()) {
                            refresh();
                        }
                    });
                }
            } catch (Exception error) {
                if (getActivity() != null) {
                    getActivity().runOnUiThread(() -> {
                        if (isAdded()) {
                            refresh();
                            Toast.makeText(requireContext(), readableError(error),
                                    Toast.LENGTH_LONG).show();
                        }
                    });
                }
            }
        }, "recurring-toggle").start();
    }

    private void showRecurringForm(@Nullable RecurringTransaction existing) {
        View view = LayoutInflater.from(requireContext())
                .inflate(R.layout.dialog_recurring_form, null, false);
        MaterialButtonToggleGroup typeToggle = view.findViewById(R.id.recurringTypeToggle);
        MaterialButton expenseButton = view.findViewById(R.id.btnRecurringExpense);
        MaterialButton incomeButton = view.findViewById(R.id.btnRecurringIncome);
        TextInputLayout amountLayout = view.findViewById(R.id.recurringAmountLayout);
        TextInputEditText amountInput = view.findViewById(R.id.recurringAmountInput);
        MaterialAutoCompleteTextView categoryInput = view.findViewById(R.id.recurringCategoryInput);
        TextInputLayout categoryLayout = view.findViewById(R.id.recurringCategoryLayout);
        MaterialAutoCompleteTextView accountInput = view.findViewById(R.id.recurringAccountInput);
        TextInputLayout accountLayout = view.findViewById(R.id.recurringAccountLayout);
        MaterialAutoCompleteTextView frequencyInput = view.findViewById(R.id.recurringFrequencyInput);
        TextInputEditText startInput = view.findViewById(R.id.recurringStartDate);
        TextInputLayout startLayout = view.findViewById(R.id.recurringStartLayout);
        TextInputEditText endInput = view.findViewById(R.id.recurringEndDate);
        TextInputLayout endLayout = view.findViewById(R.id.recurringEndLayout);
        TextInputEditText noteInput = view.findViewById(R.id.recurringNote);
        MaterialSwitch activeSwitch = view.findViewById(R.id.recurringActiveSwitch);
        MaterialButton saveButton = view.findViewById(R.id.recurringSaveButton);
        MaterialButton deleteButton = view.findViewById(R.id.recurringDeleteButton);

        String[] selectedType = {existing == null ? "expense" : existing.getType()};
        long[] selectedAccountId = {
                existing == null
                        ? (accounts.isEmpty() ? -1 : accounts.get(0).getId())
                        : existing.getAccountId()
        };
        long[] selectedStart = {
                existing == null ? System.currentTimeMillis() : existing.getStartDate()
        };
        long[] selectedEnd = {existing == null ? 0 : existing.getEndDate()};

        if ("income".equalsIgnoreCase(selectedType[0])) {
            typeToggle.check(R.id.btnRecurringIncome);
        } else {
            typeToggle.check(R.id.btnRecurringExpense);
        }
        typeToggle.addOnButtonCheckedListener((group, checkedId, isChecked) -> {
            if (!isChecked) {
                return;
            }
            selectedType[0] = checkedId == R.id.btnRecurringIncome ? "income" : "expense";
            String category = textOf(categoryInput);
            if (!contains(categories(selectedType[0]), category)) {
                categoryInput.setText(categories(selectedType[0])[0], false);
            }
        });

        if (existing != null) {
            amountInput.setText(String.format(Locale.US, "%.2f", existing.getAmount()));
            categoryInput.setText(existing.getCategory(), false);
            accountInput.setText(existing.getAccountName(), false);
            frequencyInput.setText(frequencyLabel(existing.getFrequency()), false);
            startInput.setText(dateFormat.format(new Date(selectedStart[0])));
            if (selectedEnd[0] > 0) {
                endInput.setText(dateFormat.format(new Date(selectedEnd[0])));
            }
            noteInput.setText(existing.getNote() == null ? "" : existing.getNote());
            activeSwitch.setChecked(existing.isActive());
            deleteButton.setVisibility(View.VISIBLE);
        } else {
            categoryInput.setText(categories(selectedType[0])[0], false);
            frequencyInput.setText(frequencyLabel(DB.FREQUENCIES[0]), false);
            startInput.setText(dateFormat.format(new Date(selectedStart[0])));
            activeSwitch.setChecked(true);
            deleteButton.setVisibility(View.GONE);
        }

        setupAccountPicker(accountInput, selectedAccountId);
        setupCategoryPicker(categoryInput, selectedType);
        setupFrequencyPicker(frequencyInput, selectedType[0]);

        Runnable startPicker = () -> {
            Calendar initial = Calendar.getInstance();
            initial.setTimeInMillis(selectedStart[0]);
            new DatePickerDialog(requireContext(), (picker, year, month, day) -> {
                Calendar selected = Calendar.getInstance();
                selected.set(year, month, day, 12, 0, 0);
                selected.set(Calendar.MILLISECOND, 0);
                selectedStart[0] = selected.getTimeInMillis();
                startInput.setText(dateFormat.format(selected.getTime()));
            }, initial.get(Calendar.YEAR), initial.get(Calendar.MONTH),
                    initial.get(Calendar.DAY_OF_MONTH)).show();
        };
        startInput.setOnClickListener(v -> startPicker.run());
        startLayout.setEndIconOnClickListener(v -> startPicker.run());

        Runnable endPicker = () -> {
            Calendar initial = Calendar.getInstance();
            if (selectedEnd[0] > 0) {
                initial.setTimeInMillis(selectedEnd[0]);
            }
            new DatePickerDialog(requireContext(), (picker, year, month, day) -> {
                Calendar selected = Calendar.getInstance();
                selected.set(year, month, day, 12, 0, 0);
                selected.set(Calendar.MILLISECOND, 0);
                selectedEnd[0] = selected.getTimeInMillis();
                endInput.setText(dateFormat.format(selected.getTime()));
            }, initial.get(Calendar.YEAR), initial.get(Calendar.MONTH),
                    initial.get(Calendar.DAY_OF_MONTH)).show();
        };
        endInput.setOnClickListener(v -> endPicker.run());
        endLayout.setEndIconOnClickListener(v -> endPicker.run());

        AlertDialog dialog = new MaterialAlertDialogBuilder(requireContext())
                .setTitle(existing == null ? "Новый регулярный платёж" : "Редактировать регулярный")
                .setView(view)
                .create();

        saveButton.setOnClickListener(v -> {
            amountLayout.setError(null);
            categoryLayout.setError(null);
            accountLayout.setError(null);
            double amount = parse(textOf(amountInput));
            String category = textOf(categoryInput);
            long accountId = selectedAccountId[0];
            if (amount <= 0) {
                amountLayout.setError("Введите сумму больше нуля");
                return;
            }
            if (category.isEmpty()) {
                categoryLayout.setError("Выберите категорию");
                return;
            }
            if (accountId <= 0) {
                accountLayout.setError("Выберите счёт");
                return;
            }
            if (selectedEnd[0] > 0 && selectedEnd[0] < selectedStart[0]) {
                endLayout.setError("Дата окончания раньше начала");
                return;
            }
            String frequency = frequencyStorage(textOf(frequencyInput));
            String note = textOf(noteInput);
            boolean active = activeSwitch.isChecked();
            long start = selectedStart[0];
            long end = selectedEnd[0];
            saveButton.setEnabled(false);
            new Thread(() -> {
                try {
                    if (existing != null) {
                        long nextDate = existing.getNextDate();
                        if (existing.getStartDate() != start
                                || !frequencyStorage(existing.getFrequency()).equals(frequency)) {
                            nextDate = start;
                        }
                        syncRepository.updateRecurring(existing.getId(), amount, selectedType[0],
                                category, note, accountId, frequency, start, end, nextDate, active);
                    } else {
                        SyncRepository.SyncEntityRef ref = syncRepository.createRecurring(
                                amount, selectedType[0], category, note, accountId,
                                frequency, start, end);
                        if (!active) {
                            syncRepository.updateRecurring(ref.getId(), amount, selectedType[0],
                                    category, note, accountId, frequency, start, end, start, false);
                        }
                    }
                    showSuccess(dialog, saveButton,
                            existing == null ? "Регулярный платёж создан" : "Регулярный платёж обновлён");
                } catch (Exception error) {
                    showFailure(saveButton, error);
                }
            }, "recurring-save").start();
        });

        deleteButton.setOnClickListener(v -> {
            dialog.dismiss();
            confirmDelete(existing);
        });

        dialog.show();
    }

    private void setupAccountPicker(MaterialAutoCompleteTextView input, long[] selectedId) {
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
        if (selectedId[0] > 0) {
            for (Account account : accounts) {
                if (account.getId() == selectedId[0]) {
                    input.setText(account.getName(), false);
                    return;
                }
            }
        }
        if (!accounts.isEmpty()) {
            selectedId[0] = accounts.get(0).getId();
            input.setText(accounts.get(0).getName(), false);
        }
    }

    private void setupCategoryPicker(MaterialAutoCompleteTextView input, String[] selectedType) {
        input.setOnClickListener(v -> {
            String[] values = categories(selectedType[0]);
            new MaterialAlertDialogBuilder(requireContext())
                    .setTitle("Категория")
                    .setItems(values, (dialog, which) -> input.setText(values[which], false))
                    .show();
        });
    }

    private void setupFrequencyPicker(MaterialAutoCompleteTextView input, String type) {
        input.setOnClickListener(v -> new MaterialAlertDialogBuilder(requireContext())
                .setTitle("Частота")
                .setItems(DB.FREQUENCIES, (dialog, which) ->
                        input.setText(DB.FREQUENCIES[which], false))
                .show());
    }

    private void confirmDelete(@Nullable RecurringTransaction item) {
        if (item == null) {
            return;
        }
        new MaterialAlertDialogBuilder(requireContext())
                .setTitle("Удалить регулярный платёж?")
                .setMessage("Шаблон «" + item.getCategory() + "» будет удалён.")
                .setPositiveButton("Удалить", (dialog, which) -> new Thread(() -> {
                    try {
                        syncRepository.deleteRecurring(item.getId());
                        if (getActivity() != null) {
                            getActivity().runOnUiThread(() -> {
                                if (isAdded()) {
                                    refresh();
                                    Toast.makeText(requireContext(),
                                            "Регулярный платёж удалён", Toast.LENGTH_SHORT).show();
                                }
                            });
                        }
                    } catch (Exception error) {
                        if (getActivity() != null) {
                            getActivity().runOnUiThread(() -> {
                                if (isAdded()) {
                                    Toast.makeText(requireContext(), readableError(error),
                                            Toast.LENGTH_LONG).show();
                                }
                            });
                        }
                    }
                }, "recurring-delete").start())
                .setNegativeButton("Отмена", null)
                .show();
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
            return "Не удалось сохранить регулярный платёж";
        }
        if (message.contains("Unable to create recurring transaction")) {
            return "Не удалось создать регулярный платёж";
        }
        return message;
    }

    private String[] categories(String type) {
        return "income".equalsIgnoreCase(type) ? DB.INCOMES : DB.EXPENSES;
    }

    private boolean contains(String[] values, String value) {
        for (String item : values) {
            if (item.equals(value)) {
                return true;
            }
        }
        return false;
    }

    private String frequencyLabel(String frequency) {
        if ("daily".equalsIgnoreCase(frequency) || "Ежедневно".equalsIgnoreCase(frequency)) {
            return "Ежедневно";
        }
        if ("weekly".equalsIgnoreCase(frequency) || "Еженедельно".equalsIgnoreCase(frequency)) {
            return "Еженедельно";
        }
        if ("yearly".equalsIgnoreCase(frequency) || "Ежегодно".equalsIgnoreCase(frequency)) {
            return "Ежегодно";
        }
        return "Ежемесячно";
    }

    private String frequencyStorage(String label) {
        if ("Ежедневно".equalsIgnoreCase(label) || "daily".equalsIgnoreCase(label)) {
            return "daily";
        }
        if ("Еженедельно".equalsIgnoreCase(label) || "weekly".equalsIgnoreCase(label)) {
            return "weekly";
        }
        if ("Ежегодно".equalsIgnoreCase(label) || "yearly".equalsIgnoreCase(label)) {
            return "yearly";
        }
        return "monthly";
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
