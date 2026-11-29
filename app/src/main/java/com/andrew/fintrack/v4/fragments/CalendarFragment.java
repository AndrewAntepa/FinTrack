package com.andrew.fintrack.v4.fragments;

import android.database.Cursor;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;
import androidx.recyclerview.widget.GridLayoutManager;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.andrew.fintrack.v4.util.FormatUtil;
import com.andrew.fintrack.DB;
import com.andrew.fintrack.R;
import com.andrew.fintrack.v4.adapters.CalendarDaysAdapter;
import com.andrew.fintrack.v4.adapters.TransactionsAdapter;
import com.andrew.fintrack.v4.sheets.AddTransactionSheet;
import com.andrew.fintrack.v4.sheets.TransactionDetailsDialog;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Month calendar with per-day income/expense/transfer dots and a selected-day
 * summary. Reads existing DB APIs only; refreshes in onResume and after a new
 * operation is saved from the add sheet.
 */
public final class CalendarFragment extends Fragment {
    private DB db;
    private Calendar currentMonth;
    private int selectedDay;

    private TextView monthTitle;
    private TextView dayTitle;
    private TextView dayIncome;
    private TextView dayExpense;
    private TextView dayEmpty;
    private RecyclerView calendarGrid;
    private RecyclerView dayTransactions;

    private CalendarDaysAdapter calendarAdapter;
    private TransactionsAdapter dayAdapter;
    private final Map<Integer, Set<CalendarDaysAdapter.DotType>> monthDots = new HashMap<>();

    private final SimpleDateFormat monthFormat =
            new SimpleDateFormat("LLLL yyyy", Locale.getDefault());
    private final SimpleDateFormat dayFormat =
            new SimpleDateFormat("EEEE, d MMMM", Locale.getDefault());

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        return inflater.inflate(R.layout.fragment_calendar, container, false);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        monthTitle = view.findViewById(R.id.monthTitle);
        dayTitle = view.findViewById(R.id.dayTitle);
        dayIncome = view.findViewById(R.id.dayIncome);
        dayExpense = view.findViewById(R.id.dayExpense);
        dayEmpty = view.findViewById(R.id.dayEmpty);
        calendarGrid = view.findViewById(R.id.calendarGrid);
        dayTransactions = view.findViewById(R.id.dayTransactions);

        db = new DB(requireContext().getApplicationContext());
        currentMonth = Calendar.getInstance();
        currentMonth.set(Calendar.DAY_OF_MONTH, 1);
        currentMonth.set(Calendar.HOUR_OF_DAY, 12);
        currentMonth.set(Calendar.MINUTE, 0);
        currentMonth.set(Calendar.SECOND, 0);
        currentMonth.set(Calendar.MILLISECOND, 0);
        selectedDay = Calendar.getInstance().get(Calendar.DAY_OF_MONTH);

        calendarAdapter = new CalendarDaysAdapter(day -> {
            selectedDay = day;
            renderGrid();
            loadDayData();
        });
        calendarGrid.setLayoutManager(new GridLayoutManager(requireContext(), 7));
        calendarGrid.setAdapter(calendarAdapter);

        dayAdapter = new TransactionsAdapter(this::openTransactionDetails);
        dayTransactions.setLayoutManager(new LinearLayoutManager(requireContext()));
        dayTransactions.setAdapter(dayAdapter);

        view.findViewById(R.id.btnPrevMonth).setOnClickListener(v -> shiftMonth(-1));
        view.findViewById(R.id.btnNextMonth).setOnClickListener(v -> shiftMonth(1));

        getParentFragmentManager().setFragmentResultListener(
                AddTransactionSheet.RESULT_KEY, getViewLifecycleOwner(), (key, bundle) -> {
                    if (db != null) {
                        loadMonthData();
                    }
                });

        getParentFragmentManager().setFragmentResultListener(
                TransactionDetailsDialog.RESULT_KEY, getViewLifecycleOwner(), (key, bundle) -> {
                    if (db != null) {
                        loadMonthData();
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
        loadMonthData();
    }

    @Override
    public void onDestroyView() {
        calendarGrid.setAdapter(null);
        dayTransactions.setAdapter(null);
        if (db != null) {
            db.close();
            db = null;
        }
        monthTitle = null;
        dayTitle = null;
        dayIncome = null;
        dayExpense = null;
        dayEmpty = null;
        calendarGrid = null;
        dayTransactions = null;
        super.onDestroyView();
    }

    private void shiftMonth(int delta) {
        currentMonth.add(Calendar.MONTH, delta);
        Calendar today = Calendar.getInstance();
        if (sameMonth(currentMonth, today)) {
            int maxDay = currentMonth.getActualMaximum(Calendar.DAY_OF_MONTH);
            selectedDay = Math.min(today.get(Calendar.DAY_OF_MONTH), maxDay);
        } else {
            selectedDay = 1;
        }
        loadMonthData();
    }

    private void loadMonthData() {
        if (db == null || getView() == null) {
            return;
        }
        Calendar start = (Calendar) currentMonth.clone();
        start.set(Calendar.DAY_OF_MONTH, 1);
        start.set(Calendar.HOUR_OF_DAY, 0);
        start.set(Calendar.MINUTE, 0);
        start.set(Calendar.SECOND, 0);
        start.set(Calendar.MILLISECOND, 0);

        Calendar end = (Calendar) currentMonth.clone();
        end.set(Calendar.DAY_OF_MONTH, end.getActualMaximum(Calendar.DAY_OF_MONTH));
        end.set(Calendar.HOUR_OF_DAY, 23);
        end.set(Calendar.MINUTE, 59);
        end.set(Calendar.SECOND, 59);
        end.set(Calendar.MILLISECOND, 999);

        monthDots.clear();
        Cursor cursor = db.searchAndFilterTransactions(
                "", "all", "all", 0,
                start.getTimeInMillis(), end.getTimeInMillis(),
                null, null, "all");
        if (cursor != null) {
            try {
                Calendar day = Calendar.getInstance();
                while (cursor.moveToNext()) {
                    day.setTimeInMillis(cursor.getLong(5));
                    if (day.get(Calendar.YEAR) != currentMonth.get(Calendar.YEAR)
                            || day.get(Calendar.MONTH) != currentMonth.get(Calendar.MONTH)) {
                        continue;
                    }
                    int dayOfMonth = day.get(Calendar.DAY_OF_MONTH);
                    CalendarDaysAdapter.DotType dotType = dotType(cursor.getString(2));
                    if (dotType == null) {
                        continue;
                    }
                    Set<CalendarDaysAdapter.DotType> dots = monthDots.get(dayOfMonth);
                    if (dots == null) {
                        dots = EnumSet.noneOf(CalendarDaysAdapter.DotType.class);
                        monthDots.put(dayOfMonth, dots);
                    }
                    dots.add(dotType);
                }
            } finally {
                cursor.close();
            }
        }

        monthTitle.setText(capitalize(monthFormat.format(currentMonth.getTime())));
        renderGrid();
        loadDayData();
    }

    private void renderGrid() {
        Calendar first = (Calendar) currentMonth.clone();
        first.set(Calendar.DAY_OF_MONTH, 1);
        int offset = (first.get(Calendar.DAY_OF_WEEK) + 5) % 7;
        int daysInMonth = first.getActualMaximum(Calendar.DAY_OF_MONTH);
        Calendar today = Calendar.getInstance();

        List<CalendarDaysAdapter.DayCell> cells = new ArrayList<>(42);
        for (int index = 0; index < 42; index++) {
            int dayOfMonth = index - offset + 1;
            if (dayOfMonth < 1 || dayOfMonth > daysInMonth) {
                cells.add(new CalendarDaysAdapter.DayCell(
                        0, false, false, EnumSet.noneOf(CalendarDaysAdapter.DotType.class)));
                continue;
            }
            first.set(Calendar.DAY_OF_MONTH, dayOfMonth);
            boolean isToday = sameDay(first, today);
            Set<CalendarDaysAdapter.DotType> dots = monthDots.get(dayOfMonth);
            cells.add(new CalendarDaysAdapter.DayCell(
                    dayOfMonth,
                    isToday,
                    dayOfMonth == selectedDay,
                    dots == null ? EnumSet.noneOf(CalendarDaysAdapter.DotType.class) : dots));
        }
        calendarAdapter.submit(cells);
    }

    private void loadDayData() {
        if (db == null || getView() == null) {
            return;
        }
        Calendar day = (Calendar) currentMonth.clone();
        day.set(Calendar.DAY_OF_MONTH, selectedDay);
        Calendar start = (Calendar) day.clone();
        start.set(Calendar.HOUR_OF_DAY, 0);
        start.set(Calendar.MINUTE, 0);
        start.set(Calendar.SECOND, 0);
        start.set(Calendar.MILLISECOND, 0);
        Calendar end = (Calendar) day.clone();
        end.set(Calendar.HOUR_OF_DAY, 23);
        end.set(Calendar.MINUTE, 59);
        end.set(Calendar.SECOND, 59);
        end.set(Calendar.MILLISECOND, 999);

        String title = capitalize(dayFormat.format(day.getTime()));
        if (day.get(Calendar.YEAR) != Calendar.getInstance().get(Calendar.YEAR)) {
            title += " " + day.get(Calendar.YEAR);
        }
        dayTitle.setText(title);

        double income = 0;
        double expense = 0;
        List<TransactionsAdapter.Row> rows = new ArrayList<>();
        Cursor cursor = db.getTransactionsForDay(start.getTimeInMillis(), end.getTimeInMillis());
        if (cursor != null) {
            try {
                while (cursor.moveToNext()) {
                    String type = cursor.getString(2);
                    double amount = cursor.getDouble(1);
                    if ("income".equals(type)) {
                        income += amount;
                    } else if ("expense".equals(type) || "credit_payment".equals(type)) {
                        expense += amount;
                    }
                    rows.add(TransactionsAdapter.Row.fromCursor(cursor));
                }
            } finally {
                cursor.close();
            }
        }

        dayIncome.setText("+ " + FormatUtil.money(income));
        dayExpense.setText("− " + FormatUtil.money(expense));
        dayAdapter.submit(rows);
        dayEmpty.setVisibility(rows.isEmpty() ? View.VISIBLE : View.GONE);
    }

    private CalendarDaysAdapter.DotType dotType(String type) {
        if ("income".equals(type)) {
            return CalendarDaysAdapter.DotType.INCOME;
        }
        if ("expense".equals(type) || "credit_payment".equals(type)) {
            return CalendarDaysAdapter.DotType.EXPENSE;
        }
        if ("transfer".equals(type) || "goal_deposit".equals(type)
                || "goal_withdraw".equals(type)) {
            return CalendarDaysAdapter.DotType.TRANSFER;
        }
        return null;
    }

    private boolean sameMonth(Calendar first, Calendar second) {
        return first.get(Calendar.YEAR) == second.get(Calendar.YEAR)
                && first.get(Calendar.MONTH) == second.get(Calendar.MONTH);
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
