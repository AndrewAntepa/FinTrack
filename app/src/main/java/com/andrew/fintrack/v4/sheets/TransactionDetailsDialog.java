package com.andrew.fintrack.v4.sheets;

import android.app.Activity;
import android.database.Cursor;
import android.graphics.Color;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;

import com.andrew.fintrack.DB;
import com.andrew.fintrack.R;
import com.andrew.fintrack.sync.SyncRepository;
import com.andrew.fintrack.v4.util.FormatUtil;
import com.google.android.material.bottomsheet.BottomSheetBehavior;
import com.google.android.material.bottomsheet.BottomSheetDialogFragment;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;

/**
 * Read-only transaction details with full edit and delete for simple
 * expense/income rows. Composite operations stay immutable.
 */
public final class TransactionDetailsDialog extends BottomSheetDialogFragment {
    public static final String TAG = "TransactionDetailsDialog";
    public static final String RESULT_KEY = "v4_transaction_changed";

    private static final String ARG_TRANSACTION_ID = "transaction_id";

    private long transactionId;
    private SyncRepository syncRepository;
    private boolean running;
    private String transactionType = "";

    private TextView amountView;
    private TextView typeView;
    private TextView categoryView;
    private TextView accountView;
    private TextView dateView;
    private TextView spendingView;
    private TextView noteView;
    private View spendingRow;
    private View immutableHint;
    private MaterialButton editNoteButton;
    private MaterialButton deleteButton;

    public static TransactionDetailsDialog newInstance(long transactionId) {
        TransactionDetailsDialog dialog = new TransactionDetailsDialog();
        Bundle args = new Bundle();
        args.putLong(ARG_TRANSACTION_ID, transactionId);
        dialog.setArguments(args);
        return dialog;
    }

    @Override
    public void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setCancelable(true);
        transactionId = getArguments() == null
                ? -1 : getArguments().getLong(ARG_TRANSACTION_ID, -1);
    }

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        return inflater.inflate(R.layout.dialog_transaction_details, container, false);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        amountView = view.findViewById(R.id.detailsAmount);
        typeView = view.findViewById(R.id.detailsType);
        categoryView = view.findViewById(R.id.detailsCategoryValue);
        accountView = view.findViewById(R.id.detailsAccountValue);
        dateView = view.findViewById(R.id.detailsDateValue);
        spendingView = view.findViewById(R.id.detailsSpendingValue);
        noteView = view.findViewById(R.id.detailsNoteValue);
        spendingRow = view.findViewById(R.id.detailsSpendingRow);
        immutableHint = view.findViewById(R.id.detailsImmutableHint);
        editNoteButton = view.findViewById(R.id.detailsEditNoteButton);
        deleteButton = view.findViewById(R.id.detailsDeleteButton);
        MaterialButton closeButton = view.findViewById(R.id.detailsCloseButton);

        syncRepository = SyncRepository.getInstance(requireContext());
        closeButton.setOnClickListener(v -> dismiss());
        editNoteButton.setOnClickListener(v -> openEditSheet());
        deleteButton.setOnClickListener(v -> confirmDelete());

        if (!loadTransaction()) {
            return;
        }
        if (isImmutableType()) {
            editNoteButton.setVisibility(View.GONE);
            deleteButton.setVisibility(View.GONE);
            immutableHint.setVisibility(View.VISIBLE);
        } else {
            immutableHint.setVisibility(View.GONE);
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

    // ------------------------------------------------------------- loading

    private boolean loadTransaction() {
        DB db = new DB(requireContext().getApplicationContext());
        Cursor cursor = null;
        try {
            cursor = db.getTransactionById(transactionId);
            if (cursor == null || !cursor.moveToFirst()) {
                Toast.makeText(requireContext(), "Операция не найдена", Toast.LENGTH_SHORT).show();
                dismissAllowingStateLoss();
                return false;
            }

            double amount = cursor.getDouble(1);
            String type = cursor.getString(2);
            transactionType = type == null ? "" : type;
            String category = cursor.getString(3);
            String note = cursor.getString(4);
            long date = cursor.getLong(5);
            String accountName = cursor.getString(7);
            String spendingType = cursor.getString(9);
            String targetAccountName = cursor.getString(11);

            bindAmount(amount, type);
            typeView.setText(typeLabel(type));
            categoryView.setText(emptyAsDash(category));
            accountView.setText(accountLabel(type, accountName, targetAccountName));
            dateView.setText(DB.date(date));
            noteView.setText(emptyAsDash(note));

            boolean expense = "expense".equals(type);
            spendingRow.setVisibility(expense ? View.VISIBLE : View.GONE);
            if (expense) {
                spendingView.setText(emptyAsDash(spendingType));
            }
            return true;
        } finally {
            if (cursor != null) {
                cursor.close();
            }
            db.close();
        }
    }

    private void bindAmount(double amount, String type) {
        int colorRes;
        String prefix;
        switch (type) {
            case "income":
                colorRes = R.color.fin_income;
                prefix = "+ ";
                break;
            case "expense":
            case "credit_payment":
                colorRes = R.color.fin_expense;
                prefix = "− ";
                break;
            case "transfer":
            case "goal_deposit":
            case "goal_withdraw":
                colorRes = R.color.fin_transfer;
                prefix = "↔ ";
                break;
            default:
                colorRes = 0;
                prefix = "";
                break;
        }
        amountView.setText(prefix + FormatUtil.money(amount));
        amountView.setTextColor(colorRes == 0
                ? com.andrew.fintrack.v4.theme.ThemeManager.onSurface(requireContext())
                : ContextCompat.getColor(requireContext(), colorRes));
    }

    private String typeLabel(String type) {
        switch (type == null ? "" : type) {
            case "expense":
                return "Расход";
            case "income":
                return "Доход";
            case "transfer":
                return "Перевод между счетами";
            case "credit_payment":
                return "Погашение кредитной карты";
            case "goal_deposit":
                return "Пополнение цели";
            case "goal_withdraw":
                return "Снятие с цели";
            case "debt_repayment":
                return "Погашение долга";
            default:
                return type == null || type.isEmpty() ? "Операция" : type;
        }
    }

    private String accountLabel(String type, String accountName, String targetAccountName) {
        String source = emptyAsDash(accountName);
        if (("transfer".equals(type) || "credit_payment".equals(type))
                && targetAccountName != null && !targetAccountName.isEmpty()) {
            return source + " → " + targetAccountName;
        }
        if (("goal_deposit".equals(type) || "goal_withdraw".equals(type))
                && targetAccountName != null && !targetAccountName.isEmpty()) {
            return source + " → цель «" + targetAccountName + "»";
        }
        return source;
    }

    private boolean isImmutableType() {
        return !canModify();
    }

    private boolean canModify() {
        // Only simple expense/income operations support editing and delete.
        return "expense".equals(transactionType) || "income".equals(transactionType);
    }

    private static String emptyAsDash(String value) {
        return value == null || value.trim().isEmpty() ? "—" : value;
    }

    // ------------------------------------------------------------- edit

    private void openEditSheet() {
        if (running || getParentFragmentManager().isStateSaved()) {
            return;
        }
        AddTransactionSheet sheet = AddTransactionSheet.newInstanceForEdit(transactionId);
        dismissAllowingStateLoss();
        sheet.show(getParentFragmentManager(), AddTransactionSheet.TAG);
    }

    // ------------------------------------------------------------ delete

    private void confirmDelete() {
        if (running) {
            return;
        }
        new MaterialAlertDialogBuilder(requireContext())
                .setTitle("Удалить операцию?")
                .setMessage("Баланс будет восстановлен. Действие нельзя отменить.")
                .setPositiveButton("Удалить", (dialog, which) -> runDelete())
                .setNegativeButton("Отмена", null)
                .show();
    }

    private void runDelete() {
        if (running) {
            return;
        }
        running = true;
        setActionsEnabled(false);
        new Thread(() -> {
            try {
                syncRepository.deleteTransaction(transactionId);
                post(() -> complete("Операция удалена"));
            } catch (Exception error) {
                post(() -> {
                    running = false;
                    setActionsEnabled(true);
                    Toast.makeText(requireContext(),
                            readableError(error, "Не удалось выполнить действие"),
                            Toast.LENGTH_LONG).show();
                });
            }
        }, "transaction-delete").start();
    }

    private void complete(String message) {
        Toast.makeText(requireContext(), message, Toast.LENGTH_SHORT).show();
        Bundle result = new Bundle();
        result.putLong(ARG_TRANSACTION_ID, transactionId);
        getParentFragmentManager().setFragmentResult(RESULT_KEY, result);
        dismissAllowingStateLoss();
    }

    private void setActionsEnabled(boolean enabled) {
        editNoteButton.setEnabled(enabled);
        deleteButton.setEnabled(enabled);
    }

    // -------------------------------------------------------------- utils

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

    private String readableError(Exception error, String fallback) {
        String message = error == null ? null : error.getMessage();
        return message == null || message.trim().isEmpty() ? fallback : message;
    }
}
