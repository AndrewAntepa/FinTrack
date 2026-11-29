package com.andrew.fintrack.pc.view;

import com.andrew.fintrack.pc.config.AppConfig;
import com.andrew.fintrack.pc.network.ApiClient;
import com.andrew.fintrack.pc.network.ApiErrors;
import com.andrew.fintrack.pc.network.dto.AccountDto;
import com.andrew.fintrack.pc.network.dto.CreateTransactionRequest;
import com.andrew.fintrack.pc.network.dto.FavoriteDto;
import com.andrew.fintrack.pc.network.dto.TransactionDto;
import com.andrew.fintrack.pc.util.AlertUtil;
import com.andrew.fintrack.pc.util.Categories;
import com.andrew.fintrack.pc.util.FormatUtil;

import javafx.application.Platform;
import javafx.event.ActionEvent;
import javafx.geometry.Insets;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonBar;
import javafx.scene.control.ButtonType;
import javafx.scene.control.ComboBox;
import javafx.scene.control.DatePicker;
import javafx.scene.control.Dialog;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;
import javafx.scene.layout.GridPane;
import javafx.util.StringConverter;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

import retrofit2.Call;
import retrofit2.Callback;
import retrofit2.Response;

/**
 * Modal dialog that creates an expense or income through POST /transactions.
 */
public final class AddTransactionDialog extends Dialog<TransactionDto> {
    private final AppConfig config;
    private final ButtonType saveType = new ButtonType("Сохранить", ButtonBar.ButtonData.OK_DONE);

    private final ComboBox<String> typeBox = new ComboBox<>();
    private final TextField amountField = new TextField();
    private final ComboBox<AccountDto> accountBox = new ComboBox<>();
    private final ComboBox<String> categoryBox = new ComboBox<>();
    private final DatePicker datePicker = new DatePicker(LocalDate.now());
    private final TextField noteField = new TextField();

    private String spendingTypeOverride;

    public AddTransactionDialog(AppConfig config, List<AccountDto> accounts) {
        this.config = config;

        setTitle("Новая операция");
        setResizable(true);
        getDialogPane().getButtonTypes().addAll(saveType, ButtonType.CANCEL);
        getDialogPane().setContent(buildForm(accounts));
        getDialogPane().setPrefWidth(460);
        AlertUtil.style(getDialogPane());

        Button saveButton = (Button) getDialogPane().lookupButton(saveType);
        saveButton.addEventFilter(ActionEvent.ACTION, event -> {
            event.consume();
            submit(saveButton);
        });

        setResultConverter(button -> null);
    }

    /** Opens the form prefilled from a favorite template ("Применить"). */
    public AddTransactionDialog(AppConfig config, List<AccountDto> accounts, FavoriteDto template) {
        this(config, accounts);
        applyTemplate(template);
    }

    private void applyTemplate(FavoriteDto template) {
        if (template == null) {
            return;
        }
        boolean income = "income".equalsIgnoreCase(template.getType());
        typeBox.getSelectionModel().select(income ? 1 : 0);

        if (template.getCategory() != null
                && !categoryBox.getItems().contains(template.getCategory())) {
            categoryBox.getItems().add(template.getCategory());
        }
        categoryBox.setValue(template.getCategory());

        amountField.setText(String.format(Locale.US, "%.2f", template.getAmountMinor() / 100.0));
        noteField.setText(template.getNote() == null ? "" : template.getNote());
        datePicker.setValue(LocalDate.now());
        spendingTypeOverride = template.getSpendingType();

        for (AccountDto account : accountBox.getItems()) {
            if (account.getId() != null && account.getId().equals(template.getAccountId())) {
                accountBox.getSelectionModel().select(account);
                break;
            }
        }
    }

    private GridPane buildForm(List<AccountDto> accounts) {
        typeBox.getItems().addAll("Расход", "Доход");
        typeBox.getSelectionModel().selectFirst();
        typeBox.setMaxWidth(Double.MAX_VALUE);
        typeBox.valueProperty().addListener((observable, oldValue, newValue) -> {
            categoryBox.getItems().setAll(isExpense()
                    ? Categories.expense() : Categories.income());
            categoryBox.getSelectionModel().selectFirst();
        });
        categoryBox.getItems().setAll(Categories.expense());
        categoryBox.getSelectionModel().selectFirst();
        categoryBox.setMaxWidth(Double.MAX_VALUE);

        amountField.setPromptText("0,00");
        amountField.setMaxWidth(Double.MAX_VALUE);

        accountBox.setItems(javafx.collections.FXCollections.observableArrayList(accounts));
        accountBox.setConverter(new StringConverter<>() {
            @Override
            public String toString(AccountDto account) {
                return account == null ? "" : account.getName() + " · "
                        + FormatUtil.money(account.getBalanceMinor());
            }

            @Override
            public AccountDto fromString(String value) {
                return null;
            }
        });
        accountBox.getSelectionModel().selectFirst();
        accountBox.setMaxWidth(Double.MAX_VALUE);

        datePicker.setValue(LocalDate.now());
        datePicker.setMaxWidth(Double.MAX_VALUE);

        noteField.setPromptText("Необязательно");
        noteField.setMaxWidth(Double.MAX_VALUE);

        GridPane grid = new GridPane();
        grid.setHgap(12);
        grid.setVgap(12);
        grid.setPadding(new Insets(16));
        addRow(grid, 0, "Тип", typeBox);
        addRow(grid, 1, "Сумма, ₽", amountField);
        addRow(grid, 2, "Счёт", accountBox);
        addRow(grid, 3, "Категория", categoryBox);
        addRow(grid, 4, "Дата", datePicker);
        addRow(grid, 5, "Комментарий", noteField);
        return grid;
    }

    private void addRow(GridPane grid, int row, String caption, javafx.scene.Node control) {
        Label label = new Label(caption);
        label.getStyleClass().add("field-label");
        grid.add(label, 0, row);
        grid.add(control, 1, row);
        GridPane.setHgrow(control, javafx.scene.layout.Priority.ALWAYS);
    }

    private void submit(Button saveButton) {
        String error = validate();
        if (error != null) {
            AlertUtil.error(getOwner(), "Проверьте данные", error);
            return;
        }

        AccountDto account = accountBox.getSelectionModel().getSelectedItem();
        long amountMinor = parseMinor(amountField.getText());
        boolean expense = isExpense();
        String note = noteField.getText() == null ? "" : noteField.getText().trim();
        String spendingType = expense
                ? (spendingTypeOverride == null || spendingTypeOverride.isBlank()
                ? "necessary" : spendingTypeOverride)
                : null;

        CreateTransactionRequest request = new CreateTransactionRequest(
                expense ? "expense" : "income",
                amountMinor,
                account.getId(),
                categoryBox.getSelectionModel().getSelectedItem(),
                note.isEmpty() ? null : note,
                datePicker.getValue().toString(),
                spendingType,
                UUID.randomUUID().toString());

        saveButton.setDisable(true);
        String originalText = saveButton.getText();
        saveButton.setText("Сохранение…");

        ApiClient.service(config).createTransaction(request).enqueue(new Callback<>() {
            @Override
            public void onResponse(Call<TransactionDto> call, Response<TransactionDto> response) {
                if (response.isSuccessful() && response.body() != null) {
                    TransactionDto created = response.body();
                    Platform.runLater(() -> {
                        setResult(created);
                        close();
                    });
                } else {
                    String message = ApiErrors.message(response);
                    Platform.runLater(() -> {
                        restore(saveButton, originalText);
                        AlertUtil.error(getOwner(), "Не удалось сохранить операцию", message);
                    });
                }
            }

            @Override
            public void onFailure(Call<TransactionDto> call, Throwable throwable) {
                String message = ApiErrors.network(throwable);
                Platform.runLater(() -> {
                    restore(saveButton, originalText);
                    AlertUtil.error(getOwner(), "Не удалось сохранить операцию", message);
                });
            }
        });
    }

    private String validate() {
        if (accountBox.getSelectionModel().getSelectedItem() == null) {
            return "Выберите счёт.";
        }
        if (categoryBox.getSelectionModel().getSelectedItem() == null) {
            return "Выберите категорию.";
        }
        if (datePicker.getValue() == null) {
            return "Выберите дату.";
        }
        long amountMinor = parseMinor(amountField.getText());
        if (amountMinor <= 0) {
            return "Введите сумму больше нуля.";
        }
        return null;
    }

    private boolean isExpense() {
        return typeBox.getSelectionModel().getSelectedIndex() != 1;
    }

    private static long parseMinor(String raw) {
        if (raw == null) {
            return 0;
        }
        String normalized = raw.replace('\u00A0', ' ')
                .replace(" ", "")
                .replace(',', '.')
                .trim();
        if (normalized.isEmpty()) {
            return 0;
        }
        try {
            BigDecimal value = new BigDecimal(normalized);
            return value.movePointRight(2).setScale(0, RoundingMode.HALF_UP).longValueExact();
        } catch (ArithmeticException | NumberFormatException e) {
            return 0;
        }
    }

    private static void restore(Button button, String text) {
        button.setDisable(false);
        button.setText(text == null || text.isEmpty() ? String.format(Locale.ROOT, "Сохранить") : text);
    }
}
