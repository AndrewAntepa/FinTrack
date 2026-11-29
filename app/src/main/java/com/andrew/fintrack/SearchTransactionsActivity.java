package com.andrew.fintrack;

import android.app.DatePickerDialog;
import android.content.Intent;
import android.database.Cursor;
import android.graphics.Typeface;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.widget.ArrayAdapter;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;

import com.google.android.material.bottomsheet.BottomSheetDialog;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.card.MaterialCardView;
import com.google.android.material.textfield.MaterialAutoCompleteTextView;
import com.google.android.material.textfield.TextInputEditText;
import com.google.android.material.textfield.TextInputLayout;
import com.google.android.material.textview.MaterialTextView;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Date;
import java.util.List;
import java.util.Locale;

public class SearchTransactionsActivity extends AppCompatActivity {
    private DB db;

    private TextInputEditText searchEdit;
    private TextView tvMatchingCount;
    private MaterialButton btnOpenFilter, btnResetFilters;
    private LinearLayout filteredTxList;

    // Filter States
    private String filterTxType = "all"; // "all", "expense", "income"
    private String filterCategory = "all";
    private long filterAccountId = 0;
    private String filterSpendingType = "all";
    private long filterStartDate = 0;
    private long filterEndDate = 0;
    private Double filterMinAmount = null;
    private Double filterMaxAmount = null;

    private List<Account> accountsList = new ArrayList<>();
    private final SimpleDateFormat dateFormat = new SimpleDateFormat("dd.MM.yyyy", Locale.getDefault());

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_search_transactions);

        db = new DB(this);
        accountsList = db.getAllAccounts();

        findViewById(R.id.toolbar).setOnClickListener(v -> finish());
        findViewById(R.id.toolbar);

        searchEdit = findViewById(R.id.searchEdit);
        tvMatchingCount = findViewById(R.id.tvMatchingCount);
        btnOpenFilter = findViewById(R.id.btnOpenFilter);
        btnResetFilters = findViewById(R.id.btnResetFilters);
        filteredTxList = findViewById(R.id.filteredTxList);

        searchEdit.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {}

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
                performQuery();
            }

            @Override
            public void afterTextChanged(Editable s) {}
        });

        btnOpenFilter.setOnClickListener(v -> openFilterDialog());
        btnResetFilters.setOnClickListener(v -> resetAllFilters());

        performQuery();
    }

    @Override
    protected void onResume() {
        super.onResume();
        performQuery();
    }

    private void performQuery() {
        String searchQuery = searchEdit.getText() != null ? searchEdit.getText().toString().trim() : "";
        Cursor c = db.searchAndFilterTransactions(
                searchQuery,
                filterTxType,
                filterCategory,
                filterAccountId,
                filterStartDate,
                filterEndDate,
                filterMinAmount,
                filterMaxAmount,
                filterSpendingType
        );

        renderResults(c);
        updateFilterBadgeState();
    }

    private boolean isAnyFilterActive() {
        return !filterTxType.equalsIgnoreCase("all") ||
                !filterCategory.equalsIgnoreCase("all") ||
                filterAccountId > 0 ||
                !filterSpendingType.equalsIgnoreCase("all") ||
                filterStartDate > 0 ||
                filterEndDate > 0 ||
                (filterMinAmount != null && filterMinAmount > 0) ||
                (filterMaxAmount != null && filterMaxAmount > 0);
    }

    private void updateFilterBadgeState() {
        if (isAnyFilterActive()) {
            btnResetFilters.setVisibility(View.VISIBLE);
            btnOpenFilter.setText("Фильтры (●)");
        } else {
            btnResetFilters.setVisibility(View.GONE);
            btnOpenFilter.setText("Фильтры");
        }
    }

    private void resetAllFilters() {
        filterTxType = "all";
        filterCategory = "all";
        filterAccountId = 0;
        filterSpendingType = "all";
        filterStartDate = 0;
        filterEndDate = 0;
        filterMinAmount = null;
        filterMaxAmount = null;

        performQuery();
        Toast.makeText(this, "Фильтры сброшены", Toast.LENGTH_SHORT).show();
    }

    private void openFilterDialog() {
        BottomSheetDialog dialog = new BottomSheetDialog(this);
        View dialogView = getLayoutInflater().inflate(R.layout.layout_filter_dialog, null);
        dialog.setContentView(dialogView);

        MaterialAutoCompleteTextView typeSpinner = dialogView.findViewById(R.id.typeSpinner);
        MaterialAutoCompleteTextView categorySpinner = dialogView.findViewById(R.id.categorySpinner);
        MaterialAutoCompleteTextView accountSpinner = dialogView.findViewById(R.id.accountSpinner);
        MaterialAutoCompleteTextView spendingTypeSpinner = dialogView.findViewById(R.id.spendingTypeSpinner);

        TextInputEditText minAmountEdit = dialogView.findViewById(R.id.minAmountEdit);
        TextInputEditText maxAmountEdit = dialogView.findViewById(R.id.maxAmountEdit);
        TextInputLayout minAmountLayout = dialogView.findViewById(R.id.minAmountInputLayout);

        TextInputEditText startDateEdit = dialogView.findViewById(R.id.startDateEdit);
        TextInputEditText endDateEdit = dialogView.findViewById(R.id.endDateEdit);

        MaterialButton btnApply = dialogView.findViewById(R.id.btnApplyFilter);
        MaterialButton btnReset = dialogView.findViewById(R.id.btnResetDialogFilter);

        // Setup Type Dropdown
        String[] types = {"Все типы", "Расход", "Доход"};
        typeSpinner.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_dropdown_item_1line, types));
        if ("expense".equalsIgnoreCase(filterTxType)) typeSpinner.setText("Расход", false);
        else if ("income".equalsIgnoreCase(filterTxType)) typeSpinner.setText("Доход", false);
        else typeSpinner.setText("Все типы", false);

        // Setup Category Dropdown
        List<String> categoriesList = new ArrayList<>();
        categoriesList.add("Все категории");
        for (String cat : DB.EXPENSES) categoriesList.add(cat);
        for (String cat : DB.INCOMES) if (!categoriesList.contains(cat)) categoriesList.add(cat);

        categorySpinner.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_dropdown_item_1line, categoriesList));
        categorySpinner.setText(filterCategory.equalsIgnoreCase("all") ? "Все категории" : filterCategory, false);

        // Setup Account Dropdown
        List<String> accountNames = new ArrayList<>();
        accountNames.add("Все счета");
        for (Account a : accountsList) accountNames.add(a.getName());

        accountSpinner.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_dropdown_item_1line, accountNames));
        if (filterAccountId == 0) {
            accountSpinner.setText("Все счета", false);
        } else {
            Account acc = db.getAccount(filterAccountId);
            accountSpinner.setText(acc != null ? acc.getName() : "Все счета", false);
        }

        // Setup Spending Type Dropdown
        List<String> spendingTypesList = new ArrayList<>();
        spendingTypesList.add("Все классы трат");
        for (String st : DB.SPENDING_TYPES) spendingTypesList.add(st);

        spendingTypeSpinner.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_dropdown_item_1line, spendingTypesList));
        spendingTypeSpinner.setText(filterSpendingType.equalsIgnoreCase("all") ? "Все классы трат" : filterSpendingType, false);

        // Prefill Amounts
        if (filterMinAmount != null && filterMinAmount > 0)
            minAmountEdit.setText(String.format(Locale.US, "%.2f", filterMinAmount));
        if (filterMaxAmount != null && filterMaxAmount > 0)
            maxAmountEdit.setText(String.format(Locale.US, "%.2f", filterMaxAmount));

        // Prefill Dates
        final long[] dialogStartDate = {filterStartDate};
        final long[] dialogEndDate = {filterEndDate};

        if (filterStartDate > 0) startDateEdit.setText(dateFormat.format(new Date(filterStartDate)));
        if (filterEndDate > 0) endDateEdit.setText(dateFormat.format(new Date(filterEndDate)));

        startDateEdit.setOnClickListener(v -> {
            Calendar cal = Calendar.getInstance();
            if (dialogStartDate[0] > 0) cal.setTimeInMillis(dialogStartDate[0]);
            new DatePickerDialog(this, (view, year, month, day) -> {
                Calendar sel = Calendar.getInstance();
                sel.set(year, month, day, 0, 0, 0);
                dialogStartDate[0] = sel.getTimeInMillis();
                startDateEdit.setText(dateFormat.format(sel.getTime()));
            }, cal.get(Calendar.YEAR), cal.get(Calendar.MONTH), cal.get(Calendar.DAY_OF_MONTH)).show();
        });

        endDateEdit.setOnClickListener(v -> {
            Calendar cal = Calendar.getInstance();
            if (dialogEndDate[0] > 0) cal.setTimeInMillis(dialogEndDate[0]);
            new DatePickerDialog(this, (view, year, month, day) -> {
                Calendar sel = Calendar.getInstance();
                sel.set(year, month, day, 23, 59, 59);
                dialogEndDate[0] = sel.getTimeInMillis();
                endDateEdit.setText(dateFormat.format(sel.getTime()));
            }, cal.get(Calendar.YEAR), cal.get(Calendar.MONTH), cal.get(Calendar.DAY_OF_MONTH)).show();
        });

        btnReset.setOnClickListener(v -> {
            resetAllFilters();
            dialog.dismiss();
        });

        btnApply.setOnClickListener(v -> {
            minAmountLayout.setError(null);

            String selectedTypeStr = typeSpinner.getText() != null ? typeSpinner.getText().toString() : "Все типы";
            if ("Расход".equalsIgnoreCase(selectedTypeStr)) filterTxType = "expense";
            else if ("Доход".equalsIgnoreCase(selectedTypeStr)) filterTxType = "income";
            else filterTxType = "all";

            String selectedCatStr = categorySpinner.getText() != null ? categorySpinner.getText().toString() : "Все категории";
            filterCategory = "Все категории".equalsIgnoreCase(selectedCatStr) ? "all" : selectedCatStr;

            String selectedAccStr = accountSpinner.getText() != null ? accountSpinner.getText().toString() : "Все счета";
            if ("Все счета".equalsIgnoreCase(selectedAccStr)) {
                filterAccountId = 0;
            } else {
                for (Account a : accountsList) {
                    if (a.getName().equalsIgnoreCase(selectedAccStr)) {
                        filterAccountId = a.getId();
                        break;
                    }
                }
            }

            String selectedSTStr = spendingTypeSpinner.getText() != null ? spendingTypeSpinner.getText().toString() : "Все классы трат";
            filterSpendingType = "Все классы трат".equalsIgnoreCase(selectedSTStr) ? "all" : selectedSTStr;

            filterStartDate = dialogStartDate[0];
            filterEndDate = dialogEndDate[0];

            String minStr = minAmountEdit.getText() != null ? minAmountEdit.getText().toString().replace(',', '.').trim() : "";
            String maxStr = maxAmountEdit.getText() != null ? maxAmountEdit.getText().toString().replace(',', '.').trim() : "";

            Double minVal = null;
            Double maxVal = null;

            try {
                if (!minStr.isEmpty()) minVal = Double.parseDouble(minStr);
            } catch (Exception ignored) {}

            try {
                if (!maxStr.isEmpty()) maxVal = Double.parseDouble(maxStr);
            } catch (Exception ignored) {}

            if (minVal != null && maxVal != null && minVal > maxVal) {
                minAmountLayout.setError("Мин. сумма должна быть меньше макс.");
                return;
            }

            filterMinAmount = minVal;
            filterMaxAmount = maxVal;

            performQuery();
            dialog.dismiss();
        });

        dialog.show();
    }

    private void renderResults(Cursor c) {
        filteredTxList.removeAllViews();
        int count = c.getCount();
        tvMatchingCount.setText("Найдено операций: " + count);

        if (count == 0) {
            MaterialTextView emptyView = new MaterialTextView(this);
            emptyView.setText("Операций по заданным фильтрам и условиям не найдено.\nПопробуйте изменить поисковый запрос или сбросить фильтры.");
            emptyView.setTextSize(14);
            emptyView.setGravity(Gravity.CENTER);
            emptyView.setPadding(0, 48, 0, 48);
            emptyView.setTextColor(ContextCompat.getColor(this, R.color.muted));
            filteredTxList.addView(emptyView);
        } else {
            while (c.moveToNext()) {
                long txId = c.getLong(0);
                double amount = c.getDouble(1);
                boolean isIncome = "income".equals(c.getString(2));
                String category = c.getString(3);
                String note = c.getString(4);
                long date = c.getLong(5);
                String accountName = c.getString(7);
                boolean isRecurring = c.getInt(9) == 1;

                MaterialCardView cardView = new MaterialCardView(this);
                LinearLayout.LayoutParams cardParams = new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT
                );
                cardParams.setMargins(0, 0, 0, 10);
                cardView.setLayoutParams(cardParams);
                cardView.setRadius(12f);
                cardView.setCardElevation(0f);
                cardView.setStrokeWidth(1);
                cardView.setStrokeColor(ContextCompat.getColor(this, R.color.line));

                LinearLayout rowLayout = new LinearLayout(this);
                rowLayout.setOrientation(LinearLayout.HORIZONTAL);
                rowLayout.setPadding(16, 14, 16, 14);
                rowLayout.setGravity(Gravity.CENTER_VERTICAL);

                View iconView = new View(this);
                LinearLayout.LayoutParams iconParams = new LinearLayout.LayoutParams(12, 12);
                iconParams.setMargins(0, 0, 14, 0);
                iconView.setLayoutParams(iconParams);
                iconView.setBackgroundResource(isIncome ? R.drawable.bg_income_badge : R.drawable.bg_expense_badge);
                rowLayout.addView(iconView);

                LinearLayout detailsLayout = new LinearLayout(this);
                detailsLayout.setOrientation(LinearLayout.VERTICAL);
                LinearLayout.LayoutParams detailsParams = new LinearLayout.LayoutParams(
                        0, LinearLayout.LayoutParams.WRAP_CONTENT, 1.0f);
                detailsLayout.setLayoutParams(detailsParams);

                LinearLayout titleRow = new LinearLayout(this);
                titleRow.setOrientation(LinearLayout.HORIZONTAL);
                titleRow.setGravity(Gravity.CENTER_VERTICAL);

                MaterialTextView categoryText = new MaterialTextView(this);
                categoryText.setText(category + " • " + accountName);
                categoryText.setTextSize(15);
                categoryText.setTypeface(null, Typeface.BOLD);
                categoryText.setTextColor(ContextCompat.getColor(this, R.color.text));
                titleRow.addView(categoryText);

                if (isRecurring) {
                    ImageView repeatIcon = new ImageView(this);
                    LinearLayout.LayoutParams repeatParams = new LinearLayout.LayoutParams(
                            (int) (16 * getResources().getDisplayMetrics().density),
                            (int) (16 * getResources().getDisplayMetrics().density)
                    );
                    repeatParams.setMargins((int) (6 * getResources().getDisplayMetrics().density), 0, 0, 0);
                    repeatIcon.setLayoutParams(repeatParams);
                    repeatIcon.setImageResource(R.drawable.ic_repeat);
                    titleRow.addView(repeatIcon);
                }

                detailsLayout.addView(titleRow);

                MaterialTextView subText = new MaterialTextView(this);
                String details = DB.date(date) + (note == null || note.trim().isEmpty() ? "" : " • " + note);
                subText.setText(details);
                subText.setTextSize(13);
                subText.setTextColor(ContextCompat.getColor(this, R.color.muted));
                detailsLayout.addView(subText);

                rowLayout.addView(detailsLayout);

                MaterialTextView amountText = new MaterialTextView(this);
                String sign = isIncome ? "+ " : "− ";
                amountText.setText(sign + DB.money(amount));
                amountText.setTextSize(15);
                amountText.setTypeface(null, Typeface.BOLD);
                amountText.setTextColor(ContextCompat.getColor(this, isIncome ? R.color.green : R.color.red));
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
                    Intent intent = new Intent(this, AddTransactionActivity.class);
                    intent.putExtra(AddTransactionActivity.EXTRA_TX_ID, txId);
                    startActivity(intent);
                });

                filteredTxList.addView(cardView);
            }
        }
        c.close();
    }
}
