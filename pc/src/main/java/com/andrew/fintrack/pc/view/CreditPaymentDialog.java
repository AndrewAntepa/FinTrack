package com.andrew.fintrack.pc.view;

import com.andrew.fintrack.pc.config.AppConfig;
import com.andrew.fintrack.pc.network.ApiClient;
import com.andrew.fintrack.pc.network.ApiErrors;
import com.andrew.fintrack.pc.network.dto.AccountDto;
import com.andrew.fintrack.pc.network.dto.CreateCreditPaymentRequest;
import com.andrew.fintrack.pc.network.dto.CreditPaymentResponse;
import com.andrew.fintrack.pc.util.AlertUtil;
import com.andrew.fintrack.pc.util.FormatUtil;

import javafx.application.Platform;
import javafx.collections.FXCollections;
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
import javafx.scene.layout.Priority;
import javafx.util.StringConverter;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.UUID;

import retrofit2.Call;
import retrofit2.Callback;
import retrofit2.Response;

/**
 * Repays a credit card from a regular account via /credit-card-repayments.
 */
public final class CreditPaymentDialog extends Dialog<CreditPaymentResponse> {
    private final AppConfig config;
    private final List<AccountDto> accounts;
    private final ButtonType sendType = new ButtonType("Погасить", ButtonBar.ButtonData.OK_DONE);

    private final ComboBox<AccountDto> fromBox = new ComboBox<>();
    private final ComboBox<AccountDto> creditBox = new ComboBox<>();
    private final Label debtLabel = new Label("Текущий долг: —");
    private final TextField amountField = new TextField();
    private final DatePicker datePicker = new DatePicker(LocalDate.now());
    private final TextField noteField = new TextField();

    private String resultSummary;

    public CreditPaymentDialog(AppConfig config, List<AccountDto> accounts) {
        this(config, accounts, null, 0);
    }

    public CreditPaymentDialog(AppConfig config, List<AccountDto> accounts,
                               String preferredCreditAccountId, long preferredAmountMinor) {
        this.config = config;
        this.accounts = new ArrayList<>(accounts);
        this.accounts.sort(Comparator.comparing(account -> account.getName() == null ? "" : account.getName()));

        setTitle("Погашение кредитной карты");
        setResizable(true);
        getDialogPane().getButtonTypes().addAll(sendType, ButtonType.CANCEL);
        getDialogPane().setContent(buildForm(preferredCreditAccountId, preferredAmountMinor));
        getDialogPane().setPrefWidth(470);
        AlertUtil.style(getDialogPane());

        Button sendButton = (Button) getDialogPane().lookupButton(sendType);
        sendButton.addEventFilter(ActionEvent.ACTION, event -> {
            event.consume();
            submit(sendButton);
        });
    }

    private GridPane buildForm(String preferredCreditAccountId, long preferredAmountMinor) {
        List<AccountDto> sourceAccounts = accounts.stream()
                .filter(account -> !account.isCreditCard())
                .toList();
        List<AccountDto> creditAccounts = accounts.stream()
                .filter(AccountDto::isCreditCard)
                .toList();

        fromBox.setItems(FXCollections.observableArrayList(sourceAccounts));
        fromBox.setConverter(accountConverter());
        fromBox.setMaxWidth(Double.MAX_VALUE);
        if (!sourceAccounts.isEmpty()) {
            fromBox.getSelectionModel().selectFirst();
        }

        creditBox.setItems(FXCollections.observableArrayList(creditAccounts));
        creditBox.setConverter(accountConverter());
        creditBox.setMaxWidth(Double.MAX_VALUE);
        creditBox.valueProperty().addListener((observable, oldValue, newValue) -> renderDebt(newValue));
        if (preferredCreditAccountId != null) {
            for (AccountDto account : creditAccounts) {
                if (preferredCreditAccountId.equals(account.getId())) {
                    creditBox.getSelectionModel().select(account);
                    break;
                }
            }
        }
        if (creditBox.getSelectionModel().getSelectedItem() == null && !creditAccounts.isEmpty()) {
            creditBox.getSelectionModel().selectFirst();
        }
        renderDebt(creditBox.getSelectionModel().getSelectedItem());

        amountField.setPromptText("0,00");
        amountField.setMaxWidth(Double.MAX_VALUE);
        if (preferredAmountMinor > 0) {
            amountField.setText(String.format(Locale.US, "%.2f", preferredAmountMinor / 100.0));
        }
        datePicker.setValue(LocalDate.now());
        datePicker.setMaxWidth(Double.MAX_VALUE);
        noteField.setPromptText("Необязательно");
        noteField.setMaxWidth(Double.MAX_VALUE);

        GridPane grid = new GridPane();
        grid.setHgap(12);
        grid.setVgap(12);
        grid.setPadding(new Insets(16));
        addRow(grid, 0, "Со счёта", fromBox);
        addRow(grid, 1, "Кредитная карта", creditBox);
        addRow(grid, 2, "Долг", debtLabel);
        addRow(grid, 3, "Сумма, ₽", amountField);
        addRow(grid, 4, "Дата", datePicker);
        addRow(grid, 5, "Комментарий", noteField);
        return grid;
    }

    private void renderDebt(AccountDto creditAccount) {
        if (creditAccount == null) {
            debtLabel.setText("Текущий долг: —");
        } else {
            debtLabel.setText("Текущий долг: " + FormatUtil.money(creditAccount.getBalanceMinor()));
        }
    }

    private StringConverter<AccountDto> accountConverter() {
        return new StringConverter<>() {
            @Override
            public String toString(AccountDto account) {
                if (account == null) {
                    return "";
                }
                String suffix = account.isCreditCard() ? "долг " : "";
                return account.getName() + " · " + suffix + FormatUtil.money(account.getBalanceMinor());
            }

            @Override
            public AccountDto fromString(String value) {
                return null;
            }
        };
    }

    private void addRow(GridPane grid, int row, String caption, javafx.scene.Node control) {
        Label label = new Label(caption);
        label.getStyleClass().add("field-label");
        grid.add(label, 0, row);
        grid.add(control, 1, row);
        GridPane.setHgrow(control, Priority.ALWAYS);
    }

    /** Package-private for unit tests: null means the input is valid. */
    static String validate(AccountDto from, AccountDto credit, long amountMinor) {
        if (from == null) {
            return "Выберите счёт списания.";
        }
        if (credit == null) {
            return "Выберите кредитную карту.";
        }
        if (from.isCreditCard()) {
            return "Счёт списания должен быть обычным счётом, а не кредитной картой.";
        }
        if (!credit.isCreditCard()) {
            return "Выбранный счёт не является кредитной картой.";
        }
        if (Objects.equals(from.getId(), credit.getId())) {
            return "Счета должны отличаться.";
        }
        if (amountMinor <= 0) {
            return "Введите сумму больше нуля.";
        }
        if (credit.getBalanceMinor() <= 0) {
            return "У кредитной карты нет задолженности.";
        }
        if (amountMinor > credit.getBalanceMinor()) {
            return "Сумма не может превышать текущий долг ("
                    + FormatUtil.money(credit.getBalanceMinor()) + ").";
        }
        return null;
    }

    private void submit(Button sendButton) {
        AccountDto from = fromBox.getSelectionModel().getSelectedItem();
        AccountDto credit = creditBox.getSelectionModel().getSelectedItem();
        long amountMinor = FormatUtil.parseAmountMinor(amountField.getText());

        String error = validate(from, credit, amountMinor);
        if (error != null) {
            AlertUtil.error(getOwner(), "Проверьте данные", error);
            return;
        }
        if (datePicker.getValue() == null) {
            AlertUtil.error(getOwner(), "Проверьте данные", "Выберите дату.");
            return;
        }

        String note = noteField.getText() == null ? "" : noteField.getText().trim();
        CreateCreditPaymentRequest request = new CreateCreditPaymentRequest(
                from.getId(),
                credit.getId(),
                amountMinor,
                datePicker.getValue().toString(),
                note.isEmpty() ? null : note,
                UUID.randomUUID().toString());

        sendButton.setDisable(true);
        String originalText = sendButton.getText();
        sendButton.setText("Погашение…");

        ApiClient.service(config).createCreditPayment(request).enqueue(new Callback<>() {
            @Override
            public void onResponse(Call<CreditPaymentResponse> call, Response<CreditPaymentResponse> response) {
                if (response.isSuccessful() && response.body() != null) {
                    resultSummary = "Погашение кредитки: " + from.getName() + " → "
                            + credit.getName() + " · " + FormatUtil.money(amountMinor);
                    CreditPaymentResponse result = response.body();
                    Platform.runLater(() -> {
                        setResult(result);
                        close();
                    });
                } else {
                    String message = ApiErrors.message(response);
                    Platform.runLater(() -> {
                        restore(sendButton, originalText);
                        AlertUtil.error(getOwner(), "Не удалось погасить кредитку", message);
                    });
                }
            }

            @Override
            public void onFailure(Call<CreditPaymentResponse> call, Throwable throwable) {
                String message = ApiErrors.network(throwable);
                Platform.runLater(() -> {
                    restore(sendButton, originalText);
                    AlertUtil.error(getOwner(), "Не удалось погасить кредитку", message);
                });
            }
        });
    }

    private static void restore(Button button, String text) {
        button.setDisable(false);
        button.setText(text == null || text.isEmpty() ? "Погасить" : text);
    }

    public String getResultSummary() {
        return resultSummary;
    }
}
