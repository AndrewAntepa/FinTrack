package com.andrew.fintrack.v4.fragments;

import android.database.Cursor;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.andrew.fintrack.DB;
import com.andrew.fintrack.R;
import com.andrew.fintrack.v4.adapters.CategoriesAdapter;
import com.andrew.fintrack.v4.adapters.TransactionsAdapter;
import com.andrew.fintrack.v4.sheets.AddTransactionSheet;
import com.andrew.fintrack.v4.views.CategoryPieChartView;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Analytics → Categories: donut chart, category list and drill-down. */
public final class CategoriesFragment extends Fragment {
    private DB db;
    private CategoryPieChartView pie;
    private RecyclerView recycler;
    private TextView emptyView;
    private CategoriesAdapter adapter;
    private long periodStart;
    private long periodEnd;

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        return inflater.inflate(R.layout.fragment_categories, container, false);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        pie = view.findViewById(R.id.categoryPie);
        recycler = view.findViewById(R.id.categoriesRecycler);
        emptyView = view.findViewById(R.id.categoriesEmpty);

        db = new DB(requireContext().getApplicationContext());
        adapter = new CategoriesAdapter(this::showCategoryTransactions);
        recycler.setLayoutManager(new LinearLayoutManager(requireContext()));
        recycler.setAdapter(adapter);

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
        recycler.setAdapter(null);
        if (db != null) {
            db.close();
            db = null;
        }
        pie = null;
        recycler = null;
        emptyView = null;
        super.onDestroyView();
    }

    private void refresh() {
        if (db == null || getView() == null) {
            return;
        }
        Calendar start = Calendar.getInstance();
        start.set(Calendar.DAY_OF_MONTH, 1);
        start.set(Calendar.HOUR_OF_DAY, 0);
        start.set(Calendar.MINUTE, 0);
        start.set(Calendar.SECOND, 0);
        start.set(Calendar.MILLISECOND, 0);
        periodStart = start.getTimeInMillis();
        periodEnd = System.currentTimeMillis();

        Map<String, Integer> counts = new HashMap<>();
        Cursor tx = db.searchAndFilterTransactions(
                "", "all", "all", 0, periodStart, periodEnd, null, null, "all");
        if (tx != null) {
            try {
                while (tx.moveToNext()) {
                    String type = tx.getString(2);
                    if (!"expense".equals(type) && !"credit_payment".equals(type)) {
                        continue;
                    }
                    String category = tx.getString(3);
                    Integer previous = counts.get(category);
                    counts.put(category, previous == null ? 1 : previous + 1);
                }
            } finally {
                tx.close();
            }
        }

        List<String> names = new ArrayList<>();
        List<Double> amounts = new ArrayList<>();
        double total = 0;
        Cursor categories = db.getCategoryBreakdown(periodStart, periodEnd, 0);
        if (categories != null) {
            try {
                while (categories.moveToNext()) {
                    String name = categories.getString(0);
                    double amount = categories.getDouble(1);
                    names.add(name);
                    amounts.add(amount);
                    total += amount;
                }
            } finally {
                categories.close();
            }
        }

        List<CategoriesAdapter.Item> items = new ArrayList<>();
        List<CategoryPieChartView.Slice> slices = new ArrayList<>();
        for (int i = 0; i < names.size(); i++) {
            String name = names.get(i);
            double amount = amounts.get(i);
            int percent = total > 0 ? (int) Math.round(amount / total * 100) : 0;
            int color = CategoriesAdapter.colorFor(i);
            int count = counts.get(name) == null ? 0 : counts.get(name);
            items.add(new CategoriesAdapter.Item(name, amount, count, percent, color));
            slices.add(new CategoryPieChartView.Slice(name, amount, color));
        }

        adapter.submit(items);
        pie.setData(slices);
        emptyView.setVisibility(items.isEmpty() ? View.VISIBLE : View.GONE);
    }

    private void showCategoryTransactions(CategoriesAdapter.Item item) {
        Cursor cursor = db.searchAndFilterTransactions(
                "", "all", item.name, 0, periodStart, periodEnd, null, null, "all");
        List<TransactionsAdapter.Row> rows = new ArrayList<>();
        if (cursor != null) {
            try {
                while (cursor.moveToNext()) {
                    rows.add(TransactionsAdapter.Row.fromCursor(cursor));
                }
            } finally {
                cursor.close();
            }
        }
        if (rows.isEmpty()) {
            Toast.makeText(requireContext(), "Нет операций", Toast.LENGTH_SHORT).show();
            return;
        }

        View view = LayoutInflater.from(requireContext())
                .inflate(R.layout.dialog_category_transactions, null, false);
        RecyclerView list = view.findViewById(R.id.categoryTransactionsRecycler);
        TransactionsAdapter dialogAdapter = new TransactionsAdapter();
        list.setLayoutManager(new LinearLayoutManager(requireContext()));
        list.setAdapter(dialogAdapter);
        dialogAdapter.submit(rows);

        new MaterialAlertDialogBuilder(requireContext())
                .setTitle(item.name)
                .setView(view)
                .setPositiveButton("Закрыть", null)
                .show();
    }
}
