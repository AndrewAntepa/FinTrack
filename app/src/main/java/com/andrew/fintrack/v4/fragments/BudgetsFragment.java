package com.andrew.fintrack.v4.fragments;

import android.content.res.ColorStateList;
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
import com.andrew.fintrack.Budget;
import com.andrew.fintrack.DB;
import com.andrew.fintrack.R;
import com.andrew.fintrack.sync.SyncRepository;
import com.andrew.fintrack.v4.adapters.BudgetsAdapter;
import com.andrew.fintrack.v4.theme.ThemeManager;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.textfield.MaterialAutoCompleteTextView;
import com.google.android.material.textfield.TextInputEditText;
import com.google.android.material.textfield.TextInputLayout;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Planning → Budgets: monthly summary, budget cards and CRUD dialog. */
public final class BudgetsFragment extends Fragment {
    private DB db;
    private SyncRepository syncRepository;
    private BudgetsAdapter adapter;
    private RecyclerView recycler;
    private TextView summarySpent;
    private TextView summarySubtitle;
    private TextView emptyView;
    private ProgressBar summaryProgress;
    private final List<Account> accounts = new ArrayList<>();

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        return inflater.inflate(R.layout.fragment_budgets, container, false);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        summarySpent = view.findViewById(R.id.budgetsSummarySpent);
        summarySubtitle = view.findViewById(R.id.budgetsSummarySubtitle);
        summaryProgress = view.findViewById(R.id.budgetsSummaryProgress);
        emptyView = view.findViewById(R.id.budgetsEmpty);
        recycler = view.findViewById(R.id.budgetsRecycler);

        db = new DB(requireContext().getApplicationContext());
        syncRepository = SyncRepository.getInstance(requireContext());
        accounts.clear();
        accounts.addAll(db.getAllAccounts());

        adapter = new BudgetsAdapter(this::showBudgetForm);
        recycler.setLayoutManager(new LinearLayoutManager(requireContext()));
        recycler.setAdapter(adapter);
        view.findViewById(R.id.newBudgetButton).setOnClickListener(v -> showBudgetForm(null));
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
        summarySpent = null;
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
        List<Budget> budgets = db.getAllBudgets();
        List<BudgetsAdapter.Item> items = new ArrayList<>();
        double totalLimit = 0;
        double totalSpent = 0;
        int enabledCount = 0;
        for (Budget budget : budgets) {
            double spent = db.getMonthSpentForBudget(budget.getCategory(), budget.getAccountId());
            items.add(new BudgetsAdapter.Item(budget, spent));
            if (budget.isEnabled()) {
                enabledCount++;
                totalLimit += budget.getLimitAmount();
                totalSpent += spent;
            }
        }
        adapter.submit(items);

        int percent = totalLimit > 0
                ? (int) Math.round(totalSpent / totalLimit * 100) : 0;
        summarySpent.setText(FormatUtil.money(totalSpent));
        summarySubtitle.setText("из " + FormatUtil.money(totalLimit)
                + " · осталось " + FormatUtil.money(Math.max(0, totalLimit - totalSpent))
                + " · " + enabledCount + " кат.");
        summaryProgress.setProgress(Math.max(0, Math.min(100, percent)));
        int color = percent >= 100
                ? ThemeManager.error(requireContext())
                : percent >= 80
                ? ThemeManager.tertiary(requireContext())
                : ThemeManager.primary(requireContext());
        summaryProgress.setProgressTintList(ColorStateList.valueOf(color));
        emptyView.setVisibility(budgets.isEmpty() ? View.VISIBLE : View.GONE);
    }

    private void showBudgetForm(@Nullable Budget existing) {
        View view = LayoutInflater.from(requireContext())
                .inflate(R.layout.dialog_budget_form, null, false);
        MaterialAutoCompleteTextView categoryInput = view.findViewById(R.id.budgetCategoryInput);
        TextInputLayout categoryLayout = view.findViewById(R.id.budgetCategoryLayout);
        TextInputEditText limitInput = view.findViewById(R.id.budgetLimitInput);
        TextInputLayout limitLayout = view.findViewById(R.id.budgetLimitLayout);
        MaterialAutoCompleteTextView accountInput = view.findViewById(R.id.budgetAccountInput);
        TextInputEditText thresholdInput = view.findViewById(R.id.budgetThresholdInput);
        TextInputLayout thresholdLayout = view.findViewById(R.id.budgetThresholdLayout);
        MaterialButton saveButton = view.findViewById(R.id.budgetSaveButton);
        MaterialButton deleteButton = view.findViewById(R.id.budgetDeleteButton);

        setupCategoryDropdown(categoryInput,
                existing == null ? DB.EXPENSES[0] : existing.getCategory());

        final long[] selectedAccountId = {existing == null ? 0 : existing.getAccountId()};
        setupAccountDropdown(accountInput, selectedAccountId);
        if (existing != null) {
            limitInput.setText(String.format(Locale.US, "%.2f", existing.getLimitAmount()));
            thresholdInput.setText(String.valueOf(existing.getAlertThreshold()));
            deleteButton.setVisibility(View.VISIBLE);
        } else {
            thresholdInput.setText("80");
            deleteButton.setVisibility(View.GONE);
        }

        AlertDialog dialog = new MaterialAlertDialogBuilder(requireContext())
                .setTitle(existing == null ? "Новый бюджет" : "Редактировать бюджет")
                .setView(view)
                .create();

        saveButton.setOnClickListener(v -> {
            categoryLayout.setError(null);
            limitLayout.setError(null);
            thresholdLayout.setError(null);
            String category = textOf(categoryInput);
            double limit = parse(textOf(limitInput));
            int threshold = parseThreshold(textOf(thresholdInput));
            if (category.isEmpty()) {
                categoryLayout.setError("Выберите категорию");
                return;
            }
            if (limit <= 0) {
                limitLayout.setError("Введите лимит больше нуля");
                return;
            }
            if (threshold < 1 || threshold > 100) {
                thresholdLayout.setError("Порог должен быть от 1 до 100");
                return;
            }
            long accountId = selectedAccountId[0];
            boolean enabled = existing == null || existing.isEnabled();
            saveButton.setEnabled(false);
            new Thread(() -> {
                try {
                    if (existing != null) {
                        syncRepository.updateBudget(existing.getId(), category, limit,
                                accountId, enabled, threshold);
                    } else {
                        syncRepository.createBudget(category, limit, accountId, true, threshold);
                    }
                    showSuccess(dialog, saveButton, existing == null
                            ? "Бюджет создан" : "Бюджет обновлён");
                } catch (Exception error) {
                    showFailure(saveButton, error);
                }
            }, "budget-save").start();
        });

        deleteButton.setOnClickListener(v -> {
            dialog.dismiss();
            confirmDeleteBudget(existing);
        });

        dialog.show();
    }

    private void setupAccountDropdown(MaterialAutoCompleteTextView input, long[] selectedId) {
        input.setOnClickListener(v -> {
            List<String> names = new ArrayList<>();
            names.add("Все счета");
            for (Account account : accounts) {
                names.add(account.getName());
            }
            new MaterialAlertDialogBuilder(requireContext())
                    .setTitle("Счёт")
                    .setItems(names.toArray(new String[0]), (dialog, which) -> {
                        if (which == 0) {
                            selectedId[0] = 0;
                            input.setText("Все счета", false);
                        } else if (which - 1 < accounts.size()) {
                            Account account = accounts.get(which - 1);
                            selectedId[0] = account.getId();
                            input.setText(account.getName(), false);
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
        selectedId[0] = 0;
        input.setText("Все счета", false);
    }

    private void setupCategoryDropdown(MaterialAutoCompleteTextView input, String selected) {
        input.setText(selected, false);
        input.setOnClickListener(v -> new MaterialAlertDialogBuilder(requireContext())
                .setTitle("Категория")
                .setItems(DB.EXPENSES, (dialog, which) ->
                        input.setText(DB.EXPENSES[which], false))
                .show());
    }

    private void confirmDeleteBudget(@Nullable Budget budget) {
        if (budget == null) {
            return;
        }
        new MaterialAlertDialogBuilder(requireContext())
                .setTitle("Удалить бюджет?")
                .setMessage("Бюджет «" + budget.getCategory() + "» будет удалён.")
                .setPositiveButton("Удалить", (dialog, which) -> new Thread(() -> {
                    try {
                        syncRepository.deleteBudget(budget.getId());
                        if (getActivity() != null) {
                            getActivity().runOnUiThread(() -> {
                                if (isAdded()) {
                                    refresh();
                                    Toast.makeText(requireContext(),
                                            "Бюджет удалён", Toast.LENGTH_SHORT).show();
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
                }, "budget-delete").start())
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
            return "Не удалось сохранить бюджет";
        }
        if (message.contains("Unable to create budget")) {
            return "Не удалось создать бюджет";
        }
        return message;
    }

    private int parseThreshold(String value) {
        try {
            return Integer.parseInt(value.trim());
        } catch (NumberFormatException ignored) {
            return 0;
        }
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
