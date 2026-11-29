package com.andrew.fintrack.v4.fragments;

import android.database.Cursor;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.andrew.fintrack.Account;
import com.andrew.fintrack.DB;
import com.andrew.fintrack.R;
import com.andrew.fintrack.v4.adapters.TransactionsAdapter;
import com.andrew.fintrack.v4.sheets.AddTransactionSheet;
import com.andrew.fintrack.v4.sheets.TransactionDetailsDialog;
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

/**
 * Full transaction journal with search, type chips, account filter and
 * date-grouped rows. Uses existing DB.searchAndFilterTransactions only.
 */
public final class TransactionsFragment extends Fragment {
    private DB db;
    private TextInputEditText searchInput;
    private ChipGroup typeChips;
    private TextInputLayout accountFilterLayout;
    private MaterialAutoCompleteTextView accountFilter;
    private TextView resultCount;
    private TextView emptyView;
    private RecyclerView recycler;

    private TransactionsAdapter adapter;
    private final List<Account> accounts = new ArrayList<>();
    private String currentType = "all";
    private long accountId;

    private final SimpleDateFormat dayFormat =
            new SimpleDateFormat("d MMMM", Locale.getDefault());
    private final SimpleDateFormat yearFormat =
            new SimpleDateFormat("d MMMM yyyy", Locale.getDefault());

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        return inflater.inflate(R.layout.fragment_transactions, container, false);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        searchInput = view.findViewById(R.id.searchInput);
        typeChips = view.findViewById(R.id.typeChips);
        accountFilterLayout = view.findViewById(R.id.accountFilterLayout);
        accountFilter = view.findViewById(R.id.accountFilter);
        resultCount = view.findViewById(R.id.resultCount);
        emptyView = view.findViewById(R.id.transactionsEmpty);
        recycler = view.findViewById(R.id.transactionsRecycler);

        db = new DB(requireContext().getApplicationContext());
        adapter = new TransactionsAdapter(this::openTransactionDetails);
        recycler.setLayoutManager(new LinearLayoutManager(requireContext()));
        recycler.setAdapter(adapter);

        loadAccounts();

        searchInput.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
                performQuery();
            }

            @Override
            public void afterTextChanged(Editable s) {
            }
        });

        typeChips.setOnCheckedStateChangeListener((group, checkedIds) -> {
            if (checkedIds.isEmpty()) {
                return;
            }
            int checked = checkedIds.get(0);
            if (checked == R.id.filterExpense) {
                currentType = "expense";
            } else if (checked == R.id.filterIncome) {
                currentType = "income";
            } else if (checked == R.id.filterTransfer) {
                currentType = "transfer";
            } else {
                currentType = "all";
            }
            performQuery();
        });

        accountFilter.setOnClickListener(v -> showAccountPicker());
        accountFilterLayout.setEndIconOnClickListener(v -> showAccountPicker());

        getParentFragmentManager().setFragmentResultListener(
                AddTransactionSheet.RESULT_KEY, getViewLifecycleOwner(), (key, bundle) -> {
                    if (db != null) {
                        performQuery();
                    }
                });

        getParentFragmentManager().setFragmentResultListener(
                TransactionDetailsDialog.RESULT_KEY, getViewLifecycleOwner(), (key, bundle) -> {
                    if (db != null) {
                        performQuery();
                    }
                });
    }

    private void openTransactionDetails(long transactionId) {
        if (getParentFragmentManager().findFragmentByTag(TransactionDetailsDialog.TAG) != null) {
            return;
        }
        TransactionDetailsDialog.newInstance(transactionId)
                .show(getParentFragmentManager(), TransactionDetailsDialog.TAG);
    }

    @Override
    public void onResume() {
        super.onResume();
        if (db == null || getView() == null) {
            return;
        }
        performQuery();
    }

    @Override
    public void onDestroyView() {
        recycler.setAdapter(null);
        if (db != null) {
            db.close();
            db = null;
        }
        searchInput = null;
        typeChips = null;
        accountFilterLayout = null;
        accountFilter = null;
        resultCount = null;
        emptyView = null;
        recycler = null;
        super.onDestroyView();
    }

    private void loadAccounts() {
        accounts.clear();
        accounts.addAll(db.getAllAccounts());
        accountId = 0;
        accountFilter.setText("Все счета", false);
    }

    private void showAccountPicker() {
        if (accounts.isEmpty()) {
            return;
        }
        List<String> labels = new ArrayList<>();
        labels.add("Все счета");
        for (Account account : accounts) {
            labels.add(account.getName());
        }
        new MaterialAlertDialogBuilder(requireContext())
                .setTitle("Счёт")
                .setItems(labels.toArray(new String[0]), (dialog, which) -> {
                    if (which == 0) {
                        accountId = 0;
                        accountFilter.setText("Все счета", false);
                    } else {
                        Account account = accounts.get(which - 1);
                        accountId = account.getId();
                        accountFilter.setText(account.getName(), false);
                    }
                    performQuery();
                })
                .show();
    }

    private void performQuery() {
        if (db == null || getView() == null || adapter == null) {
            return;
        }
        String query = searchInput.getText() == null
                ? "" : searchInput.getText().toString().trim();
        Cursor cursor = db.searchAndFilterTransactions(
                query, currentType, "all", accountId,
                0, 0, null, null, "all");

        List<TransactionsAdapter.Row> rows = new ArrayList<>();
        String lastGroup = null;
        int count = 0;
        if (cursor != null) {
            try {
                while (cursor.moveToNext()) {
                    long date = cursor.getLong(5);
                    String group = groupTitle(date);
                    if (!group.equals(lastGroup)) {
                        rows.add(TransactionsAdapter.Row.header(group));
                        lastGroup = group;
                    }
                    rows.add(TransactionsAdapter.Row.fromCursor(cursor));
                    count++;
                }
            } finally {
                cursor.close();
            }
        }

        adapter.submit(rows);
        resultCount.setText("Найдено: " + count);
        emptyView.setVisibility(count == 0 ? View.VISIBLE : View.GONE);
        recycler.scrollToPosition(0);
    }

    private String groupTitle(long timestamp) {
        Calendar date = Calendar.getInstance();
        date.setTimeInMillis(timestamp);
        Calendar today = Calendar.getInstance();
        if (sameDay(date, today)) {
            return "Сегодня";
        }
        Calendar yesterday = (Calendar) today.clone();
        yesterday.add(Calendar.DAY_OF_MONTH, -1);
        if (sameDay(date, yesterday)) {
            return "Вчера";
        }
        String value = date.get(Calendar.YEAR) == today.get(Calendar.YEAR)
                ? dayFormat.format(new Date(timestamp))
                : yearFormat.format(new Date(timestamp));
        return capitalize(value);
    }

    private boolean sameDay(Calendar first, Calendar second) {
        return first.get(Calendar.YEAR) == second.get(Calendar.YEAR)
                && first.get(Calendar.DAY_OF_YEAR) == second.get(Calendar.DAY_OF_YEAR);
    }

    private String capitalize(String value) {
        if (value == null || value.isEmpty()) {
            return "";
        }
        return Character.toUpperCase(value.charAt(0)) + value.substring(1);
    }
}
