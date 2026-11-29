package com.andrew.fintrack.pc.view;

import com.andrew.fintrack.pc.config.AppConfig;
import com.andrew.fintrack.pc.network.ApiClient;
import com.andrew.fintrack.pc.network.ApiErrors;
import com.andrew.fintrack.pc.network.dto.AccountDto;
import com.andrew.fintrack.pc.network.dto.CreateDebtRepaymentRequest;
import com.andrew.fintrack.pc.network.dto.DebtDto;
import com.andrew.fintrack.pc.network.dto.DebtRepaymentResponse;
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
import java.util.UUID;

import retrofit2.Call;
import retrofit2.Callback;
import retrofit2.Response;

/**
 * Registers a (partial) debt repayment.
 */
public final class DebtRepaymentDialog extends Dialog<DebtDto> {
    private final AppConfig config;
    private final DebtDto debt;
    private final ButtonType sendType = new ButtonType("Погасить", ButtonBar.ButtonData.OK_DONE);

    private final ComboBox<AccountDto> accountBox = new ComboBox<>();
    private final TextField amountField = new TextField();
    private final DatePicker datePicker = new DatePicker(LocalDate.now());
    private final TextField noteField = new TextField();

    private String resultSummary;

    public DebtRepaymentDialog(AppConfig config, List<AccountDto> accounts, DebtDto debt) {
        this.config = config;
        this.debt = debt;

        setTitle("Погашение долга");
        setResizable(true);
        getDialogPane().getButtonTypes().addAll(sendType, ButtonType.CANCEL);
        getDialogPane().setContent(buildForm(accounts));
        getDialogPane().setPrefWidth(450);
        AlertUtil.style(getDialogPane());

        Button sendButton = (Button) getDialogPane().lookupButton(sendType);
        sendButton.addEventFilter(ActionEvent.ACTION, event -> {
            event.consume();
            submit(sendButton);
        });
    }

    private GridPane buildForm(List<AccountDto> accounts) {
        Label debtLabel = new Label(debt.getCounterparty() + " · остаток "
                + FormatUtil.money(debt.getRemainingAmountMinor()));
        debtLabel.getStyleClass().add("section-title");

        List<AccountDto> sorted = new ArrayList<>(accounts);
        sorted.sort(Comparator.comparing(account -> account.getName() == null ? "" : account.getName()));
        accountBox.setItems(FXCollections.observableArrayList(sorted));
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
        accountBox.setMaxWidth(Double.MAX_VALUE);
        if (!sorted.isEmpty()) {
            accountBox.getSelectionModel().selectFirst();
        }

        amountField.setPromptText("До " + FormatUtil.money(debt.getRemainingAmountMinor()));
        amountField.setMaxWidth(Double.MAX_VALUE);
        datePicker.setValue(LocalDate.now());
        datePicker.setMaxWidth(Double.MAX_VALUE);
        noteField.setPromptText("Необязательно");
        noteField.setMaxWidth(Double.MAX_VALUE);

        GridPane grid = new GridPane();
        grid.setHgap(12);
        grid.setVgap(12);
        grid.setPadding(new Insets(16));
        grid.add(debtLabel, 0, 0, 2, 1);
        addRow(grid, 1, "Счёт", accountBox);
        addRow(grid, 2, "Сумма, ₽", amountField);
        addRow(grid, 3, "Дата", datePicker);
        addRow(grid, 4, "Комментарий", noteField);
        return grid;
    }

    private void addRow(GridPane grid, int row, String caption, javafx.scene.Node control) {
        Label label = new Label(caption);
        label.getStyleClass().add("field-label");
        grid.add(label, 0, row);
        grid.add(control, 1, row);
        GridPane.setHgrow(control, Priority.ALWAYS);
    }

    /** Package-private for unit tests: null means the input is valid. */
    static String validate(AccountDto account, long amountMinor, long remainingMinor) {
        if (account == null) {
            return "Выберите счёт.";
        }
        if (amountMinor <= 0) {
            return "Введите сумму больше нуля.";
        }
        if (amountMinor > remainingMinor) {
            return "Сумма не может превышать остаток долга ("
                    + FormatUtil.money(remainingMinor) + ").";
        }
        return null;
    }

    private void submit(Button sendButton) {
        AccountDto account = accountBox.getSelectionModel().getSelectedItem();
        long amountMinor = FormatUtil.parseAmountMinor(amountField.getText());
        String error = validate(account, amountMinor, debt.getRemainingAmountMinor());
        if (error != null) {
            AlertUtil.error(getOwner(), "Проверьте данные", error);
            return;
        }
        if (datePicker.getValue() == null) {
            AlertUtil.error(getOwner(), "Проверьте данные", "Выберите дату.");
            return;
        }

        String note = noteField.getText() == null ? "" : noteField.getText().trim();
        CreateDebtRepaymentRequest request = new CreateDebtRepaymentRequest(
                account.getId(),
                amountMinor,
                datePicker.getValue().toString(),
                note.isEmpty() ? null : note,
                UUID.randomUUID().toString());

        sendButton.setDisable(true);
        String originalText = sendButton.getText();
        sendButton.setText("Погашение…");

        ApiClient.service(config).createDebtRepayment(debt.getId(), request)
                .enqueue(new Callback<>() {
                    @Override
                    public void onResponse(Call<DebtRepaymentResponse> call,
                                           Response<DebtRepaymentResponse> response) {
                        if (response.isSuccessful() && response.body() != null
                                && response.body().getDebt() != null) {
                            resultSummary = "Погашено " + FormatUtil.money(amountMinor)
                                    + " по долгу «" + debt.getCounterparty() + "»";
                            DebtDto result = response.body().getDebt();
                            Platform.runLater(() -> {
                                setResult(result);
                                close();
                            });
                        } else {
                            String message = ApiErrors.message(response);
                            Platform.runLater(() -> {
                                restore(sendButton, originalText);
                                AlertUtil.error(getOwner(), "Не удалось погасить долг", message);
                            });
                        }
                    }

                    @Override
                    public void onFailure(Call<DebtRepaymentResponse> call, Throwable throwable) {
                        String message = ApiErrors.network(throwable);
                        Platform.runLater(() -> {
                            restore(sendButton, originalText);
                            AlertUtil.error(getOwner(), "Не удалось погасить долг", message);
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
