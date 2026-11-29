package com.andrew.fintrack;

import android.app.DatePickerDialog;
import android.content.Intent;
import android.database.Cursor;
import android.graphics.Typeface;
import android.os.Bundle;
import android.view.View;
import android.widget.ArrayAdapter;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.Toast;

import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;

import com.google.android.material.appbar.MaterialToolbar;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.button.MaterialButtonToggleGroup;
import com.google.android.material.card.MaterialCardView;
import com.google.android.material.textfield.MaterialAutoCompleteTextView;
import com.google.android.material.textfield.TextInputEditText;
import com.google.android.material.textfield.TextInputLayout;
import com.google.android.material.textview.MaterialTextView;
import com.andrew.fintrack.sync.SyncRepository;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Calendar;
import java.util.Date;
import java.util.List;
import java.util.Locale;

public class AddTransactionActivity extends AppCompatActivity {
    public static final String EXTRA_TX_ID = "extra_tx_id";

    private DB db;
    private SyncRepository syncRepository;
    private long editTxId = -1;

    private double originalAmount;
    private String originalType;
    private String originalCategory;
    private String originalNote;
    private String originalSpendingType;
    private long originalAccountId;
    private long originalTargetAccountId;
    private long originalDate;

    private MaterialButtonToggleGroup toggleType;
    private TextInputEditText etAmount, etDate, etNote;
    private MaterialAutoCompleteTextView spinnerAccount, spinnerTargetAccount, spinnerCategory, spinnerSpendingType;
    private TextInputLayout sourceAccountInputLayout, targetAccountInputLayout, categoryInputLayout, spendingTypeLayout, amountInputLayout;
    private MaterialButton btnSave, btnDelete, btnSaveAsFavorite;
    private LinearLayout favoritesCarouselContainer;

    private String currentType = "expense";
    private long selectedDateTimestamp = System.currentTimeMillis();
    private List<Account> accountsList = new ArrayList<>();
    private final List<Account> filteredTargetAccounts = new ArrayList<>();
    private final SimpleDateFormat dateFormat = new SimpleDateFormat("dd.MM.yyyy", Locale.getDefault());

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_add);

        db = new DB(this);
        syncRepository = SyncRepository.getInstance(this);

        MaterialToolbar toolbar = findViewById(R.id.toolbar);
        toolbar.setNavigationOnClickListener(v -> finish());

        toggleType = findViewById(R.id.toggleType);
        etAmount = findViewById(R.id.etAmount);
        etDate = findViewById(R.id.etDate);
        etNote = findViewById(R.id.etNote);

        amountInputLayout = findViewById(R.id.amountInputLayout);
        sourceAccountInputLayout = findViewById(R.id.sourceAccountInputLayout);
        targetAccountInputLayout = findViewById(R.id.targetAccountInputLayout);
        categoryInputLayout = findViewById(R.id.categoryInputLayout);
        spendingTypeLayout = findViewById(R.id.spendingTypeLayout);

        spinnerAccount = findViewById(R.id.spinnerAccount);
        spinnerTargetAccount = findViewById(R.id.spinnerTargetAccount);
        spinnerCategory = findViewById(R.id.spinnerCategory);
        spinnerSpendingType = findViewById(R.id.spinnerSpendingType);

        btnSave = findViewById(R.id.btnSave);
        btnDelete = findViewById(R.id.btnDelete);
        btnSaveAsFavorite = findViewById(R.id.btnSaveAsFavorite);
        favoritesCarouselContainer = findViewById(R.id.favoritesCarouselContainer);

        findViewById(R.id.btnManageFavorites).setOnClickListener(v ->
                startActivity(new Intent(this, FavoritesActivity.class)));

        if (getIntent().hasExtra(EXTRA_TX_ID)) {
            editTxId = getIntent().getLongExtra(EXTRA_TX_ID, -1);
        }

        setupForm();

        if (getIntent().hasExtra("extra_apply_favorite_id")) {
            long favId = getIntent().getLongExtra("extra_apply_favorite_id", -1);
            applyFavoriteById(favId);
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        accountsList = db.getAllAccounts();
        setupSourceAccountSpinner();
        setupTargetAccountSpinner();
        renderFavoritesCarousel();
    }

    private String formatAccountDropdownLabel(Account a) {
        if (a == null) return "";
        if (a.isCreditCard()) {
            return a.getName() + " (Долг: " + DB.money(a.getUsedCredit()) + " | Доступно: " + DB.money(a.getAvailableCredit()) + ")";
        } else {
            return a.getName() + " (" + DB.money(a.getBalance()) + ")";
        }
    }

    private void setupForm() {
        accountsList = db.getAllAccounts();
        setupSourceAccountSpinner();

        spinnerAccount.setOnItemClickListener((parent, view, position, id) -> setupTargetAccountSpinner());

        setupTargetAccountSpinner();
        setupCategorySpinner();

        ArrayAdapter<String> stAdapter = new ArrayAdapter<>(
                this, android.R.layout.simple_dropdown_item_1line, DB.SPENDING_TYPES);
        spinnerSpendingType.setAdapter(stAdapter);
        spinnerSpendingType.setText(DB.SPENDING_TYPES[0], false);

        toggleType.addOnButtonCheckedListener((group, checkedId, isChecked) -> {
            if (isChecked) {
                if (checkedId == R.id.btnExpense) {
                    currentType = "expense";
                    sourceAccountInputLayout.setHint("Счёт");
                    targetAccountInputLayout.setVisibility(View.GONE);
                    categoryInputLayout.setVisibility(View.VISIBLE);
                    spendingTypeLayout.setVisibility(View.VISIBLE);
                    amountInputLayout.setHint("Сумма");
                    btnSave.setText(editTxId > 0 ? "Обновить операцию" : "Сохранить операцию");
                    btnSaveAsFavorite.setVisibility(View.VISIBLE);
                } else if (checkedId == R.id.btnIncome) {
                    currentType = "income";
                    sourceAccountInputLayout.setHint("Счёт");
                    targetAccountInputLayout.setVisibility(View.GONE);
                    categoryInputLayout.setVisibility(View.VISIBLE);
                    spendingTypeLayout.setVisibility(View.GONE);
                    amountInputLayout.setHint("Сумма");
                    btnSave.setText(editTxId > 0 ? "Обновить операцию" : "Сохранить операцию");
                    btnSaveAsFavorite.setVisibility(View.VISIBLE);
                } else if (checkedId == R.id.btnTransfer) {
                    currentType = "transfer";
                    sourceAccountInputLayout.setHint("Счёт отправителя");
                    targetAccountInputLayout.setVisibility(View.VISIBLE);
                    targetAccountInputLayout.setHint("Счёт получателя");
                    categoryInputLayout.setVisibility(View.GONE);
                    spendingTypeLayout.setVisibility(View.GONE);
                    amountInputLayout.setHint("Сумма перевода");
                    btnSave.setText("Перевести");
                    btnSaveAsFavorite.setVisibility(View.GONE);
                    setupTargetAccountSpinner();
                }
                setupCategorySpinner();
            }
        });

        etDate.setText(dateFormat.format(new Date(selectedDateTimestamp)));
        etDate.setOnClickListener(v -> {
            Calendar cal = Calendar.getInstance();
            cal.setTimeInMillis(selectedDateTimestamp);
            new DatePickerDialog(this, (view, year, month, day) -> {
                Calendar sel = Calendar.getInstance();
                sel.set(year, month, day, 12, 0, 0);
                selectedDateTimestamp = sel.getTimeInMillis();
                etDate.setText(dateFormat.format(sel.getTime()));
            }, cal.get(Calendar.YEAR), cal.get(Calendar.MONTH), cal.get(Calendar.DAY_OF_MONTH)).show();
        });

        if (editTxId > 0) {
            loadTransactionForEdit();
            btnDelete.setVisibility(View.VISIBLE);
        }

        btnSave.setOnClickListener(v -> saveTransaction());
        btnDelete.setOnClickListener(v -> confirmDelete());
        btnSaveAsFavorite.setOnClickListener(v -> saveAsFavoriteDialog());
    }

    private void setupSourceAccountSpinner() {
        List<String> sourceLabels = new ArrayList<>();
        for (Account a : accountsList) {
            sourceLabels.add(formatAccountDropdownLabel(a));
        }

        ArrayAdapter<String> accAdapter = new ArrayAdapter<>(
                this, android.R.layout.simple_dropdown_item_1line, sourceLabels);
        spinnerAccount.setAdapter(accAdapter);

        if (!sourceLabels.isEmpty() && (spinnerAccount.getText() == null || spinnerAccount.getText().toString().isEmpty())) {
            spinnerAccount.setText(sourceLabels.get(0), false);
        }
    }

    private void setupTargetAccountSpinner() {
        String selectedSourceText = spinnerAccount.getText() != null ? spinnerAccount.getText().toString() : "";
        Account selectedSourceAccount = null;
        for (Account a : accountsList) {
            String label = formatAccountDropdownLabel(a);
            if (label.equalsIgnoreCase(selectedSourceText) || a.getName().equalsIgnoreCase(selectedSourceText) || selectedSourceText.startsWith(a.getName())) {
                selectedSourceAccount = a;
                break;
            }
        }

        List<String> targetLabels = new ArrayList<>();
        filteredTargetAccounts.clear();

        for (Account a : accountsList) {
            if (selectedSourceAccount == null || a.getId() != selectedSourceAccount.getId()) {
                filteredTargetAccounts.add(a);
                targetLabels.add(formatAccountDropdownLabel(a));
            }
        }

        ArrayAdapter<String> targetAdapter = new ArrayAdapter<>(
                this, android.R.layout.simple_dropdown_item_1line, targetLabels);
        spinnerTargetAccount.setAdapter(targetAdapter);

        if (!targetLabels.isEmpty()) {
            spinnerTargetAccount.setText(targetLabels.get(0), false);
        } else {
            spinnerTargetAccount.setText("", false);
        }
    }

    private void setupCategorySpinner() {
        String[] cats = loadCategoryNames(currentType);
        ArrayAdapter<String> catAdapter = new ArrayAdapter<>(
                this, android.R.layout.simple_dropdown_item_1line, cats);
        spinnerCategory.setAdapter(catAdapter);
        if (cats.length > 0) {
            spinnerCategory.setText(cats[0], false);
        }
    }

    private String[] loadCategoryNames(String type) {
        return db.getCategoryNames(type);
    }

    private void renderFavoritesCarousel() {
        favoritesCarouselContainer.removeAllViews();
        List<FavoriteTransaction> favorites = db.getAllFavoriteTransactions();

        if (favorites.isEmpty()) {
            findViewById(R.id.favoritesSectionContainer).setVisibility(View.GONE);
            return;
        }

        findViewById(R.id.favoritesSectionContainer).setVisibility(View.VISIBLE);

        for (FavoriteTransaction fav : favorites) {
            MaterialCardView cardView = new MaterialCardView(this);
            LinearLayout.LayoutParams cardParams = new LinearLayout.LayoutParams(
                    (int) (150 * getResources().getDisplayMetrics().density),
                    LinearLayout.LayoutParams.WRAP_CONTENT
            );
            cardParams.setMargins(0, 0, (int) (10 * getResources().getDisplayMetrics().density), 0);
            cardView.setLayoutParams(cardParams);
            cardView.setRadius(12f);
            cardView.setCardElevation(1f);
            cardView.setStrokeWidth(1);
            cardView.setStrokeColor(ContextCompat.getColor(this, R.color.line));

            LinearLayout content = new LinearLayout(this);
            content.setOrientation(LinearLayout.VERTICAL);
            content.setPadding(12, 10, 12, 10);

            MaterialTextView titleText = new MaterialTextView(this);
            titleText.setText("⭐ " + fav.getName());
            titleText.setTextSize(14);
            titleText.setTypeface(null, Typeface.BOLD);
            titleText.setTextColor(ContextCompat.getColor(this, R.color.text));
            titleText.setMaxLines(1);

            MaterialTextView amtText = new MaterialTextView(this);
            String sign = "income".equalsIgnoreCase(fav.getType()) ? "+ " : "− ";
            amtText.setText(sign + DB.money(fav.getAmount()));
            amtText.setTextSize(14);
            amtText.setTypeface(null, Typeface.BOLD);
            amtText.setTextColor(ContextCompat.getColor(this, "income".equalsIgnoreCase(fav.getType()) ? R.color.income_green : R.color.expense_red));

            MaterialTextView catText = new MaterialTextView(this);
            catText.setText(fav.getCategory());
            catText.setTextSize(12);
            catText.setTextColor(ContextCompat.getColor(this, R.color.muted));
            catText.setMaxLines(1);

            content.addView(titleText);
            content.addView(amtText);
            content.addView(catText);

            cardView.addView(content);

            cardView.setOnClickListener(v -> applyFavorite(fav));

            favoritesCarouselContainer.addView(cardView);
        }
    }

    private void applyFavoriteById(long favId) {
        FavoriteTransaction fav = db.getFavoriteTransaction(favId);
        if (fav != null) {
            applyFavorite(fav);
        }
    }

    private void applyFavorite(FavoriteTransaction fav) {
        if ("income".equalsIgnoreCase(fav.getType())) {
            toggleType.check(R.id.btnIncome);
            currentType = "income";
        } else {
            toggleType.check(R.id.btnExpense);
            currentType = "expense";
        }

        etAmount.setText(String.format(Locale.US, "%.2f", fav.getAmount()));

        setupCategorySpinner();
        spinnerCategory.setText(fav.getCategory(), false);

        Account targetAcc = db.getAccount(fav.getAccountId());
        if (targetAcc == null) {
            Toast.makeText(this, "⚠️ Счёт из шаблона «" + fav.getAccountName() + "» был удалён. Пожалуйста, выберите существующий счёт.", Toast.LENGTH_LONG).show();
            if (!accountsList.isEmpty()) {
                spinnerAccount.setText(formatAccountDropdownLabel(accountsList.get(0)), false);
            }
        } else {
            spinnerAccount.setText(formatAccountDropdownLabel(targetAcc), false);
        }

        if (fav.getNote() != null) {
            etNote.setText(fav.getNote());
        }

        spinnerSpendingType.setText(fav.getSpendingType(), false);
        selectedDateTimestamp = System.currentTimeMillis();
        etDate.setText(dateFormat.format(new Date(selectedDateTimestamp)));

        Toast.makeText(this, "Применён шаблон «" + fav.getName() + "»", Toast.LENGTH_SHORT).show();
    }

    private void loadTransactionForEdit() {
        Cursor c = db.getTransactionById(editTxId);
        if (c.moveToFirst()) {
            double amount = c.getDouble(1);
            String type = c.getString(2);
            String category = c.getString(3);
            String note = c.getString(4);
            long date = c.getLong(5);
            long accountId = c.getLong(6);
            String spendingType = c.getString(9);
            long targetAccountId = c.getLong(10);

            if ("income".equalsIgnoreCase(type)) {
                toggleType.check(R.id.btnIncome);
                currentType = "income";
            } else if ("transfer".equalsIgnoreCase(type) || "credit_payment".equalsIgnoreCase(type)) {
                toggleType.check(R.id.btnTransfer);
                currentType = "transfer";
            } else {
                toggleType.check(R.id.btnExpense);
                currentType = "expense";
            }

            etAmount.setText(String.format(Locale.US, "%.2f", amount));

            Account acc = db.getAccount(accountId);
            if (acc != null) {
                spinnerAccount.setText(formatAccountDropdownLabel(acc), false);
            }

            if ("transfer".equalsIgnoreCase(type) || "credit_payment".equalsIgnoreCase(type)) {
                setupTargetAccountSpinner();
                Account targetAcc = db.getAccount(targetAccountId);
                if (targetAcc != null) {
                    spinnerTargetAccount.setText(formatAccountDropdownLabel(targetAcc), false);
                }
            } else {
                setupCategorySpinner();
                List<String> editCategories = new ArrayList<>(
                        Arrays.asList(loadCategoryNames(currentType)));
                if (category != null && !editCategories.contains(category)) {
                    editCategories.add(0, category);
                    spinnerCategory.setAdapter(new ArrayAdapter<>(
                            this, android.R.layout.simple_dropdown_item_1line, editCategories));
                }
                spinnerCategory.setText(category, false);
                spinnerSpendingType.setText(spendingType, false);
            }

            etNote.setText(note != null ? note : "");
            selectedDateTimestamp = date;
            etDate.setText(dateFormat.format(new Date(selectedDateTimestamp)));

            originalAmount = amount;
            originalType = type;
            originalCategory = category;
            originalNote = note;
            originalSpendingType = spendingType;
            originalAccountId = accountId;
            originalTargetAccountId = targetAccountId;
            originalDate = date;
        }
        c.close();
    }

    private void saveTransaction() {
        String amountStr = etAmount.getText() != null ? etAmount.getText().toString().replace(',', '.').trim() : "";
        String note = etNote.getText() != null ? etNote.getText().toString().trim() : "";

        if (amountStr.isEmpty()) {
            Toast.makeText(this, "Введите сумму операции", Toast.LENGTH_SHORT).show();
            return;
        }

        double amount = 0;
        try {
            amount = Double.parseDouble(amountStr);
        } catch (Exception ignored) {}

        if (amount <= 0) {
            Toast.makeText(this, "Сумма должна быть больше нуля", Toast.LENGTH_SHORT).show();
            return;
        }

        if ("transfer".equalsIgnoreCase(currentType)) {
            saveTransfer(amount, note);
            return;
        }

        String category = spinnerCategory.getText() != null ? spinnerCategory.getText().toString().trim() : "";
        String accountText = spinnerAccount.getText() != null ? spinnerAccount.getText().toString().trim() : "";
        String spendingType = spinnerSpendingType.getText() != null ? spinnerSpendingType.getText().toString().trim() : "Необходимые";

        long accountId = -1;
        for (Account a : accountsList) {
            String label = formatAccountDropdownLabel(a);
            if (label.equalsIgnoreCase(accountText) || a.getName().equalsIgnoreCase(accountText) || accountText.startsWith(a.getName())) {
                accountId = a.getId();
                break;
            }
        }

        if (accountId == -1) {
            accountId = db.getDefaultAccountId();
        }

        Account selectedAcc = db.getAccount(accountId);
        if ("expense".equalsIgnoreCase(currentType) && selectedAcc != null && selectedAcc.isCreditCard()) {
            if (amount > selectedAcc.getAvailableCredit()) {
                Toast.makeText(this, "Недостаточно доступного кредитного лимита. Доступно: " + DB.money(selectedAcc.getAvailableCredit()), Toast.LENGTH_LONG).show();
                return;
            }
        }

        if ("expense".equalsIgnoreCase(currentType)) {
            db.learnUserClassificationRule(category, spendingType);
        }

        final String finalType = currentType;
        final String finalCategory = category;
        final String finalNote = note;
        final String finalSpendingType = spendingType;
        final long finalAccountId = accountId;
        final double finalAmount = amount;
        final long finalDate = selectedDateTimestamp;

        if (editTxId > 0) {
            if (onlyNoteChanged(finalAmount, finalAccountId, finalCategory, finalSpendingType)) {
                final long oldId = editTxId;
                runAsync(() -> syncRepository.updateTransaction(oldId, finalAmount, finalType,
                                finalCategory, finalNote, finalAccountId, 0, finalDate, finalSpendingType),
                        "Операция обновлена");
            } else {
                final long oldId = editTxId;
                runAsync(() -> {
                    syncRepository.voidTransaction(oldId);
                    syncRepository.createTransaction(finalAmount, finalType, finalCategory,
                            finalNote, finalAccountId, finalDate, finalSpendingType);
                }, "Операция обновлена");
            }
        } else {
            runAsync(() -> syncRepository.createTransaction(finalAmount, finalType, finalCategory,
                    finalNote, finalAccountId, finalDate, finalSpendingType), "Операция сохранена");
        }
    }

    private boolean onlyNoteChanged(double amount, long accountId, String category, String spendingType) {
        return Math.abs(amount - originalAmount) < 0.0001
                && currentType.equals(originalType)
                && accountId == originalAccountId
                && selectedDateTimestamp == originalDate
                && category.equals(originalCategory != null ? originalCategory : "")
                && spendingType.equals(originalSpendingType != null ? originalSpendingType : "");
    }

    private void saveTransfer(double amount, String note) {
        String sourceAccountText = spinnerAccount.getText() != null ? spinnerAccount.getText().toString().trim() : "";
        String targetText = spinnerTargetAccount.getText() != null ? spinnerTargetAccount.getText().toString().trim() : "";

        long sourceAccountId = -1;
        for (Account a : accountsList) {
            String label = formatAccountDropdownLabel(a);
            if (label.equalsIgnoreCase(sourceAccountText) || a.getName().equalsIgnoreCase(sourceAccountText) || sourceAccountText.startsWith(a.getName())) {
                sourceAccountId = a.getId();
                break;
            }
        }

        long targetAccountId = -1;
        for (Account a : filteredTargetAccounts) {
            String label = formatAccountDropdownLabel(a);
            if (label.equalsIgnoreCase(targetText) || a.getName().equalsIgnoreCase(targetText) || targetText.startsWith(a.getName())) {
                targetAccountId = a.getId();
                break;
            }
        }

        if (sourceAccountId <= 0 || targetAccountId <= 0) {
            Toast.makeText(this, "Выберите счёта отправителя и получателя", Toast.LENGTH_SHORT).show();
            return;
        }

        if (sourceAccountId == targetAccountId) {
            Toast.makeText(this, "Выберите другой счёт получателя", Toast.LENGTH_SHORT).show();
            return;
        }

        Account sourceAcc = db.getAccount(sourceAccountId);
        Account targetAcc = db.getAccount(targetAccountId);

        if (sourceAcc == null || targetAcc == null) {
            Toast.makeText(this, "Счёт не найден", Toast.LENGTH_SHORT).show();
            return;
        }

        if (sourceAcc.isCreditCard()) {
            Toast.makeText(this, "Перевод с кредитной карты на другой счёт недоступен", Toast.LENGTH_LONG).show();
            return;
        }

        if (amount > sourceAcc.getBalance() + 0.001) {
            Toast.makeText(this, "Недостаточно средств на счёте «" + sourceAcc.getName() + "»", Toast.LENGTH_LONG).show();
            return;
        }

        if (targetAcc.isCreditCard()) {
            if (amount > targetAcc.getUsedCredit() + 0.01) {
                Toast.makeText(this, "Сумма погашения не может превышать текущую задолженность (" + DB.money(targetAcc.getUsedCredit()) + ")", Toast.LENGTH_LONG).show();
                return;
            }
        }

        final long finalSource = sourceAccountId;
        final long finalTarget = targetAccountId;
        final double finalAmount = amount;
        final String finalNote = note;
        final long finalDate = selectedDateTimestamp;
        final boolean targetIsCredit = targetAcc.isCreditCard();

        if (editTxId > 0) {
            boolean same = Math.abs(amount - originalAmount) < 0.0001
                    && sourceAccountId == originalAccountId
                    && targetAccountId == originalTargetAccountId
                    && selectedDateTimestamp == originalDate;
            if (same) {
                final long oldId = editTxId;
                final String finalTxType = originalType != null ? originalType
                        : (targetIsCredit ? "credit_payment" : "transfer");
                final String finalCategory = originalCategory != null ? originalCategory
                        : (targetIsCredit ? "Кредитная карта" : "Перевод");
                runAsync(() -> syncRepository.updateTransaction(oldId, finalAmount, finalTxType,
                                finalCategory, finalNote, finalSource, finalTarget, finalDate, "necessary"),
                        "Перевод обновлён");
            } else {
                final long oldId = editTxId;
                runAsync(() -> {
                    syncRepository.voidTransaction(oldId);
                    createTransferOrPayment(finalAmount, finalSource, finalTarget, finalNote, finalDate, targetIsCredit);
                }, "Перевод обновлён");
            }
        } else {
            runAsync(() -> createTransferOrPayment(finalAmount, finalSource, finalTarget,
                    finalNote, finalDate, targetIsCredit), "Перевод выполнен!");
        }
    }

    private void createTransferOrPayment(double amount, long sourceAccountId, long targetAccountId,
                                         String note, long dateTimestamp, boolean targetIsCredit) {
        if (targetIsCredit) {
            syncRepository.createCreditPayment(amount, sourceAccountId, targetAccountId, note, dateTimestamp);
        } else {
            syncRepository.createTransfer(amount, sourceAccountId, targetAccountId, note, dateTimestamp);
        }
    }

    private void runAsync(Runnable action, String successMessage) {
        btnSave.setEnabled(false);
        new Thread(() -> {
            try {
                action.run();
                runOnUiThread(() -> {
                    btnSave.setEnabled(true);
                    Toast.makeText(this, successMessage, Toast.LENGTH_SHORT).show();
                    finish();
                });
            } catch (Exception e) {
                runOnUiThread(() -> {
                    btnSave.setEnabled(true);
                    String message = e.getMessage();
                    if (message == null || message.trim().isEmpty()) {
                        message = "Не удалось выполнить операцию";
                    }
                    Toast.makeText(this, message, Toast.LENGTH_LONG).show();
                });
            }
        }).start();
    }

    private void saveAsFavoriteDialog() {
        String amountStr = etAmount.getText() != null ? etAmount.getText().toString().replace(',', '.').trim() : "";
        String category = spinnerCategory.getText() != null ? spinnerCategory.getText().toString().trim() : "";
        String accountText = spinnerAccount.getText() != null ? spinnerAccount.getText().toString().trim() : "";
        String note = etNote.getText() != null ? etNote.getText().toString().trim() : "";
        String spendingType = spinnerSpendingType.getText() != null ? spinnerSpendingType.getText().toString().trim() : "Необходимые";

        double amount = 0;
        try {
            if (!amountStr.isEmpty()) amount = Double.parseDouble(amountStr);
        } catch (Exception ignored) {}

        long accountId = -1;
        for (Account a : accountsList) {
            String label = formatAccountDropdownLabel(a);
            if (label.equalsIgnoreCase(accountText) || a.getName().equalsIgnoreCase(accountText) || accountText.startsWith(a.getName())) {
                accountId = a.getId();
                break;
            }
        }
        if (accountId == -1) accountId = db.getDefaultAccountId();

        AlertDialog.Builder builder = new AlertDialog.Builder(this);
        builder.setTitle("Сохранить в избранные шаблоны");

        final EditText input = new EditText(this);
        input.setHint("Название шаблона (например, Кофе)");
        input.setText(category);
        builder.setView(input);

        final double finalAmount = amount;
        final long finalAccountId = accountId;

        builder.setPositiveButton("Сохранить", (dialog, which) -> {
            String favName = input.getText().toString().trim();
            if (favName.isEmpty()) {
                Toast.makeText(this, "Введите название шаблона", Toast.LENGTH_SHORT).show();
                return;
            }

            if (db.isDuplicateFavorite(favName)) {
                Toast.makeText(this, "Шаблон с таким названием уже существует", Toast.LENGTH_SHORT).show();
                return;
            }

            final String finalFavName = favName;
            final String finalType = currentType;
            final String finalCategory = category;
            final String finalNote = note;
            final String finalSpendingType = spendingType;
            new Thread(() -> {
                try {
                    syncRepository.createFavorite(finalFavName, finalAmount, finalType,
                            finalCategory, finalAccountId, finalNote, finalSpendingType);
                    runOnUiThread(() -> {
                        Toast.makeText(this, "Шаблон «" + finalFavName + "» сохранён в избранное!", Toast.LENGTH_SHORT).show();
                        renderFavoritesCarousel();
                    });
                } catch (Exception e) {
                    runOnUiThread(() -> {
                        String message = e.getMessage();
                        Toast.makeText(this,
                                message == null || message.trim().isEmpty()
                                        ? "Не удалось сохранить шаблон" : message,
                                Toast.LENGTH_LONG).show();
                    });
                }
            }).start();
        });

        builder.setNegativeButton("Отмена", null);
        builder.show();
    }

    private void confirmDelete() {
        new AlertDialog.Builder(this)
                .setTitle("Удалить операцию")
                .setMessage("Вы уверены, что хотите удалить эту операцию?")
                .setPositiveButton("Удалить", (dialog, which) -> {
                    final long oldId = editTxId;
                    runAsync(() -> syncRepository.deleteTransaction(oldId), "Операция удалена");
                })
                .setNegativeButton("Отмена", null)
                .show();
    }
}
