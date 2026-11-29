package com.andrew.fintrack.v4.fragments;

import android.app.DatePickerDialog;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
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
import com.andrew.fintrack.Debt;
import com.andrew.fintrack.DebtRepayment;
import com.andrew.fintrack.R;
import com.andrew.fintrack.sync.SyncRepository;
import com.andrew.fintrack.v4.adapters.DebtsAdapter;
import com.andrew.fintrack.v4.theme.ThemeManager;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.button.MaterialButtonToggleGroup;
import com.google.android.material.chip.ChipGroup;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.textfield.MaterialAutoCompleteTextView;
import com.google.android.material.textfield.TextInputEditText;
import com.google.android.material.textfield.TextInputLayout;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/** Planning → Debts: filters, CRUD, repayments and history. */
public final class DebtsFragment extends Fragment {
    private DB db;
    private SyncRepository syncRepository;
    private DebtsAdapter adapter;
    private RecyclerView recycler;
    private ChipGroup filterChips;
    private TextView emptyView;
    private String currentFilter = "all";
    private final List<Account> accounts = new ArrayList<>();

    private final SimpleDateFormat dateFormat =
            new SimpleDateFormat("dd.MM.yyyy", Locale.getDefault());

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        return inflater.inflate(R.layout.fragment_debts, container, false);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        filterChips = view.findViewById(R.id.debtFilterChips);
        emptyView = view.findViewById(R.id.debtsEmpty);
        recycler = view.findViewById(R.id.debtsRecycler);

        db = new DB(requireContext().getApplicationContext());
        syncRepository = SyncRepository.getInstance(requireContext());
        accounts.clear();
        accounts.addAll(db.getAllAccounts());

        adapter = new DebtsAdapter(this::showDebtDetails);
        recycler.setLayoutManager(new LinearLayoutManager(requireContext()));
        recycler.setAdapter(adapter);

        filterChips.setOnCheckedStateChangeListener((group, checkedIds) -> {
            if (checkedIds.isEmpty()) {
                return;
            }
            int checked = checkedIds.get(0);
            if (checked == R.id.debtFilterIOwe) {
                currentFilter = "i_owe";
            } else if (checked == R.id.debtFilterOwedToMe) {
                currentFilter = "owed_to_me";
            } else {
                currentFilter = "all";
            }
            refresh();
        });
        view.findViewById(R.id.newDebtButton).setOnClickListener(v -> showDebtForm(null));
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
        filterChips = null;
        emptyView = null;
        recycler = null;
        super.onDestroyView();
    }

    private void refresh() {
        if (db == null || getView() == null) {
            return;
        }
        List<Debt> filtered = new ArrayList<>();
        for (Debt debt : db.getAllDebts()) {
            if ("i_owe".equals(currentFilter) && !debt.isIOwe()) {
                continue;
            }
            if ("owed_to_me".equals(currentFilter) && !debt.isOwedToMe()) {
                continue;
            }
            filtered.add(debt);
        }
        adapter.submit(filtered);
        emptyView.setVisibility(filtered.isEmpty() ? View.VISIBLE : View.GONE);
    }

    private void showDebtDetails(Debt debt) {
        View view = LayoutInflater.from(requireContext())
                .inflate(R.layout.dialog_debt_details, null, false);
        TextView title = view.findViewById(R.id.debtDetailsTitle);
        TextView direction = view.findViewById(R.id.debtDetailsDirection);
        TextView remaining = view.findViewById(R.id.debtDetailsRemaining);
        TextView original = view.findViewById(R.id.debtDetailsOriginal);
        TextView description = view.findViewById(R.id.debtDetailsDescription);
        TextView date = view.findViewById(R.id.debtDetailsDate);
        MaterialButton repay = view.findViewById(R.id.debtDetailsRepay);

        title.setText(debt.getPersonName());
        direction.setText(debt.isIOwe() ? "Я должен" : "Мне должны");
        remaining.setText(FormatUtil.money(debt.getRemainingAmount()));
        remaining.setTextColor(ContextCompat.getColor(requireContext(),
                debt.isIOwe() ? R.color.fin_expense : R.color.fin_income));
        original.setText("из " + FormatUtil.money(debt.getOriginalAmount()));
        description.setText(debt.getDescription() == null || debt.getDescription().trim().isEmpty()
                ? "Без описания" : debt.getDescription());
        date.setText("Создан " + dateFormat.format(new Date(debt.getCreatedDate()))
                + " · " + (debt.isFullyRepaid() ? "погашен" : "активен"));
        repay.setEnabled(!debt.isFullyRepaid());

        AlertDialog dialog = new MaterialAlertDialogBuilder(requireContext())
                .setView(view)
                .create();
        view.findViewById(R.id.debtDetailsRepay).setOnClickListener(v -> {
            dialog.dismiss();
            showRepayment(debt);
        });
        view.findViewById(R.id.debtDetailsHistory).setOnClickListener(v -> {
            dialog.dismiss();
            showHistory(debt);
        });
        view.findViewById(R.id.debtDetailsEdit).setOnClickListener(v -> {
            dialog.dismiss();
            showDebtForm(debt);
        });
        view.findViewById(R.id.debtDetailsDelete).setOnClickListener(v -> {
            dialog.dismiss();
            confirmDelete(debt);
        });
        dialog.show();
    }

    private void showDebtForm(@Nullable Debt existing) {
        View view = LayoutInflater.from(requireContext())
                .inflate(R.layout.dialog_debt_form, null, false);
        MaterialButtonToggleGroup typeToggle = view.findViewById(R.id.debtTypeToggle);
        TextInputLayout personLayout = view.findViewById(R.id.debtPersonLayout);
        TextInputLayout amountLayout = view.findViewById(R.id.debtAmountLayout);
        TextInputEditText personInput = view.findViewById(R.id.debtPersonInput);
        TextInputEditText amountInput = view.findViewById(R.id.debtAmountInput);
        TextInputEditText descriptionInput = view.findViewById(R.id.debtDescriptionInput);
        MaterialButton saveButton = view.findViewById(R.id.debtSaveButton);
        MaterialButton deleteButton = view.findViewById(R.id.debtDeleteButton);

        final String[] selectedType = {
                existing == null ? Debt.TYPE_I_OWE : existing.getType()
        };
        if (Debt.TYPE_OWED_TO_ME.equalsIgnoreCase(selectedType[0])) {
            typeToggle.check(R.id.debtTypeOwedToMe);
        } else {
            typeToggle.check(R.id.debtTypeIOwe);
        }
        typeToggle.addOnButtonCheckedListener((group, checkedId, isChecked) -> {
            if (isChecked) {
                selectedType[0] = checkedId == R.id.debtTypeOwedToMe
                        ? Debt.TYPE_OWED_TO_ME : Debt.TYPE_I_OWE;
            }
        });

        if (existing != null) {
            personInput.setText(existing.getPersonName());
            amountInput.setText(String.format(Locale.US, "%.2f", existing.getOriginalAmount()));
            descriptionInput.setText(existing.getDescription() == null
                    ? "" : existing.getDescription());
            typeToggle.setEnabled(false);
            amountInput.setEnabled(false);
            deleteButton.setVisibility(View.VISIBLE);
        } else {
            amountInput.setEnabled(true);
            deleteButton.setVisibility(View.GONE);
        }

        AlertDialog dialog = new MaterialAlertDialogBuilder(requireContext())
                .setTitle(existing == null ? "Новый долг" : "Редактировать долг")
                .setView(view)
                .create();

        saveButton.setOnClickListener(v -> {
            personLayout.setError(null);
            amountLayout.setError(null);
            String person = textOf(personInput);
            if (person.isEmpty()) {
                personLayout.setError("Введите имя");
                return;
            }
            if (existing != null) {
                saveButton.setEnabled(false);
                new Thread(() -> {
                    try {
                        syncRepository.updateDebt(existing.getId(), person, textOf(descriptionInput));
                        showSuccess(dialog, saveButton, "Долг обновлён");
                    } catch (Exception error) {
                        showFailure(saveButton, error);
                    }
                }, "debt-update").start();
                return;
            }
            double amount = parse(textOf(amountInput));
            if (amount <= 0) {
                amountLayout.setError("Введите сумму больше нуля");
                return;
            }
            saveButton.setEnabled(false);
            new Thread(() -> {
                try {
                    syncRepository.createDebt(person, selectedType[0], amount,
                            textOf(descriptionInput));
                    showSuccess(dialog, saveButton, "Долг создан");
                } catch (Exception error) {
                    showFailure(saveButton, error);
                }
            }, "debt-save").start();
        });

        deleteButton.setOnClickListener(v -> {
            dialog.dismiss();
            confirmDelete(existing);
        });

        dialog.show();
    }

    private void showRepayment(Debt debt) {
        if (debt.isFullyRepaid()) {
            Toast.makeText(requireContext(), "Долг уже погашен", Toast.LENGTH_SHORT).show();
            return;
        }
        View view = LayoutInflater.from(requireContext())
                .inflate(R.layout.dialog_debt_repayment, null, false);
        TextInputLayout amountLayout = view.findViewById(R.id.debtRepayAmountLayout);
        TextInputEditText amountInput = view.findViewById(R.id.debtRepayAmount);
        TextInputLayout accountLayout = view.findViewById(R.id.debtRepayAccountLayout);
        MaterialAutoCompleteTextView accountInput = view.findViewById(R.id.debtRepayAccount);
        TextInputEditText dateInput = view.findViewById(R.id.debtRepayDate);
        TextInputLayout dateLayout = view.findViewById(R.id.debtRepayDateLayout);
        TextInputEditText noteInput = view.findViewById(R.id.debtRepayNote);
        MaterialButton saveButton = view.findViewById(R.id.debtRepaySave);
        MaterialButton cancelButton = view.findViewById(R.id.debtRepayCancel);

        final long[] selectedAccountId = {accounts.isEmpty() ? -1 : accounts.get(0).getId()};
        setupAccountPicker(accountInput, selectedAccountId);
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
                .setTitle("Погасить долг")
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
            if (amount > debt.getRemainingAmount() + 0.001) {
                amountLayout.setError("Остаток долга " + FormatUtil.money(debt.getRemainingAmount()));
                return;
            }
            if (accountId <= 0) {
                accountLayout.setError("Выберите счёт");
                return;
            }
            saveButton.setEnabled(false);
            new Thread(() -> {
                try {
                    syncRepository.createDebtRepayment(debt.getId(), accountId, amount,
                            selectedDate[0], textOf(noteInput));
                    showSuccess(dialog, saveButton, "Погашение сохранено");
                } catch (Exception error) {
                    showFailure(saveButton, error);
                }
            }, "debt-repay").start();
        });
        dialog.show();
    }

    private void showHistory(Debt debt) {
        View view = LayoutInflater.from(requireContext())
                .inflate(R.layout.dialog_debt_history, null, false);
        LinearLayout container = view.findViewById(R.id.debtHistoryContainer);
        List<DebtRepayment> repayments = db.getRepaymentsForDebt(debt.getId());
        if (repayments.isEmpty()) {
            TextView empty = new TextView(requireContext());
            empty.setText("Пока нет погашений");
            empty.setPadding(0, 24, 0, 24);
            empty.setTextColor(ThemeManager.onSurfaceVariant(requireContext()));
            container.addView(empty);
        } else {
            for (DebtRepayment repayment : repayments) {
                View row = LayoutInflater.from(requireContext())
                        .inflate(R.layout.item_debt_history_row, container, false);
                TextView date = row.findViewById(R.id.debtHistoryDate);
                TextView account = row.findViewById(R.id.debtHistoryAccount);
                TextView amount = row.findViewById(R.id.debtHistoryAmount);
                date.setText(dateFormat.format(new Date(repayment.getDate())));
                account.setText(repayment.getAccountName());
                amount.setText(FormatUtil.money(repayment.getAmount()));
                amount.setTextColor(ContextCompat.getColor(requireContext(),
                        debt.isIOwe() ? R.color.fin_expense : R.color.fin_income));
                container.addView(row);
            }
        }
        new MaterialAlertDialogBuilder(requireContext())
                .setTitle("История погашений")
                .setView(view)
                .setPositiveButton("Закрыть", null)
                .show();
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
        if (!accounts.isEmpty()) {
            selectedId[0] = accounts.get(0).getId();
            input.setText(accounts.get(0).getName(), false);
        }
    }

    private void confirmDelete(@Nullable Debt debt) {
        if (debt == null) {
            return;
        }
        new MaterialAlertDialogBuilder(requireContext())
                .setTitle("Удалить долг?")
                .setMessage("Долг «" + debt.getPersonName() + "» и все его погашения будут удалены.")
                .setPositiveButton("Удалить", (dialog, which) -> new Thread(() -> {
                    try {
                        syncRepository.deleteDebt(debt.getId());
                        if (getActivity() != null) {
                            getActivity().runOnUiThread(() -> {
                                if (isAdded()) {
                                    refresh();
                                    Toast.makeText(requireContext(), "Долг удалён",
                                            Toast.LENGTH_SHORT).show();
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
                }, "debt-delete").start())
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
            return "Не удалось выполнить операцию";
        }
        if (message.contains("Debt repayment failed")) {
            return "Не удалось сохранить погашение: проверьте сумму и счёт";
        }
        if (message.contains("Unable to create debt")) {
            return "Не удалось создать долг";
        }
        return message;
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
