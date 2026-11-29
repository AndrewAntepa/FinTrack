package com.andrew.fintrack;

import android.app.DatePickerDialog;
import android.content.Intent;
import android.database.Cursor;
import android.graphics.Typeface;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.widget.ArrayAdapter;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;
import androidx.core.widget.NestedScrollView;

import com.google.android.material.appbar.MaterialToolbar;
import com.google.android.material.bottomsheet.BottomSheetDialog;
import com.google.android.material.card.MaterialCardView;
import com.google.android.material.progressindicator.LinearProgressIndicator;
import com.google.android.material.textfield.MaterialAutoCompleteTextView;
import com.google.android.material.textfield.TextInputEditText;
import com.google.android.material.textview.MaterialTextView;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

public class MoneyFlowActivity extends AppCompatActivity {
    private static final String[] TIMEFRAMES = {
            "Текущий месяц",
            "Прошлый месяц",
            "Последние 3 месяца",
            "Последние 6 месяцев",
            "Текущий год",
            "Произвольный период"
    };

    private DB db;

    private MaterialAutoCompleteTextView timeframeSpinner, accountSpinner;
    private LinearLayout customDateRangeLayout, spendingTypeContainer, categoryFlowContainer, largestExpensesContainer;
    private TextInputEditText startDateEdit, endDateEdit;

    private TextView tvTotalExpenses, tvFactualInsights;

    private List<Account> accountsList = new ArrayList<>();
    private long selectedAccountId = 0; // 0 = all accounts
    private int selectedTimeframeIndex = 0; // 0 = current month

    private long customStartTimestamp = 0;
    private long customEndTimestamp = 0;

    private final SimpleDateFormat dateFormat = new SimpleDateFormat("dd.MM.yyyy", Locale.getDefault());

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_money_flow);

        db = new DB(this);

        MaterialToolbar toolbar = findViewById(R.id.toolbar);
        toolbar.setNavigationOnClickListener(v -> finish());

        timeframeSpinner = findViewById(R.id.timeframeSpinner);
        accountSpinner = findViewById(R.id.accountSpinner);
        customDateRangeLayout = findViewById(R.id.customDateRangeLayout);

        spendingTypeContainer = findViewById(R.id.spendingTypeContainer);
        categoryFlowContainer = findViewById(R.id.categoryFlowContainer);
        largestExpensesContainer = findViewById(R.id.largestExpensesContainer);

        startDateEdit = findViewById(R.id.startDateEdit);
        endDateEdit = findViewById(R.id.endDateEdit);

        tvTotalExpenses = findViewById(R.id.tvTotalExpenses);
        tvFactualInsights = findViewById(R.id.tvFactualInsights);

        setupFilters();
    }

    @Override
    protected void onResume() {
        super.onResume();
        refresh();
    }

    private void setupFilters() {
        ArrayAdapter<String> tfAdapter = new ArrayAdapter<>(
                this, android.R.layout.simple_dropdown_item_1line, TIMEFRAMES);
        timeframeSpinner.setAdapter(tfAdapter);
        timeframeSpinner.setText(TIMEFRAMES[0], false);

        timeframeSpinner.setOnItemClickListener((parent, view, position, id) -> {
            selectedTimeframeIndex = position;
            if (position == 5) { // Custom date range
                customDateRangeLayout.setVisibility(View.VISIBLE);
                if (customStartTimestamp == 0) {
                    Calendar cal = Calendar.getInstance();
                    cal.add(Calendar.MONTH, -1);
                    customStartTimestamp = cal.getTimeInMillis();
                    customEndTimestamp = System.currentTimeMillis();
                    startDateEdit.setText(dateFormat.format(new Date(customStartTimestamp)));
                    endDateEdit.setText(dateFormat.format(new Date(customEndTimestamp)));
                }
            } else {
                customDateRangeLayout.setVisibility(View.GONE);
            }
            refresh();
        });

        startDateEdit.setOnClickListener(v -> {
            Calendar cal = Calendar.getInstance();
            if (customStartTimestamp > 0) cal.setTimeInMillis(customStartTimestamp);
            new DatePickerDialog(this, (view, year, month, day) -> {
                Calendar sel = Calendar.getInstance();
                sel.set(year, month, day, 0, 0, 0);
                customStartTimestamp = sel.getTimeInMillis();
                startDateEdit.setText(dateFormat.format(sel.getTime()));
                refresh();
            }, cal.get(Calendar.YEAR), cal.get(Calendar.MONTH), cal.get(Calendar.DAY_OF_MONTH)).show();
        });

        endDateEdit.setOnClickListener(v -> {
            Calendar cal = Calendar.getInstance();
            if (customEndTimestamp > 0) cal.setTimeInMillis(customEndTimestamp);
            new DatePickerDialog(this, (view, year, month, day) -> {
                Calendar sel = Calendar.getInstance();
                sel.set(year, month, day, 23, 59, 59);
                customEndTimestamp = sel.getTimeInMillis();
                endDateEdit.setText(dateFormat.format(sel.getTime()));
                refresh();
            }, cal.get(Calendar.YEAR), cal.get(Calendar.MONTH), cal.get(Calendar.DAY_OF_MONTH)).show();
        });

        accountsList = db.getAllAccounts();
        List<String> accNames = new ArrayList<>();
        accNames.add("Все счета");
        for (Account a : accountsList) {
            accNames.add(a.getName());
        }

        ArrayAdapter<String> accAdapter = new ArrayAdapter<>(
                this, android.R.layout.simple_dropdown_item_1line, accNames);
        accountSpinner.setAdapter(accAdapter);
        accountSpinner.setText("Все счета", false);

        accountSpinner.setOnItemClickListener((parent, view, position, id) -> {
            if (position == 0) {
                selectedAccountId = 0;
            } else if (position - 1 < accountsList.size()) {
                selectedAccountId = accountsList.get(position - 1).getId();
            }
            refresh();
        });
    }

    private void refresh() {
        long[] range = getTimeframeRange(selectedTimeframeIndex);
        long start = range[0];
        long end = range[1];

        List<CategoryFlowItem> categoryFlows = db.getCategoryFlowList(start, end, selectedAccountId);

        double totalExpense = 0;
        for (CategoryFlowItem item : categoryFlows) {
            totalExpense += item.getTotalAmount();
        }

        tvTotalExpenses.setText(DB.money(totalExpense));

        renderSmartSpendingTypes(start, end, totalExpense);
        renderCategoryFlows(categoryFlows, start, end);
        renderInsights(categoryFlows, totalExpense, start, end);
        renderLargestExpenses(start, end);
    }

    private long[] getTimeframeRange(int timeframeIndex) {
        Calendar cal = Calendar.getInstance();
        long end = cal.getTimeInMillis();

        cal.set(Calendar.HOUR_OF_DAY, 0);
        cal.set(Calendar.MINUTE, 0);
        cal.set(Calendar.SECOND, 0);
        cal.set(Calendar.MILLISECOND, 0);

        long start;

        switch (timeframeIndex) {
            case 1: // Previous month
                cal.add(Calendar.MONTH, -1);
                cal.set(Calendar.DAY_OF_MONTH, 1);
                start = cal.getTimeInMillis();

                cal.set(Calendar.DAY_OF_MONTH, cal.getActualMaximum(Calendar.DAY_OF_MONTH));
                cal.set(Calendar.HOUR_OF_DAY, 23);
                cal.set(Calendar.MINUTE, 59);
                cal.set(Calendar.SECOND, 59);
                end = cal.getTimeInMillis();
                break;
            case 2: // Last 3 months
                cal.add(Calendar.MONTH, -2);
                cal.set(Calendar.DAY_OF_MONTH, 1);
                start = cal.getTimeInMillis();
                break;
            case 3: // Last 6 months
                cal.add(Calendar.MONTH, -5);
                cal.set(Calendar.DAY_OF_MONTH, 1);
                start = cal.getTimeInMillis();
                break;
            case 4: // Current year
                cal.set(Calendar.DAY_OF_YEAR, 1);
                start = cal.getTimeInMillis();
                break;
            case 5: // Custom
                start = customStartTimestamp > 0 ? customStartTimestamp : cal.getTimeInMillis();
                end = customEndTimestamp > 0 ? customEndTimestamp : System.currentTimeMillis();
                break;
            case 0: // Current month
            default:
                cal.set(Calendar.DAY_OF_MONTH, 1);
                start = cal.getTimeInMillis();
                break;
        }

        return new long[]{start, end};
    }

    private void renderSmartSpendingTypes(long start, long end, double totalExpense) {
        spendingTypeContainer.removeAllViews();
        Cursor c = db.getSpendingTypeTotals(start, end, selectedAccountId);

        Map<String, Double> typeMap = new HashMap<>();
        typeMap.put("Необходимые", 0.0);
        typeMap.put("Желания", 0.0);
        typeMap.put("Импульсивные", 0.0);
        typeMap.put("Регулярные", 0.0);

        while (c.moveToNext()) {
            String stype = c.getString(0);
            double amt = c.getDouble(1);
            typeMap.put(stype, amt);
        }
        c.close();

        String[] order = {"Необходимые", "Желания", "Импульсивные", "Регулярные"};

        for (String stype : order) {
            Double valObj = typeMap.get(stype);
            double val = valObj != null ? valObj : 0.0;
            int percent = totalExpense > 0 ? (int) Math.round(val / totalExpense * 100) : 0;

            LinearLayout itemContainer = new LinearLayout(this);
            itemContainer.setOrientation(LinearLayout.VERTICAL);
            itemContainer.setPadding(0, 6, 0, 10);

            LinearLayout textRow = new LinearLayout(this);
            textRow.setOrientation(LinearLayout.HORIZONTAL);

            MaterialTextView nameText = new MaterialTextView(this);
            nameText.setText(stype);
            nameText.setTextSize(14);
            nameText.setTypeface(null, Typeface.BOLD);
            nameText.setTextColor(ContextCompat.getColor(this, R.color.text));
            LinearLayout.LayoutParams nameParams = new LinearLayout.LayoutParams(
                    0, LinearLayout.LayoutParams.WRAP_CONTENT, 1.0f);
            nameText.setLayoutParams(nameParams);

            MaterialTextView valText = new MaterialTextView(this);
            valText.setText(DB.money(val) + " (" + percent + "%)");
            valText.setTextSize(14);
            valText.setTextColor(ContextCompat.getColor(this, R.color.text));

            textRow.addView(nameText);
            textRow.addView(valText);
            itemContainer.addView(textRow);

            LinearProgressIndicator progressIndicator = new LinearProgressIndicator(this);
            LinearLayout.LayoutParams progressParams = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            progressParams.setMargins(0, 6, 0, 0);
            progressIndicator.setLayoutParams(progressParams);
            progressIndicator.setTrackCornerRadius(4);
            progressIndicator.setTrackThickness(6);
            progressIndicator.setMax(100);
            progressIndicator.setProgress(percent);
            itemContainer.addView(progressIndicator);

            spendingTypeContainer.addView(itemContainer);
        }
    }

    private void renderCategoryFlows(List<CategoryFlowItem> items, long start, long end) {
        categoryFlowContainer.removeAllViews();

        if (items == null || items.isEmpty()) {
            MaterialTextView emptyView = new MaterialTextView(this);
            emptyView.setText("За выбранный период расходов по категориям не найдено.");
            emptyView.setTextColor(ContextCompat.getColor(this, R.color.muted));
            emptyView.setTextSize(14);
            emptyView.setGravity(Gravity.CENTER);
            emptyView.setPadding(0, 24, 0, 24);
            categoryFlowContainer.addView(emptyView);
            return;
        }

        for (CategoryFlowItem item : items) {
            MaterialCardView cardView = new MaterialCardView(this);
            LinearLayout.LayoutParams cardParams = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            cardParams.setMargins(0, 0, 0, 10);
            cardView.setLayoutParams(cardParams);
            cardView.setRadius(12f);
            cardView.setCardElevation(0f);
            cardView.setStrokeWidth(1);
            cardView.setStrokeColor(ContextCompat.getColor(this, R.color.line));

            LinearLayout layout = new LinearLayout(this);
            layout.setOrientation(LinearLayout.VERTICAL);
            layout.setPadding(16, 12, 16, 12);

            LinearLayout titleRow = new LinearLayout(this);
            titleRow.setOrientation(LinearLayout.HORIZONTAL);

            MaterialTextView nameText = new MaterialTextView(this);
            nameText.setText(item.getCategory() + " (" + item.getTxCount() + " опер.)");
            nameText.setTextSize(15);
            nameText.setTypeface(null, Typeface.BOLD);
            nameText.setTextColor(ContextCompat.getColor(this, R.color.text));
            LinearLayout.LayoutParams nLp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1.0f);
            nameText.setLayoutParams(nLp);

            MaterialTextView valText = new MaterialTextView(this);
            valText.setText(DB.money(item.getTotalAmount()) + " (" + Math.round(item.getPercentage()) + "%)");
            valText.setTextSize(15);
            valText.setTypeface(null, Typeface.BOLD);
            valText.setTextColor(ContextCompat.getColor(this, R.color.text));

            titleRow.addView(nameText);
            titleRow.addView(valText);
            layout.addView(titleRow);

            LinearProgressIndicator bar = new LinearProgressIndicator(this);
            LinearLayout.LayoutParams barLp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            barLp.setMargins(0, 8, 0, 0);
            bar.setLayoutParams(barLp);
            bar.setTrackCornerRadius(4);
            bar.setTrackThickness(6);
            bar.setMax(100);
            bar.setProgress((int) Math.round(item.getPercentage()));
            layout.addView(bar);

            cardView.addView(layout);

            cardView.setOnClickListener(v -> showCategoryTransactionsSheet(item.getCategory(), start, end));

            categoryFlowContainer.addView(cardView);
        }
    }

    private void renderInsights(List<CategoryFlowItem> items, double totalExpense, long start, long end) {
        StringBuilder sb = new StringBuilder();

        if (totalExpense == 0 || items.isEmpty()) {
            sb.append("За выбранный период расходы отсутствуют. Данные для формирования аналитических выводов появятся после добавления операций.");
            tvFactualInsights.setText(sb.toString());
            return;
        }

        CategoryFlowItem topCat = items.get(0);
        sb.append("• «").append(topCat.getCategory()).append("» — ваша крупнейшая статья расходов за период: ")
                .append(DB.money(topCat.getTotalAmount())).append(" (").append(Math.round(topCat.getPercentage())).append("% всех трат).\n");

        Cursor cImp = db.getSpendingTypeTotals(start, end, selectedAccountId);
        double impAmt = 0;
        while (cImp.moveToNext()) {
            if ("Импульсивные".equalsIgnoreCase(cImp.getString(0))) {
                impAmt = cImp.getDouble(1);
            }
        }
        cImp.close();

        if (impAmt > 0) {
            int impPct = (int) Math.round(impAmt / totalExpense * 100);
            sb.append("• Импульсивные незапланированные покупки составили ").append(DB.money(impAmt))
                    .append(" (").append(impPct).append("% от общих расходов).\n");
        } else {
            sb.append("• За данный период импульсивных и спонтанных трат не зарегистрировано.\n");
        }

        sb.append("• Всего за период проведено ").append(items.size()).append(" активных категорий расходов.");
        tvFactualInsights.setText(sb.toString());
    }

    private void renderLargestExpenses(long start, long end) {
        largestExpensesContainer.removeAllViews();

        Cursor c = db.searchAndFilterTransactions(
                null, "expense", null, selectedAccountId, start, end, null, null, null
        );

        if (c.getCount() == 0) {
            MaterialTextView emptyView = new MaterialTextView(this);
            emptyView.setText("За выбранный период крупных трат не найдено.");
            emptyView.setTextColor(ContextCompat.getColor(this, R.color.muted));
            emptyView.setTextSize(14);
            emptyView.setGravity(Gravity.CENTER);
            emptyView.setPadding(0, 16, 0, 16);
            largestExpensesContainer.addView(emptyView);
            c.close();
            return;
        }

        int displayed = 0;
        while (c.moveToNext() && displayed < 5) {
            long txId = c.getLong(0);
            double amount = c.getDouble(1);
            String category = c.getString(3);
            String note = c.getString(4);
            long date = c.getLong(5);
            String accountName = c.getString(7);

            MaterialCardView cardView = new MaterialCardView(this);
            LinearLayout.LayoutParams cardParams = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            cardParams.setMargins(0, 0, 0, 10);
            cardView.setLayoutParams(cardParams);
            cardView.setRadius(12f);
            cardView.setCardElevation(0f);
            cardView.setStrokeWidth(1);
            cardView.setStrokeColor(ContextCompat.getColor(this, R.color.line));

            LinearLayout rowLayout = new LinearLayout(this);
            rowLayout.setOrientation(LinearLayout.HORIZONTAL);
            rowLayout.setPadding(16, 12, 16, 12);
            rowLayout.setGravity(Gravity.CENTER_VERTICAL);

            LinearLayout detailsLayout = new LinearLayout(this);
            detailsLayout.setOrientation(LinearLayout.VERTICAL);
            LinearLayout.LayoutParams detailsParams = new LinearLayout.LayoutParams(
                    0, LinearLayout.LayoutParams.WRAP_CONTENT, 1.0f);
            detailsLayout.setLayoutParams(detailsParams);

            MaterialTextView categoryText = new MaterialTextView(this);
            categoryText.setText(category + " • " + accountName);
            categoryText.setTextSize(15);
            categoryText.setTypeface(null, Typeface.BOLD);
            categoryText.setTextColor(ContextCompat.getColor(this, R.color.text));
            detailsLayout.addView(categoryText);

            MaterialTextView subText = new MaterialTextView(this);
            String details = DB.date(date) + (note == null || note.trim().isEmpty() ? "" : " • " + note);
            subText.setText(details);
            subText.setTextSize(13);
            subText.setTextColor(ContextCompat.getColor(this, R.color.muted));
            detailsLayout.addView(subText);

            rowLayout.addView(detailsLayout);

            MaterialTextView amountText = new MaterialTextView(this);
            amountText.setText("− " + DB.money(amount));
            amountText.setTextSize(15);
            amountText.setTypeface(null, Typeface.BOLD);
            amountText.setTextColor(ContextCompat.getColor(this, R.color.expense_red));
            rowLayout.addView(amountText);

            cardView.addView(rowLayout);

            cardView.setOnClickListener(v -> {
                Intent intent = new Intent(this, AddTransactionActivity.class);
                intent.putExtra(AddTransactionActivity.EXTRA_TX_ID, txId);
                startActivity(intent);
            });

            largestExpensesContainer.addView(cardView);
            displayed++;
        }
        c.close();
    }

    private void showCategoryTransactionsSheet(String category, long start, long end) {
        BottomSheetDialog dialog = new BottomSheetDialog(this);

        LinearLayout dialogContent = new LinearLayout(this);
        dialogContent.setOrientation(LinearLayout.VERTICAL);
        dialogContent.setPadding(20, 20, 20, 20);

        MaterialTextView titleText = new MaterialTextView(this);
        titleText.setText("Операции в категории «" + category + "»");
        titleText.setTextSize(18);
        titleText.setTypeface(null, Typeface.BOLD);
        titleText.setTextColor(ContextCompat.getColor(this, R.color.text));
        dialogContent.addView(titleText);

        NestedScrollView scrollView = new NestedScrollView(this);
        LinearLayout.LayoutParams scrollParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        scrollParams.setMargins(0, 14, 0, 0);
        scrollView.setLayoutParams(scrollParams);

        LinearLayout txList = new LinearLayout(this);
        txList.setOrientation(LinearLayout.VERTICAL);

        Cursor c = db.searchAndFilterTransactions(
                null, "expense", category, selectedAccountId, start, end, null, null, null
        );

        while (c.moveToNext()) {
            long txId = c.getLong(0);
            double amount = c.getDouble(1);
            String note = c.getString(4);
            long date = c.getLong(5);
            String accountName = c.getString(7);

            MaterialCardView cardView = new MaterialCardView(this);
            LinearLayout.LayoutParams cardParams = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            cardParams.setMargins(0, 0, 0, 10);
            cardView.setLayoutParams(cardParams);
            cardView.setRadius(12f);
            cardView.setCardElevation(0f);
            cardView.setStrokeWidth(1);
            cardView.setStrokeColor(ContextCompat.getColor(this, R.color.line));

            LinearLayout rowLayout = new LinearLayout(this);
            rowLayout.setOrientation(LinearLayout.HORIZONTAL);
            rowLayout.setPadding(16, 12, 16, 12);
            rowLayout.setGravity(Gravity.CENTER_VERTICAL);

            LinearLayout detailsLayout = new LinearLayout(this);
            detailsLayout.setOrientation(LinearLayout.VERTICAL);
            LinearLayout.LayoutParams detailsParams = new LinearLayout.LayoutParams(
                    0, LinearLayout.LayoutParams.WRAP_CONTENT, 1.0f);
            detailsLayout.setLayoutParams(detailsParams);

            MaterialTextView categoryText = new MaterialTextView(this);
            categoryText.setText(category + " • " + accountName);
            categoryText.setTextSize(15);
            categoryText.setTypeface(null, Typeface.BOLD);
            categoryText.setTextColor(ContextCompat.getColor(this, R.color.text));
            detailsLayout.addView(categoryText);

            MaterialTextView subText = new MaterialTextView(this);
            String details = DB.date(date) + (note == null || note.trim().isEmpty() ? "" : " • " + note);
            subText.setText(details);
            subText.setTextSize(13);
            subText.setTextColor(ContextCompat.getColor(this, R.color.muted));
            detailsLayout.addView(subText);

            rowLayout.addView(detailsLayout);

            MaterialTextView amountText = new MaterialTextView(this);
            amountText.setText("− " + DB.money(amount));
            amountText.setTextSize(15);
            amountText.setTypeface(null, Typeface.BOLD);
            amountText.setTextColor(ContextCompat.getColor(this, R.color.expense_red));
            rowLayout.addView(amountText);

            ImageView editIcon = new ImageView(this);
            LinearLayout.LayoutParams editParams = new LinearLayout.LayoutParams(
                    (int) (20 * getResources().getDisplayMetrics().density),
                    (int) (20 * getResources().getDisplayMetrics().density)
            );
            editParams.setMargins((int) (10 * getResources().getDisplayMetrics().density), 0, 0, 0);
            editIcon.setLayoutParams(editParams);
            editIcon.setImageResource(R.drawable.ic_edit);
            editIcon.setAlpha(0.6f);
            rowLayout.addView(editIcon);

            cardView.addView(rowLayout);

            cardView.setOnClickListener(v -> {
                dialog.dismiss();
                Intent intent = new Intent(this, AddTransactionActivity.class);
                intent.putExtra(AddTransactionActivity.EXTRA_TX_ID, txId);
                startActivity(intent);
            });

            txList.addView(cardView);
        }
        c.close();

        scrollView.addView(txList);
        dialogContent.addView(scrollView);

        dialog.setContentView(dialogContent);
        dialog.show();
    }
}
