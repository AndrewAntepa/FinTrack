package com.andrew.fintrack.v4.fragments;

import android.database.Cursor;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;
import androidx.fragment.app.Fragment;

import com.andrew.fintrack.v4.util.FormatUtil;
import com.andrew.fintrack.AnalyticsSummary;
import com.andrew.fintrack.DB;
import com.andrew.fintrack.R;
import com.andrew.fintrack.v4.sheets.AddTransactionSheet;
import com.andrew.fintrack.v4.views.MonthlyBarChartView;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/** Analytics → Summary: current-month KPIs, 6-month chart and leaders. */
public final class SummaryFragment extends Fragment {
    private DB db;
    private TextView income;
    private TextView expense;
    private TextView net;
    private TextView dailyAverage;
    private TextView largestCategoryName;
    private TextView largestCategoryMeta;
    private TextView largestOperationAmount;
    private TextView largestOperationCategory;
    private TextView largestOperationDate;
    private MonthlyBarChartView chart;

    private final SimpleDateFormat monthFormat =
            new SimpleDateFormat("LLL", Locale.getDefault());

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        return inflater.inflate(R.layout.fragment_summary, container, false);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        income = view.findViewById(R.id.summaryIncome);
        expense = view.findViewById(R.id.summaryExpense);
        net = view.findViewById(R.id.summaryNet);
        dailyAverage = view.findViewById(R.id.summaryDailyAverage);
        largestCategoryName = view.findViewById(R.id.summaryLargestCategoryName);
        largestCategoryMeta = view.findViewById(R.id.summaryLargestCategoryMeta);
        largestOperationAmount = view.findViewById(R.id.summaryLargestOperationAmount);
        largestOperationCategory = view.findViewById(R.id.summaryLargestOperationCategory);
        largestOperationDate = view.findViewById(R.id.summaryLargestOperationDate);
        chart = view.findViewById(R.id.monthlyChart);

        db = new DB(requireContext().getApplicationContext());
        getParentFragmentManager().setFragmentResultListener(
                AddTransactionSheet.RESULT_KEY, getViewLifecycleOwner(), (key, bundle) -> {
                    if (db != null) {
                        refresh();
                    }
                });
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
        if (db != null) {
            db.close();
            db = null;
        }
        income = null;
        expense = null;
        net = null;
        dailyAverage = null;
        largestCategoryName = null;
        largestCategoryMeta = null;
        largestOperationAmount = null;
        largestOperationCategory = null;
        largestOperationDate = null;
        chart = null;
        super.onDestroyView();
    }

    private void refresh() {
        if (db == null || getView() == null) {
            return;
        }
        long now = System.currentTimeMillis();
        long start = monthStart(Calendar.getInstance()).getTimeInMillis();
        AnalyticsSummary summary = db.getAnalyticsSummary(start, now, 0);

        income.setText(FormatUtil.money(summary.getTotalIncome()));
        expense.setText(FormatUtil.money(summary.getTotalExpense()));
        net.setText(FormatUtil.money(summary.getNetResult()));
        net.setTextColor(ContextCompat.getColor(requireContext(),
                summary.getNetResult() >= 0 ? R.color.fin_income : R.color.fin_expense));
        dailyAverage.setText(FormatUtil.money(summary.getAvgDailySpending()));

        if (summary.getLargestCategoryAmount() > 0) {
            largestCategoryName.setText(summary.getLargestCategoryName());
            int percent = summary.getTotalExpense() > 0
                    ? (int) Math.round(summary.getLargestCategoryAmount()
                    / summary.getTotalExpense() * 100) : 0;
            largestCategoryMeta.setText(FormatUtil.money(summary.getLargestCategoryAmount())
                    + " · " + percent + "% от расходов");
        } else {
            largestCategoryName.setText("—");
            largestCategoryMeta.setText("Нет расходов за месяц");
        }

        bindLargestOperation(start, now);
        chart.setData(loadMonthlyBars(now));
    }

    private void bindLargestOperation(long start, long end) {
        double max = 0;
        String category = "";
        long date = 0;
        Cursor cursor = db.searchAndFilterTransactions(
                "", "all", "all", 0, start, end, null, null, "all");
        if (cursor != null) {
            try {
                while (cursor.moveToNext()) {
                    String type = cursor.getString(2);
                    if (!"expense".equals(type) && !"credit_payment".equals(type)) {
                        continue;
                    }
                    double amount = cursor.getDouble(1);
                    if (amount > max) {
                        max = amount;
                        category = cursor.getString(3);
                        date = cursor.getLong(5);
                    }
                }
            } finally {
                cursor.close();
            }
        }
        if (max > 0) {
            largestOperationAmount.setText(FormatUtil.money(max));
            largestOperationCategory.setText(category);
            largestOperationDate.setText(DB.date(date));
        } else {
            largestOperationAmount.setText("—");
            largestOperationCategory.setText("Нет данных");
            largestOperationDate.setText("");
        }
    }

    private List<MonthlyBarChartView.MonthBar> loadMonthlyBars(long now) {
        List<MonthlyBarChartView.MonthBar> bars = new ArrayList<>();
        for (int offset = 5; offset >= 0; offset--) {
            Calendar month = Calendar.getInstance();
            month.set(Calendar.DAY_OF_MONTH, 1);
            month.set(Calendar.HOUR_OF_DAY, 0);
            month.set(Calendar.MINUTE, 0);
            month.set(Calendar.SECOND, 0);
            month.set(Calendar.MILLISECOND, 0);
            month.add(Calendar.MONTH, -offset);
            long start = month.getTimeInMillis();

            Calendar endCalendar = (Calendar) month.clone();
            endCalendar.set(Calendar.DAY_OF_MONTH,
                    endCalendar.getActualMaximum(Calendar.DAY_OF_MONTH));
            endCalendar.set(Calendar.HOUR_OF_DAY, 23);
            endCalendar.set(Calendar.MINUTE, 59);
            endCalendar.set(Calendar.SECOND, 59);
            endCalendar.set(Calendar.MILLISECOND, 999);
            long end = offset == 0 ? now : endCalendar.getTimeInMillis();

            AnalyticsSummary summary = db.getAnalyticsSummary(start, end, 0);
            String label = monthFormat.format(new Date(start));
            label = capitalize(label);
            bars.add(new MonthlyBarChartView.MonthBar(
                    label, summary.getTotalIncome(), summary.getTotalExpense()));
        }
        return bars;
    }

    private Calendar monthStart(Calendar source) {
        Calendar month = (Calendar) source.clone();
        month.set(Calendar.DAY_OF_MONTH, 1);
        month.set(Calendar.HOUR_OF_DAY, 0);
        month.set(Calendar.MINUTE, 0);
        month.set(Calendar.SECOND, 0);
        month.set(Calendar.MILLISECOND, 0);
        return month;
    }

    private String capitalize(String value) {
        if (value == null || value.isEmpty()) {
            return "";
        }
        return Character.toUpperCase(value.charAt(0)) + value.substring(1);
    }
}
