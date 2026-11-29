package com.andrew.fintrack.pc.view;

import com.andrew.fintrack.pc.config.AppConfig;
import com.andrew.fintrack.pc.network.ApiClient;
import com.andrew.fintrack.pc.network.ApiErrors;
import com.andrew.fintrack.pc.network.dto.AccountDto;
import com.andrew.fintrack.pc.network.dto.CreateTransferRequest;
import com.andrew.fintrack.pc.network.dto.TransferResponse;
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
import java.util.Objects;
import java.util.UUID;

import retrofit2.Call;
import retrofit2.Callback;
import retrofit2.Response;

/**
 * Transfer between two non-credit accounts. A credit-card target is redirected
 * to {@link CreditPaymentDialog} because the server requires a dedicated endpoint.
 */
public final class TransferDialog extends Dialog<TransferResponse> {
    private final AppConfig config;
    private final List<AccountDto> accounts;
    private final ButtonType sendType = new ButtonType("Перевести", ButtonBar.ButtonData.OK_DONE);

    private final ComboBox<AccountDto> fromBox = new ComboBox<>();
    private final ComboBox<AccountDto> toBox = new ComboBox<>();
    private final TextField amountField = new TextField();
    private final DatePicker datePicker = new DatePicker(LocalDate.now());
    private final TextField noteField = new TextField();

    private boolean creditPaymentRequested;
    private String requestedCreditAccountId;
    private long requestedAmountMinor;
    private String resultSummary;

    public TransferDialog(AppConfig config, List<AccountDto> accounts) {
        this.config = config;
        this.accounts = new ArrayList<>(accounts);
        this.accounts.sort(Comparator.comparing(account -> account.getName() == null ? "" : account.getName()));

        setTitle("Перевод между счетами");
        setResizable(true);
        getDialogPane().getButtonTypes().addAll(sendType, ButtonType.CANCEL);
        getDialogPane().setContent(buildForm());
        getDialogPane().setPrefWidth(470);
        AlertUtil.style(getDialogPane());

        Button sendButton = (Button) getDialogPane().lookupButton(sendType);
        sendButton.addEventFilter(ActionEvent.ACTION, event -> {
            event.consume();
            submit(sendButton);
        });
    }

    private GridPane buildForm() {
        List<AccountDto> sourceAccounts = accounts.stream()
                .filter(account -> !account.isCreditCard())
                .toList();
        fromBox.setItems(FXCollections.observableArrayList(sourceAccounts));
        fromBox.setConverter(accountConverter());
        fromBox.setMaxWidth(Double.MAX_VALUE);
        fromBox.valueProperty().addListener((observable, oldValue, newValue) -> rebuildTargets());
        if (!sourceAccounts.isEmpty()) {
            fromBox.getSelectionModel().selectFirst();
        }

        toBox.setConverter(accountConverter());
        toBox.setMaxWidth(Double.MAX_VALUE);
        rebuildTargets();

        amountField.setPromptText("0,00");
        amountField.setMaxWidth(Double.MAX_VALUE);
        datePicker.setValue(LocalDate.now());
        datePicker.setMaxWidth(Double.MAX_VALUE);
        noteField.setPromptText("Необязательно");
        noteField.setMaxWidth(Double.MAX_VALUE);

        GridPane grid = new GridPane();
        grid.setHgap(12);
        grid.setVgap(12);
        grid.setPadding(new Insets(16));
        addRow(grid, 0, "Со счёта", fromBox);
        addRow(grid, 1, "На счёт", toBox);
        addRow(grid, 2, "Сумма, ₽", amountField);
        addRow(grid, 3, "Дата", datePicker);
        addRow(grid, 4, "Комментарий", noteField);
        return grid;
    }

    private void rebuildTargets() {
        AccountDto from = fromBox.getSelectionModel().getSelectedItem();
        AccountDto previous = toBox.getSelectionModel().getSelectedItem();
        List<AccountDto> targets = accounts.stream()
                .filter(account -> from == null || !Objects.equals(account.getId(), from.getId()))
                .toList();
        toBox.setItems(FXCollections.observableArrayList(targets));

        AccountDto selection = targets.isEmpty() ? null : targets.get(0);
        if (previous != null) {
            for (AccountDto target : targets) {
                if (Objects.equals(target.getId(), previous.getId())) {
                    selection = target;
                    break;
                }
            }
        }
        if (selection != null) {
            toBox.getSelectionModel().select(selection);
        }
    }

    private StringConverter<AccountDto> accountConverter() {
        return new StringConverter<>() {
            @Override
            public String toString(AccountDto account) {
                if (account == null) {
                    return "";
                }
                return account.getName() + " · " + FormatUtil.money(account.getBalanceMinor());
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
    static String validate(AccountDto from, AccountDto to, long amountMinor) {
        if (from == null) {
            return "Выберите счёт списания.";
        }
        if (to == null) {
            return "Выберите счёт зачисления.";
        }
        if (from.isCreditCard()) {
            return "Нельзя переводить с кредитной карты.";
        }
        if (Objects.equals(from.getId(), to.getId())) {
            return "Счета должны отличаться.";
        }
        if (amountMinor <= 0) {
            return "Введите сумму больше нуля.";
        }
        return null;
    }

    private void submit(Button sendButton) {
        AccountDto from = fromBox.getSelectionModel().getSelectedItem();
        AccountDto to = toBox.getSelectionModel().getSelectedItem();
        long amountMinor = FormatUtil.parseAmountMinor(amountField.getText());

        String error = validate(from, to, amountMinor);
        if (error != null) {
            AlertUtil.error(getOwner(), "Проверьте данные", error);
            return;
        }
        if (datePicker.getValue() == null) {
            AlertUtil.error(getOwner(), "Проверьте данные", "Выберите дату.");
            return;
        }

        if (to.isCreditCard()) {
            boolean open = AlertUtil.confirm(getOwner(), "Это погашение кредитки?",
                    "Для погашения кредитной карты используется отдельная форма. Открыть её сейчас?");
            if (open) {
                creditPaymentRequested = true;
                requestedCreditAccountId = to.getId();
                requestedAmountMinor = amountMinor;
                close();
            }
            return;
        }

        String note = noteField.getText() == null ? "" : noteField.getText().trim();
        CreateTransferRequest request = new CreateTransferRequest(
                from.getId(),
                to.getId(),
                amountMinor,
                datePicker.getValue().toString(),
                note.isEmpty() ? null : note,
                UUID.randomUUID().toString());

        sendButton.setDisable(true);
        String originalText = sendButton.getText();
        sendButton.setText("Перевод…");

        ApiClient.service(config).createTransfer(request).enqueue(new Callback<>() {
            @Override
            public void onResponse(Call<TransferResponse> call, Response<TransferResponse> response) {
                if (response.isSuccessful() && response.body() != null) {
                    resultSummary = from.getName() + " → " + to.getName()
                            + " · " + FormatUtil.money(amountMinor);
                    TransferResponse result = response.body();
                    Platform.runLater(() -> {
                        setResult(result);
                        close();
                    });
                } else {
                    String message = ApiErrors.message(response);
                    Platform.runLater(() -> {
                        restore(sendButton, originalText);
                        AlertUtil.error(getOwner(), "Не удалось выполнить перевод", message);
                    });
                }
            }

            @Override
            public void onFailure(Call<TransferResponse> call, Throwable throwable) {
                String message = ApiErrors.network(throwable);
                Platform.runLater(() -> {
                    restore(sendButton, originalText);
                    AlertUtil.error(getOwner(), "Не удалось выполнить перевод", message);
                });
            }
        });
    }

    private static void restore(Button button, String text) {
        button.setDisable(false);
        button.setText(text == null || text.isEmpty() ? "Перевести" : text);
    }

    public boolean isCreditPaymentRequested() {
        return creditPaymentRequested;
    }

    public String getRequestedCreditAccountId() {
        return requestedCreditAccountId;
    }

    public long getRequestedAmountMinor() {
        return requestedAmountMinor;
    }

    public String getResultSummary() {
        return resultSummary;
    }
}
