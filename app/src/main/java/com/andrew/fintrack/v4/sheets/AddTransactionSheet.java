package com.andrew.fintrack.v4.sheets;

import android.app.Activity;
import android.content.Context;
import android.database.Cursor;
import android.graphics.Color;
import android.os.Bundle;
import android.view.HapticFeedbackConstants;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.view.inputmethod.InputMethodManager;
import android.widget.ArrayAdapter;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.andrew.fintrack.v4.util.FormatUtil;
import com.andrew.fintrack.Account;
import com.andrew.fintrack.DB;
import com.andrew.fintrack.R;
import com.andrew.fintrack.sync.SyncRepository;
import com.google.android.material.bottomsheet.BottomSheetBehavior;
import com.google.android.material.bottomsheet.BottomSheetDialogFragment;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.button.MaterialButtonToggleGroup;
import com.google.android.material.chip.Chip;
import com.google.android.material.chip.ChipGroup;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.datepicker.MaterialDatePicker;
import com.google.android.material.textfield.MaterialAutoCompleteTextView;
import com.google.android.material.textfield.TextInputEditText;
import com.google.android.material.textfield.TextInputLayout;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.TimeZone;

/**
 * Stage 3a add-operation sheet. It reuses the existing {@link SyncRepository}
 * and {@link DB} APIs; no financial rules live here beyond input validation.
 */
public final class AddTransactionSheet extends BottomSheetDialogFragment {
    public static final String TAG = "AddTransactionSheet";
    public static final String RESULT_KEY = "v4_transaction_saved";
    private static final String ARG_EDIT_TX_ID = "edit_tx_id";

    private final SimpleDateFormat dateFormat =
            new SimpleDateFormat("dd.MM.yyyy", Locale.getDefault());
    private final List<Account> accounts = new ArrayList<>();
    private final StringBuilder amountRaw = new StringBuilder();

    private SyncRepository syncRepository;
    private TextView titleView;
    private MaterialButtonToggleGroup typeToggle;
    private MaterialButton transferButton;
    private TextInputLayout amountLayout;
    private TextInputEditText amountInput;
    private TextInputLayout accountLayout;
    private MaterialAutoCompleteTextView accountDropdown;
    private View transferSection;
    private TextInputLayout fromAccountLayout;
    private TextInputLayout toAccountLayout;
    private MaterialAutoCompleteTextView fromAccountDropdown;
    private MaterialAutoCompleteTextView toAccountDropdown;
    private View categorySection;
    private ChipGroup categoryChips;
    private View classificationSection;
    private ChipGroup classificationChips;
    private TextInputLayout dateLayout;
    private TextInputEditText dateInput;
    private TextInputEditText noteInput;
    private MaterialButton saveButton;

    private String currentType = "expense";
    private long selectedAccountId = -1;
    private long fromAccountId = -1;
    private long toAccountId = -1;
    private long selectedDateTimestamp;
    private boolean transferInitialized;
    private boolean saving;
    private long editTxId = -1;
    private boolean binding;
    private String pendingCategory;
    private String pendingSpendingType;

    public static AddTransactionSheet newInstanceForEdit(long txId) {
        AddTransactionSheet sheet = new AddTransactionSheet();
        Bundle args = new Bundle();
        args.putLong(ARG_EDIT_TX_ID, txId);
        sheet.setArguments(args);
        return sheet;
    }

    private boolean isEditMode() {
        return editTxId > 0;
    }

    @Override
    public void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setCancelable(true);
        editTxId = getArguments() == null ? -1 : getArguments().getLong(ARG_EDIT_TX_ID, -1);
        Calendar today = Calendar.getInstance();
        today.set(Calendar.HOUR_OF_DAY, 12);
        today.set(Calendar.MINUTE, 0);
        today.set(Calendar.SECOND, 0);
        today.set(Calendar.MILLISECOND, 0);
        selectedDateTimestamp = today.getTimeInMillis();
    }

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        return inflater.inflate(R.layout.bottom_sheet_add_transaction, container, false);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        titleView = view.findViewById(R.id.sheetTitle);
        typeToggle = view.findViewById(R.id.typeToggle);
        transferButton = view.findViewById(R.id.btnTransfer);
        amountLayout = view.findViewById(R.id.amountLayout);
        amountInput = view.findViewById(R.id.amountInput);
        accountLayout = view.findViewById(R.id.accountLayout);
        accountDropdown = view.findViewById(R.id.accountDropdown);
        transferSection = view.findViewById(R.id.transferSection);
        fromAccountLayout = view.findViewById(R.id.fromAccountLayout);
        toAccountLayout = view.findViewById(R.id.toAccountLayout);
        fromAccountDropdown = view.findViewById(R.id.fromAccountDropdown);
        toAccountDropdown = view.findViewById(R.id.toAccountDropdown);
        categorySection = view.findViewById(R.id.categorySection);
        categoryChips = view.findViewById(R.id.categoryChips);
        classificationSection = view.findViewById(R.id.classificationSection);
        classificationChips = view.findViewById(R.id.classificationChips);
        dateLayout = view.findViewById(R.id.dateLayout);
        dateInput = view.findViewById(R.id.dateInput);
        noteInput = view.findViewById(R.id.noteInput);
        saveButton = view.findViewById(R.id.saveButton);

        syncRepository = SyncRepository.getInstance(requireContext());
        loadAccounts();
        setupAccountDropdowns();
        setupClassificationChips();
        setupDateField();
        setupKeypad(view);
        renderAmount();

        typeToggle.addOnButtonCheckedListener((group, checkedId, isChecked) -> {
            if (!isChecked) {
                return;
            }
            if (!binding) {
                pendingCategory = null;
                pendingSpendingType = null;
            }
            if (checkedId == R.id.btnIncome) {
                currentType = "income";
            } else if (checkedId == R.id.btnTransfer) {
                currentType = "transfer";
            } else {
                currentType = "expense";
            }
            renderType();
        });

        saveButton.setOnClickListener(v -> submit());
        if (isEditMode()) {
            bindExistingTransaction();
        } else {
            renderType();
        }
    }

    @Override
    public void onStart() {
        super.onStart();
        if (getDialog() == null || getDialog().getWindow() == null) {
            return;
        }
        Window window = getDialog().getWindow();
        window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        View sheet = window.findViewById(com.google.android.material.R.id.design_bottom_sheet);
        if (sheet != null) {
            sheet.setBackgroundColor(Color.TRANSPARENT);
            BottomSheetBehavior<View> behavior = BottomSheetBehavior.from(sheet);
            behavior.setState(BottomSheetBehavior.STATE_EXPANDED);
            behavior.setSkipCollapsed(true);
        }
    }

    private void loadAccounts() {
        Context context = requireContext().getApplicationContext();
        DB db = new DB(context);
        try {
            accounts.clear();
            accounts.addAll(db.getAllAccounts());
        } finally {
            db.close();
        }
    }

    private static final int PICKER_ACCOUNT = 1;
    private static final int PICKER_FROM = 2;
    private static final int PICKER_TO = 3;

    private void bindExistingTransaction() {
        DB db = new DB(requireContext().getApplicationContext());
        Cursor cursor = null;
        try {
            cursor = db.getTransactionById(editTxId);
            if (cursor == null || !cursor.moveToFirst()) {
                Toast.makeText(requireContext(), "Операция не найдена", Toast.LENGTH_SHORT).show();
                dismissAllowingStateLoss();
                return;
            }
            double amount = cursor.getDouble(1);
            String type = cursor.getString(2);
            String category = cursor.getString(3);
            String note = cursor.getString(4);
            long date = cursor.getLong(5);
            long accountId = cursor.getLong(6);
            String spendingType = cursor.getString(9);

            if (!"expense".equals(type) && !"income".equals(type)) {
                Toast.makeText(requireContext(),
                        "Составную операцию нельзя редактировать", Toast.LENGTH_SHORT).show();
                dismissAllowingStateLoss();
                return;
            }

            titleView.setText("Редактировать операцию");
            saveButton.setText("Сохранить");
            transferButton.setVisibility(View.GONE);

            currentType = type;
            selectedAccountId = accountId;
            selectedDateTimestamp = date;
            replaceAmountRaw(rawAmountFrom(amount));
            dateInput.setText(dateFormat.format(new Date(date)));
            noteInput.setText(note == null ? "" : note);
            pendingCategory = category;
            pendingSpendingType = spendingType;

            Account account = findAccount(accountId);
            if (account != null) {
                accountDropdown.setText(accountLabel(account), false);
            }

            binding = true;
            typeToggle.check("income".equals(type) ? R.id.btnIncome : R.id.btnExpense);
            binding = false;
            renderType();
        } finally {
            if (cursor != null) {
                cursor.close();
            }
            db.close();
        }
    }

    private static String rawAmountFrom(double amount) {
        long minor = Math.round(Math.abs(amount) * 100);
        long units = minor / 100;
        long cents = minor % 100;
        if (cents == 0) {
            return String.valueOf(units);
        }
        return units + "," + String.format(Locale.US, "%02d", cents);
    }

    private void setupAccountDropdowns() {
        accountDropdown.setAdapter(accountAdapter());
        accountDropdown.setOnClickListener(v -> showAccountPicker(PICKER_ACCOUNT, "Счёт"));
        accountLayout.setEndIconOnClickListener(v -> showAccountPicker(PICKER_ACCOUNT, "Счёт"));

        fromAccountDropdown.setAdapter(accountAdapter());
        fromAccountDropdown.setOnClickListener(v -> showAccountPicker(PICKER_FROM, "Со счёта"));
        fromAccountLayout.setEndIconOnClickListener(v -> showAccountPicker(PICKER_FROM, "Со счёта"));

        toAccountDropdown.setAdapter(accountAdapter());
        toAccountDropdown.setOnClickListener(v -> showAccountPicker(PICKER_TO, "На счёт"));
        toAccountLayout.setEndIconOnClickListener(v -> showAccountPicker(PICKER_TO, "На счёт"));
    }

    private void showAccountPicker(int target, String title) {
        if (accounts.isEmpty()) {
            Toast.makeText(requireContext(), "Нет доступных счетов", Toast.LENGTH_SHORT).show();
            return;
        }
        String[] labels = accountLabels().toArray(new String[0]);
        new MaterialAlertDialogBuilder(requireContext())
                .setTitle(title)
                .setItems(labels, (dialog, which) -> {
                    if (which >= 0 && which < accounts.size()) {
                        selectAccount(target, accounts.get(which));
                    }
                })
                .show();
    }

    private void selectAccount(int target, Account account) {
        if (target == PICKER_FROM) {
            selectFromAccount(account);
        } else if (target == PICKER_TO) {
            selectToAccount(account);
        } else {
            selectAccount(account);
        }
    }

    private ArrayAdapter<String> accountAdapter() {
        ArrayAdapter<String> adapter = new ArrayAdapter<>(requireContext(),
                android.R.layout.simple_dropdown_item_1line, accountLabels());
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        return adapter;
    }

    private List<String> accountLabels() {
        List<String> labels = new ArrayList<>();
        for (Account account : accounts) {
            labels.add(accountLabel(account));
        }
        return labels;
    }

    private String accountLabel(Account account) {
        if (account.isCreditCard()) {
            return account.getName() + " · долг " + FormatUtil.money(account.getUsedCredit());
        }
        return account.getName() + " · " + FormatUtil.money(account.getBalance());
    }

    private void setupClassificationChips() {
        addChips(classificationChips, DB.SPENDING_TYPES);
    }

    private void setupDateField() {
        dateInput.setText(dateFormat.format(new Date(selectedDateTimestamp)));
        dateInput.setOnClickListener(v -> showDatePicker());
        dateLayout.setEndIconOnClickListener(v -> showDatePicker());
    }

    private void showDatePicker() {
        MaterialDatePicker<Long> picker = MaterialDatePicker.Builder.datePicker()
                .setTitleText("Дата операции")
                .setSelection(MaterialDatePicker.todayInUtcMilliseconds())
                .build();
        picker.addOnPositiveButtonClickListener(selection -> {
            if (selection == null) {
                return;
            }
            Calendar utc = Calendar.getInstance(TimeZone.getTimeZone("UTC"));
            utc.setTimeInMillis(selection);
            Calendar local = Calendar.getInstance();
            local.clear();
            local.set(utc.get(Calendar.YEAR), utc.get(Calendar.MONTH),
                    utc.get(Calendar.DAY_OF_MONTH), 12, 0, 0);
            selectedDateTimestamp = local.getTimeInMillis();
            dateInput.setText(dateFormat.format(new Date(selectedDateTimestamp)));
            dateLayout.setError(null);
        });
        picker.show(getChildFragmentManager(), "operation_date");
    }

    private void setupKeypad(View root) {
        amountInput.setShowSoftInputOnFocus(false);
        int[] keyIds = {
                R.id.key1, R.id.key2, R.id.key3,
                R.id.key4, R.id.key5, R.id.key6,
                R.id.key7, R.id.key8, R.id.key9
        };
        char[] keyValues = {'1', '2', '3', '4', '5', '6', '7', '8', '9'};
        for (int i = 0; i < keyIds.length; i++) {
            final char digit = keyValues[i];
            View key = root.findViewById(keyIds[i]);
            key.setOnClickListener(v -> handleKey(v, () -> appendAmountDigit(digit)));
        }
        root.findViewById(R.id.key0).setOnClickListener(
                v -> handleKey(v, () -> appendAmountDigit('0')));
        root.findViewById(R.id.keyComma).setOnClickListener(
                v -> handleKey(v, this::appendAmountComma));
        root.findViewById(R.id.keyBackspace).setOnClickListener(
                v -> handleKey(v, this::backspaceAmount));
    }

    private void handleKey(View source, Runnable action) {
        hideSystemKeyboard();
        source.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
        amountLayout.setError(null);
        action.run();
    }

    private void appendAmountDigit(char digit) {
        replaceAmountRaw(AmountParser.appendDigit(amountRaw.toString(), digit));
    }

    private void appendAmountComma() {
        replaceAmountRaw(AmountParser.appendComma(amountRaw.toString()));
    }

    private void backspaceAmount() {
        replaceAmountRaw(AmountParser.backspace(amountRaw.toString()));
    }

    private void replaceAmountRaw(String value) {
        amountRaw.setLength(0);
        amountRaw.append(value);
        renderAmount();
    }

    private void renderAmount() {
        amountInput.setText(AmountParser.format(amountRaw.toString()));
    }

    private void hideSystemKeyboard() {
        if (getDialog() == null) {
            return;
        }
        View focus = getDialog().getCurrentFocus();
        if (focus == null) {
            return;
        }
        InputMethodManager inputMethodManager = (InputMethodManager)
                requireContext().getSystemService(Context.INPUT_METHOD_SERVICE);
        if (inputMethodManager != null) {
            inputMethodManager.hideSoftInputFromWindow(focus.getWindowToken(), 0);
        }
        focus.clearFocus();
    }

    private void renderType() {
        boolean transfer = "transfer".equals(currentType);
        boolean expense = "expense".equals(currentType);

        accountLayout.setVisibility(transfer ? View.GONE : View.VISIBLE);
        transferSection.setVisibility(transfer ? View.VISIBLE : View.GONE);
        categorySection.setVisibility(transfer ? View.GONE : View.VISIBLE);
        classificationSection.setVisibility(expense ? View.VISIBLE : View.GONE);

        if (transfer) {
            if (!transferInitialized) {
                initTransferAccounts();
                transferInitialized = true;
            }
            return;
        }

        addChips(categoryChips, categoryNames(expense), pendingCategory);
        if (expense && pendingSpendingType != null) {
            selectChip(classificationChips, pendingSpendingType);
        }
        if (selectedAccountId <= 0 && !accounts.isEmpty()) {
            selectAccount(accounts.get(0));
        }
    }

    private void initTransferAccounts() {
        if (accounts.isEmpty()) {
            return;
        }
        selectFromAccount(accounts.get(0));
        if (accounts.size() > 1) {
            selectToAccount(accounts.get(1));
        }
    }

    private void selectAccount(Account account) {
        selectedAccountId = account.getId();
        accountDropdown.setText(accountLabel(account), false);
    }

    private void selectFromAccount(Account account) {
        fromAccountId = account.getId();
        fromAccountDropdown.setText(accountLabel(account), false);
    }

    private void selectToAccount(Account account) {
        toAccountId = account.getId();
        toAccountDropdown.setText(accountLabel(account), false);
    }

    private String[] categoryNames(boolean expense) {
        DB local = new DB(requireContext().getApplicationContext());
        try {
            return local.getCategoryNames(expense ? "expense" : "income");
        } finally {
            local.close();
        }
    }

    private void addChips(ChipGroup group, String[] values) {
        addChips(group, values, null);
    }

    private void addChips(ChipGroup group, String[] values, @Nullable String selected) {
        group.removeAllViews();
        LayoutInflater inflater = LayoutInflater.from(requireContext());
        for (String value : values) {
            Chip chip = (Chip) inflater.inflate(R.layout.item_choice_chip, group, false);
            chip.setId(View.generateViewId());
            chip.setText(value);
            group.addView(chip);
        }
        if (selected != null && !selected.trim().isEmpty()) {
            if (selectChip(group, selected)) {
                return;
            }
            // Preserve the category of an old operation even if it was deleted
            // from the editor; saving without changes must not lose it.
            Chip legacy = (Chip) inflater.inflate(R.layout.item_choice_chip, group, false);
            legacy.setId(View.generateViewId());
            legacy.setText(selected);
            group.addView(legacy);
            group.check(legacy.getId());
            return;
        }
        if (group.getChildCount() > 0) {
            group.check(group.getChildAt(0).getId());
        }
    }

    private boolean selectChip(ChipGroup group, String value) {
        for (int i = 0; i < group.getChildCount(); i++) {
            View child = group.getChildAt(i);
            if (child instanceof Chip && value.contentEquals(((Chip) child).getText())) {
                group.check(child.getId());
                return true;
            }
        }
        return false;
    }

    @Nullable
    private String checkedChipText(ChipGroup group) {
        int checkedId = group.getCheckedChipId();
        if (checkedId == View.NO_ID) {
            return null;
        }
        View checked = group.findViewById(checkedId);
        if (!(checked instanceof Chip)) {
            return null;
        }
        return ((Chip) checked).getText().toString();
    }

    private void submit() {
        if (saving) {
            return;
        }
        amountLayout.setError(null);
        accountLayout.setError(null);
        fromAccountLayout.setError(null);
        toAccountLayout.setError(null);

        long amountMinor = AmountParser.parseMinor(amountRaw.toString());
        if (amountMinor <= 0) {
            amountLayout.setError("Введите сумму больше нуля");
            return;
        }
        double amount = AmountParser.toAmount(amountMinor);

        String note = textOf(noteInput);
        if ("transfer".equals(currentType)) {
            submitTransfer(amount, note);
        } else {
            submitSimple(amount, note);
        }
    }

    private void submitSimple(double amount, String note) {
        long accountId = resolveAccountId(accountDropdown, selectedAccountId);
        if (accountId <= 0) {
            accountLayout.setError("Выберите счёт");
            return;
        }

        String category = checkedChipText(categoryChips);
        if (category == null || category.isEmpty()) {
            Toast.makeText(requireContext(), "Выберите категорию", Toast.LENGTH_SHORT).show();
            return;
        }

        String spendingType = "expense".equals(currentType)
                ? checkedChipText(classificationChips)
                : DB.SPENDING_TYPES[0];
        if (spendingType == null || spendingType.isEmpty()) {
            spendingType = DB.SPENDING_TYPES[0];
        }

        Account account = findAccount(accountId);
        if (!isEditMode() && account != null && account.isCreditCard()
                && "expense".equals(currentType)
                && amount > account.getAvailableCredit()) {
            Toast.makeText(requireContext(),
                    "Недостаточно кредитного лимита. Доступно: "
                            + FormatUtil.money(account.getAvailableCredit()),
                    Toast.LENGTH_LONG).show();
            return;
        }

        final String type = currentType;
        final String finalCategory = category;
        final String finalSpendingType = spendingType;
        final long finalAccountId = accountId;
        final long finalDate = selectedDateTimestamp;
        final String finalNote = note;
        beginSaving();

        Context context = requireContext().getApplicationContext();
        new Thread(() -> {
            try {
                if ("expense".equals(type)) {
                    DB learningDb = new DB(context);
                    try {
                        learningDb.learnUserClassificationRule(finalCategory, finalSpendingType);
                    } finally {
                        learningDb.close();
                    }
                }
                if (isEditMode()) {
                    syncRepository.updateTransaction(editTxId, amount, type, finalCategory,
                            finalNote, finalAccountId, 0, finalDate, finalSpendingType);
                } else {
                    syncRepository.createTransaction(amount, type, finalCategory, finalNote,
                            finalAccountId, finalDate, finalSpendingType);
                }
                postSuccess(isEditMode() ? "Операция обновлена"
                        : "expense".equals(type) ? "Расход сохранён"
                        : "income".equals(type) ? "Доход сохранён" : "Операция сохранена");
            } catch (Exception error) {
                postFailure(readableError(error));
            }
        }, "add-transaction-sheet").start();
    }

    private void submitTransfer(double amount, String note) {
        long fromId = resolveAccountId(fromAccountDropdown, fromAccountId);
        long toId = resolveAccountId(toAccountDropdown, toAccountId);

        if (fromId <= 0) {
            fromAccountLayout.setError("Выберите счёт списания");
            return;
        }
        if (toId <= 0) {
            toAccountLayout.setError("Выберите счёт зачисления");
            return;
        }
        if (!AddTransactionValidator.isValidTransfer(fromId, toId)) {
            toAccountLayout.setError("Выберите другой счёт получателя");
            return;
        }

        Account from = findAccount(fromId);
        Account to = findAccount(toId);
        if (from == null || to == null) {
            Toast.makeText(requireContext(), "Счёт не найден", Toast.LENGTH_SHORT).show();
            return;
        }
        if (from.isCreditCard()) {
            Toast.makeText(requireContext(),
                    "Перевод с кредитной карты недоступен", Toast.LENGTH_LONG).show();
            return;
        }
        if (amount > from.getAvailableCredit() + 0.001) {
            Toast.makeText(requireContext(),
                    "Недостаточно средств на счёте «" + from.getName() + "»",
                    Toast.LENGTH_LONG).show();
            return;
        }
        if (to.isCreditCard() && amount > to.getUsedCredit() + 0.01) {
            Toast.makeText(requireContext(),
                    "Сумма больше задолженности по кредитной карте ("
                            + FormatUtil.money(to.getUsedCredit()) + ")",
                    Toast.LENGTH_LONG).show();
            return;
        }

        final long finalFrom = fromId;
        final long finalTo = toId;
        final long finalDate = selectedDateTimestamp;
        final String finalNote = note;
        final boolean creditPayment = to.isCreditCard();
        beginSaving();

        new Thread(() -> {
            try {
                if (creditPayment) {
                    syncRepository.createCreditPayment(amount, finalFrom, finalTo, finalNote, finalDate);
                    postSuccess("Погашение кредитной карты сохранено");
                } else {
                    syncRepository.createTransfer(amount, finalFrom, finalTo, finalNote, finalDate);
                    postSuccess("Перевод сохранён");
                }
            } catch (Exception error) {
                postFailure(readableError(error));
            }
        }, "add-transfer-sheet").start();
    }

    private long resolveAccountId(MaterialAutoCompleteTextView dropdown, long fallbackId) {
        String text = textOf(dropdown);
        if (text.isEmpty()) {
            return -1;
        }
        Account fallback = findAccount(fallbackId);
        if (fallback != null && accountLabel(fallback).equals(text)) {
            return fallbackId;
        }
        for (Account account : accounts) {
            if (accountLabel(account).equals(text)) {
                return account.getId();
            }
        }
        return -1;
    }

    @Nullable
    private Account findAccount(long id) {
        for (Account account : accounts) {
            if (account.getId() == id) {
                return account;
            }
        }
        return null;
    }

    private void beginSaving() {
        saving = true;
        saveButton.setEnabled(false);
        saveButton.setText("Сохранение…");
    }

    private void postSuccess(String message) {
        post(() -> {
            Toast.makeText(requireContext(), message, Toast.LENGTH_SHORT).show();
            Bundle result = new Bundle();
            result.putLong("transaction_id", isEditMode() ? editTxId : -1);
            String key = isEditMode()
                    ? TransactionDetailsDialog.RESULT_KEY : RESULT_KEY;
            getParentFragmentManager().setFragmentResult(key, result);
            dismissAllowingStateLoss();
        });
    }

    private void postFailure(String message) {
        post(() -> {
            saving = false;
            saveButton.setEnabled(true);
            saveButton.setText(isEditMode() ? "Сохранить" : "Сохранить операцию");
            Toast.makeText(requireContext(), message, Toast.LENGTH_LONG).show();
        });
    }

    private void post(Runnable action) {
        Activity activity = getActivity();
        if (activity == null) {
            return;
        }
        activity.runOnUiThread(() -> {
            if (isAdded()) {
                action.run();
            }
        });
    }

    private String readableError(Exception error) {
        String message = error.getMessage();
        if (message == null || message.trim().isEmpty()) {
            return "Не удалось сохранить операцию";
        }
        if (message.contains("Transfer failed")) {
            return "Не удалось выполнить перевод: проверьте счёт и сумму";
        }
        if (message.contains("Credit payment failed")) {
            return "Не удалось погасить кредитную карту";
        }
        if (message.contains("Unable to create transaction")) {
            return "Не удалось создать операцию";
        }
        return message;
    }

    private String textOf(TextView view) {
        return view.getText() == null ? "" : view.getText().toString().trim();
    }
}
