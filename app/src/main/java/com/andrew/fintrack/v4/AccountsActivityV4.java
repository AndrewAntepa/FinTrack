package com.andrew.fintrack.v4;

import android.content.res.ColorStateList;
import android.graphics.Color;
import android.os.Bundle;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.ArrayAdapter;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.andrew.fintrack.Account;
import com.andrew.fintrack.DB;
import com.andrew.fintrack.R;
import com.andrew.fintrack.sync.SyncRepository;
import com.andrew.fintrack.v4.accounts.AccountFormValidator;
import com.andrew.fintrack.v4.adapters.AccountsFullAdapter;
import com.andrew.fintrack.v4.theme.ThemeManager;
import com.andrew.fintrack.v4.util.FormatUtil;
import com.google.android.material.appbar.MaterialToolbar;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.textfield.MaterialAutoCompleteTextView;
import com.google.android.material.textfield.TextInputEditText;
import com.google.android.material.textfield.TextInputLayout;

import java.util.List;
import java.util.Locale;

/**
 * Olive "Счета" screen: read/write account list on top of the existing DB and
 * SyncRepository. All financial rules stay in DB.java.
 */
public class AccountsActivityV4 extends BaseActivity {
    private static final String[] PALETTE = {
            "#566935", "#AE4A3E", "#3B5BDB", "#7048E8",
            "#E67700", "#0C8599", "#868E96", "#D6336C"
    };

    private DB db;
    private SyncRepository syncRepository;
    private AccountsFullAdapter adapter;
    private RecyclerView recycler;
    private TextView emptyView;

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        WindowCompat.setDecorFitsSystemWindows(getWindow(), false);
        setContentView(R.layout.activity_accounts_v4);

        db = new DB(this);
        syncRepository = SyncRepository.getInstance(this);

        View root = findViewById(R.id.accountsRoot);
        MaterialToolbar toolbar = findViewById(R.id.toolbar);
        toolbar.setNavigationOnClickListener(v -> finish());

        recycler = findViewById(R.id.accountsRecycler);
        emptyView = findViewById(R.id.accountsEmpty);
        MaterialButton newButton = findViewById(R.id.newAccountButton);

        adapter = new AccountsFullAdapter(this::showAccountForm);
        recycler.setLayoutManager(new LinearLayoutManager(this));
        recycler.setAdapter(adapter);
        newButton.setOnClickListener(v -> showAccountForm(null));

        ViewCompat.setOnApplyWindowInsetsListener(root, (view, insets) -> {
            Insets bars = insets.getInsets(WindowInsetsCompat.Type.systemBars());
            toolbar.setPadding(0, bars.top, 0, 0);
            view.setPadding(0, 0, 0, bars.bottom);
            return insets;
        });
        ViewCompat.requestApplyInsets(root);
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (refreshThemeIfChanged()) {
            return;
        }
        loadAccounts();
    }

    private void loadAccounts() {
        List<Account> accounts = db.getAllAccounts();
        adapter.submitList(accounts);
        boolean empty = accounts.isEmpty();
        emptyView.setVisibility(empty ? View.VISIBLE : View.GONE);
        recycler.setVisibility(empty ? View.GONE : View.VISIBLE);
    }

    // ---------------------------------------------------------------- form

    private void showAccountForm(@Nullable Account existing) {
        View view = LayoutInflater.from(this)
                .inflate(R.layout.dialog_account_form, null, false);

        TextInputLayout nameLayout = view.findViewById(R.id.accountNameLayout);
        TextInputLayout typeLayout = view.findViewById(R.id.accountTypeLayout);
        TextInputLayout balanceLayout = view.findViewById(R.id.accountBalanceLayout);
        TextInputLayout limitLayout = view.findViewById(R.id.accountLimitLayout);
        TextInputEditText nameInput = view.findViewById(R.id.accountNameInput);
        MaterialAutoCompleteTextView typeInput = view.findViewById(R.id.accountTypeInput);
        TextInputEditText balanceInput = view.findViewById(R.id.accountBalanceInput);
        TextInputEditText limitInput = view.findViewById(R.id.accountLimitInput);
        TextInputEditText descriptionInput = view.findViewById(R.id.accountDescriptionInput);
        LinearLayout palette = view.findViewById(R.id.accountColorPalette);
        MaterialButton saveButton = view.findViewById(R.id.accountSaveButton);
        MaterialButton deleteButton = view.findViewById(R.id.accountDeleteButton);

        ArrayAdapter<String> typeAdapter = new ArrayAdapter<>(this,
                android.R.layout.simple_dropdown_item_1line, DB.ACCOUNT_TYPES);
        typeInput.setAdapter(typeAdapter);

        final boolean editing = existing != null;
        final String[] selectedColor = {
                editing ? safeColor(existing.getColor(), PALETTE[0]) : PALETTE[0]
        };

        if (editing) {
            nameInput.setText(existing.getName());
            typeInput.setText(existing.getType(), false);
            typeLayout.setEnabled(false);
            typeInput.setEnabled(false);
            typeLayout.setHelperText("Тип счёта нельзя изменить");

            balanceInput.setText(formatPlain(existing.getBalance()));
            balanceInput.setEnabled(false);
            balanceLayout.setEnabled(false);

            descriptionInput.setText(existing.getDescription() == null
                    ? "" : existing.getDescription());
            if (existing.isCreditCard()) {
                limitInput.setText(formatPlain(existing.getCreditLimit()));
            }
            deleteButton.setVisibility(View.VISIBLE);
        } else {
            typeInput.setText(DB.ACCOUNT_TYPES[0], false);
            deleteButton.setVisibility(View.GONE);
        }

        updateTypeFields(typeInput, balanceLayout, limitLayout, editing);
        typeInput.setOnItemClickListener((parent, itemView, position, id) ->
                updateTypeFields(typeInput, balanceLayout, limitLayout, editing));

        renderPalette(palette, selectedColor);

        AlertDialog dialog = new MaterialAlertDialogBuilder(this)
                .setTitle(editing ? "Редактировать счёт" : "Новый счёт")
                .setView(view)
                .create();

        saveButton.setOnClickListener(v -> {
            nameLayout.setError(null);
            balanceLayout.setError(null);
            limitLayout.setError(null);

            String type = textOf(typeInput);
            boolean creditCard = AccountFormValidator.isCreditCard(type);
            double existingDebt = editing ? existing.getUsedCredit() : 0;

            AccountFormValidator result = AccountFormValidator.validate(
                    textOf(nameInput), textOf(balanceInput), textOf(limitInput),
                    creditCard, editing, existingDebt);
            if (result.getNameError() != null) {
                nameLayout.setError(result.getNameError());
                return;
            }
            if (result.getBalanceError() != null) {
                balanceLayout.setError(result.getBalanceError());
                return;
            }
            if (result.getLimitError() != null) {
                limitLayout.setError(result.getLimitError());
                return;
            }

            String name = textOf(nameInput);
            String description = textOf(descriptionInput);
            String color = selectedColor[0];
            double creditLimit = creditCard ? result.getCreditLimit() : 0;
            long initialBalanceMinor = Math.round(result.getBalance() * 100.0);

            saveButton.setEnabled(false);
            new Thread(() -> {
                try {
                    if (editing) {
                        syncRepository.updateAccount(existing.getId(), name,
                                description, color, creditLimit);
                    } else {
                        syncRepository.createAccount(name, type, description, color,
                                0, creditLimit, initialBalanceMinor);
                    }
                    runOnUiThread(() -> {
                        saveButton.setEnabled(true);
                        dialog.dismiss();
                        loadAccounts();
                        Toast.makeText(this, editing ? "Счёт обновлён" : "Счёт создан",
                                Toast.LENGTH_SHORT).show();
                    });
                } catch (Exception error) {
                    runOnUiThread(() -> {
                        saveButton.setEnabled(true);
                        String message = error.getMessage();
                        if (message == null || message.trim().isEmpty()) {
                            message = "Не удалось сохранить счёт";
                        }
                        Toast.makeText(this, message, Toast.LENGTH_LONG).show();
                    });
                }
            }, "account-save").start();
        });

        deleteButton.setOnClickListener(v -> {
            dialog.dismiss();
            confirmDelete(existing);
        });

        dialog.show();
    }

    private void updateTypeFields(MaterialAutoCompleteTextView typeInput,
                                  TextInputLayout balanceLayout,
                                  TextInputLayout limitLayout,
                                  boolean editing) {
        boolean creditCard = AccountFormValidator.isCreditCard(textOf(typeInput));
        limitLayout.setVisibility(creditCard ? View.VISIBLE : View.GONE);
        if (editing) {
            balanceLayout.setHint("Изменяется операциями");
        } else {
            balanceLayout.setHint(creditCard
                    ? "Текущая задолженность (₽)"
                    : "Начальный баланс (₽)");
        }
    }

    private void renderPalette(LinearLayout container, String[] selectedColor) {
        container.removeAllViews();
        int size = dp(44);
        int dotSize = dp(32);
        for (String hex : PALETTE) {
            FrameLayout item = new FrameLayout(this);
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(size, size);
            params.setMarginEnd(dp(6));
            item.setLayoutParams(params);
            item.setContentDescription(hex);
            item.setBackgroundResource(hex.equalsIgnoreCase(selectedColor[0])
                    ? R.drawable.bg_color_swatch_ring
                    : 0);

            View dot = new View(this);
            FrameLayout.LayoutParams dotParams = new FrameLayout.LayoutParams(
                    dotSize, dotSize, Gravity.CENTER);
            dot.setLayoutParams(dotParams);
            dot.setBackgroundResource(R.drawable.bg_account_dot);
            dot.setBackgroundTintList(ColorStateList.valueOf(parseColor(hex)));
            item.addView(dot);

            item.setOnClickListener(v -> {
                selectedColor[0] = hex;
                renderPalette(container, selectedColor);
            });
            container.addView(item);
        }
    }

    // -------------------------------------------------------------- delete

    private void confirmDelete(@Nullable Account account) {
        if (account == null) {
            return;
        }
        if (db.getAllAccounts().size() <= 1) {
            Toast.makeText(this, "Нельзя удалить последний счёт",
                    Toast.LENGTH_LONG).show();
            return;
        }

        Account fresh = db.getAccount(account.getId());
        if (fresh != null && fresh.isCreditCard() && fresh.getUsedCredit() > 0) {
            new MaterialAlertDialogBuilder(this)
                    .setTitle("Задолженность по карте")
                    .setMessage("На карте есть задолженность "
                            + FormatUtil.money(fresh.getUsedCredit())
                            + ". Погасите задолженность перед удалением счёта.")
                    .setPositiveButton("Понятно", null)
                    .show();
            return;
        }

        new MaterialAlertDialogBuilder(this)
                .setTitle("Удалить счёт?")
                .setMessage("Все операции этого счёта будут сохранены и перенесены "
                        + "на другой счёт.")
                .setPositiveButton("Удалить", (dialog, which) -> deleteAccountAsync(account.getId()))
                .setNegativeButton("Отмена", null)
                .show();
    }

    private void deleteAccountAsync(long id) {
        new Thread(() -> {
            try {
                syncRepository.deleteAccount(id);
                runOnUiThread(() -> {
                    loadAccounts();
                    Toast.makeText(this, "Счёт удалён", Toast.LENGTH_SHORT).show();
                });
            } catch (Exception error) {
                runOnUiThread(() -> Toast.makeText(this, "Нельзя удалить последний счёт",
                        Toast.LENGTH_LONG).show());
            }
        }, "account-delete").start();
    }

    // --------------------------------------------------------------- utils

    private static String textOf(TextView view) {
        return view.getText() == null ? "" : view.getText().toString().trim();
    }

    private static String formatPlain(double value) {
        return String.format(Locale.US, "%.2f", value);
    }

    private String safeColor(String value, String fallback) {
        if (value != null) {
            try {
                Color.parseColor(value);
                return value;
            } catch (IllegalArgumentException ignored) {
                // Use the fallback palette color below.
            }
        }
        return fallback;
    }

    private int parseColor(String hex) {
        try {
            return Color.parseColor(hex);
        } catch (IllegalArgumentException error) {
            return ThemeManager.primary(this);
        }
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}
