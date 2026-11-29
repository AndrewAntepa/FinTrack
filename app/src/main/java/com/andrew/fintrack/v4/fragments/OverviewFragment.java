package com.andrew.fintrack.v4.fragments;

import android.content.Context;
import android.database.Cursor;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ProgressBar;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;
import androidx.fragment.app.Fragment;
import androidx.recyclerview.widget.GridLayoutManager;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.andrew.fintrack.v4.util.FormatUtil;
import com.andrew.fintrack.Account;
import com.andrew.fintrack.AnalyticsSummary;
import com.andrew.fintrack.Budget;
import com.andrew.fintrack.DB;
import com.andrew.fintrack.R;
import com.andrew.fintrack.v4.adapters.AccountsAdapter;
import com.andrew.fintrack.v4.adapters.RecentTransactionsAdapter;
import com.andrew.fintrack.v4.sheets.AddTransactionSheet;
import com.andrew.fintrack.v4.sheets.TransactionDetailsDialog;
import com.andrew.fintrack.v4.theme.ThemeManager;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.List;
import java.util.Locale;

/**
 * Real overview for the Olive 4.0 shell. It only reads existing {@link DB}
 * APIs (no schema or business-logic changes) and refreshes in onResume so the
 * data follows local edits and sync pulls.
 */
public final class OverviewFragment extends Fragment {
    private static final int RECENT_LIMIT = 10;

    private DB db;
    private TextView heroBalance;
    private TextView heroSubtitle;
    private TextView kpiIncome;
    private TextView kpiExpense;
    private TextView kpiNet;
    private TextView forecastAmount;
    private TextView forecastHint;
    private TextView budgetSummary;
    private ProgressBar budgetProgress;
    private RecyclerView accountsRecycler;
    private TextView accountsEmpty;
    private RecyclerView recentRecycler;
    private TextView recentEmpty;

    private AccountsAdapter accountsAdapter;
    private RecentTransactionsAdapter recentAdapter;

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        return inflater.inflate(R.layout.fragment_overview, container, false);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        heroBalance = view.findViewById(R.id.heroBalance);
        heroSubtitle = view.findViewById(R.id.heroSubtitle);
        kpiIncome = view.findViewById(R.id.kpiIncome);
        kpiExpense = view.findViewById(R.id.kpiExpense);
        kpiNet = view.findViewById(R.id.kpiNet);
        forecastAmount = view.findViewById(R.id.forecastAmount);
        forecastHint = view.findViewById(R.id.forecastHint);
        budgetSummary = view.findViewById(R.id.budgetSummary);
        budgetProgress = view.findViewById(R.id.budgetProgress);
        accountsRecycler = view.findViewById(R.id.accountsRecycler);
        accountsEmpty = view.findViewById(R.id.accountsEmpty);
        recentRecycler = view.findViewById(R.id.recentRecycler);
        recentEmpty = view.findViewById(R.id.recentEmpty);

        accountsAdapter = new AccountsAdapter();
        accountsRecycler.setLayoutManager(new GridLayoutManager(requireContext(), 2));
        accountsRecycler.setAdapter(accountsAdapter);

        recentAdapter = new RecentTransactionsAdapter(this::openTransactionDetails);
        recentRecycler.setLayoutManager(new LinearLayoutManager(requireContext()));
        recentRecycler.setAdapter(recentAdapter);

        // The add-operation sheet notifies via FragmentResult; the activity
        // stays resumed while a bottom sheet is open, so onResume alone would
        // not refresh the overview.
        getParentFragmentManager().setFragmentResultListener(
                AddTransactionSheet.RESULT_KEY, getViewLifecycleOwner(), (key, bundle) -> {
                    if (getView() != null) {
                        refresh();
                    }
                });

        getParentFragmentManager().setFragmentResultListener(
                TransactionDetailsDialog.RESULT_KEY, getViewLifecycleOwner(), (key, bundle) -> {
                    if (getView() != null) {
                        refresh();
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
        if (getView() == null) {
            return;
        }
        if (db == null) {
            Context context = requireContext().getApplicationContext();
            db = new DB(context);
        }
        refresh();
    }

    @Override
    public void onDestroyView() {
        accountsRecycler.setAdapter(null);
        recentRecycler.setAdapter(null);
        if (db != null) {
            db.close();
            db = null;
        }
        heroBalance = null;
        heroSubtitle = null;
        kpiIncome = null;
        kpiExpense = null;
        kpiNet = null;
        forecastAmount = null;
        forecastHint = null;
        budgetSummary = null;
        budgetProgress = null;
        accountsRecycler = null;
        accountsEmpty = null;
        recentRecycler = null;
        recentEmpty = null;
        super.onDestroyView();
    }

    private void refresh() {
        if (db == null || getView() == null) {
            return;
        }

        Calendar monthStart = Calendar.getInstance();
        monthStart.set(Calendar.DAY_OF_MONTH, 1);
        monthStart.set(Calendar.HOUR_OF_DAY, 0);
        monthStart.set(Calendar.MINUTE, 0);
        monthStart.set(Calendar.SECOND, 0);
        monthStart.set(Calendar.MILLISECOND, 0);
        long startMs = monthStart.getTimeInMillis();
        long nowMs = System.currentTimeMillis();

        AnalyticsSummary summary = db.getAnalyticsSummary(startMs, nowMs, 0);

        double netWorth = db.getTotalNetWorth();
        double freeMoney = db.getFreelyAvailableMoney();
        double reserved = db.getTotalReservedGoalMoney();
        heroBalance.setText(FormatUtil.money(netWorth));
        heroSubtitle.setText("Свободно " + FormatUtil.money(freeMoney)
                + " · резерв целей " + FormatUtil.money(reserved));

        kpiIncome.setText(FormatUtil.money(summary.getTotalIncome()));
        kpiExpense.setText(FormatUtil.money(summary.getTotalExpense()));
        kpiNet.setText(FormatUtil.money(summary.getNetResult()));
        kpiNet.setTextColor(ContextCompat.getColor(requireContext(),
                summary.getNetResult() >= 0 ? R.color.fin_income : R.color.fin_expense));

        bindForecast(netWorth, summary);
        bindBudgets();

        List<Account> accounts = db.getAllAccounts();
        accountsAdapter.submitList(accounts);
        boolean hasAccounts = !accounts.isEmpty();
        accountsRecycler.setVisibility(hasAccounts ? View.VISIBLE : View.GONE);
        accountsEmpty.setVisibility(hasAccounts ? View.GONE : View.VISIBLE);

        List<RecentTransactionsAdapter.Item> recent = loadRecent();
        recentAdapter.submitList(recent);
        boolean hasRecent = !recent.isEmpty();
        recentRecycler.setVisibility(hasRecent ? View.VISIBLE : View.GONE);
        recentEmpty.setVisibility(hasRecent ? View.GONE : View.VISIBLE);
    }

    private void bindForecast(double netWorth, AnalyticsSummary summary) {
        Calendar today = Calendar.getInstance();
        int daysInMonth = today.getActualMaximum(Calendar.DAY_OF_MONTH);
        int remainingDays = Math.max(1, daysInMonth - today.get(Calendar.DAY_OF_MONTH) + 1);
        double avgDaily = summary.getAvgDailySpending();
        boolean hasData = netWorth != 0
                || summary.getTotalIncome() > 0
                || summary.getTotalExpense() > 0;

        if (!hasData) {
            forecastAmount.setText("-");
            forecastHint.setText("Недостаточно данных");
            forecastAmount.setTextColor(ThemeManager.onSurface(requireContext()));
            return;
        }

        double forecast = netWorth - avgDaily * remainingDays;
        forecastAmount.setText(FormatUtil.money(forecast));
        forecastAmount.setTextColor(forecast >= 0
                ? ThemeManager.onSurface(requireContext())
                : ContextCompat.getColor(requireContext(), R.color.fin_expense));

        if (avgDaily > 0) {
            forecastHint.setText(String.format(Locale.getDefault(),
                    "≈ %s в день · %d дн. до конца месяца",
                    FormatUtil.money(avgDaily), remainingDays));
        } else {
            forecastHint.setText("Расходов в этом месяце пока нет");
        }
    }

    private void bindBudgets() {
        List<Budget> budgets = db.getAllBudgets();
        double totalLimit = 0;
        double totalSpent = 0;
        int enabled = 0;
        for (Budget budget : budgets) {
            if (!budget.isEnabled()) {
                continue;
            }
            enabled++;
            totalLimit += budget.getLimitAmount();
            totalSpent += db.getMonthSpentForBudget(budget.getCategory(), budget.getAccountId());
        }

        if (enabled == 0 || totalLimit <= 0) {
            budgetSummary.setText("Бюджеты не заданы");
            budgetProgress.setProgress(0);
            return;
        }

        int percent = (int) Math.round(Math.min(1.0, totalSpent / totalLimit) * 100);
        budgetSummary.setText("Потрачено " + FormatUtil.money(totalSpent)
                + " из " + FormatUtil.money(totalLimit) + " · " + percent + "%");
        budgetProgress.setProgress(percent);
        double ratio = totalSpent / totalLimit;
        int color = ratio >= 1.0
                ? ThemeManager.error(requireContext())
                : ratio >= 0.8
                ? ThemeManager.tertiary(requireContext())
                : ThemeManager.primary(requireContext());
        budgetProgress.setProgressTintList(
                android.content.res.ColorStateList.valueOf(color));
    }

    private List<RecentTransactionsAdapter.Item> loadRecent() {
        List<RecentTransactionsAdapter.Item> items = new ArrayList<>();
        Cursor cursor = db.recent();
        if (cursor == null) {
            return items;
        }
        try {
            while (cursor.moveToNext() && items.size() < RECENT_LIMIT) {
                items.add(new RecentTransactionsAdapter.Item(
                        cursor.getLong(0),
                        cursor.getDouble(1),
                        cursor.getString(2),
                        cursor.getString(3),
                        cursor.getString(4),
                        cursor.getLong(5),
                        cursor.getString(7),
                        cursor.getString(12)
                ));
            }
        } finally {
            cursor.close();
        }
        return items;
    }
}
