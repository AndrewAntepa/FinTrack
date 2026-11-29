package com.andrew.fintrack.pc.view;

import com.andrew.fintrack.pc.config.AppConfig;
import com.andrew.fintrack.pc.network.ApiClient;
import com.andrew.fintrack.pc.network.ApiErrors;
import com.andrew.fintrack.pc.network.dto.AccountDto;
import com.andrew.fintrack.pc.network.dto.GoalDepositRequest;
import com.andrew.fintrack.pc.network.dto.GoalDto;
import com.andrew.fintrack.pc.network.dto.GoalTransferResponse;
import com.andrew.fintrack.pc.network.dto.GoalWithdrawRequest;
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
 * Deposits money into a goal or withdraws from it.
 */
public final class GoalTransferDialog extends Dialog<GoalDto> {
    public enum Mode {
        DEPOSIT,
        WITHDRAW
    }

    private final AppConfig config;
    private final GoalDto goal;
    private final Mode mode;
    private final ButtonType sendType;

    private final ComboBox<AccountDto> accountBox = new ComboBox<>();
    private final TextField amountField = new TextField();
    private final DatePicker datePicker = new DatePicker(LocalDate.now());
    private final TextField noteField = new TextField();

    private String resultSummary;

    public GoalTransferDialog(AppConfig config, List<AccountDto> accounts, GoalDto goal, Mode mode) {
        this.config = config;
        this.goal = goal;
        this.mode = mode;
        this.sendType = new ButtonType(mode == Mode.DEPOSIT ? "Пополнить" : "Снять",
                ButtonBar.ButtonData.OK_DONE);

        setTitle(mode == Mode.DEPOSIT ? "Пополнить цель" : "Снять с цели");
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
        Label goalLabel = new Label(goal.getName() + " · " + FormatUtil.money(goal.getSavedAmountMinor())
                + " из " + FormatUtil.money(goal.getTargetAmountMinor()));
        goalLabel.getStyleClass().add("section-title");

        List<AccountDto> sourceAccounts = new ArrayList<>(accounts);
        sourceAccounts.removeIf(AccountDto::isCreditCard);
        sourceAccounts.sort(Comparator.comparing(account -> account.getName() == null ? "" : account.getName()));
        accountBox.setItems(FXCollections.observableArrayList(sourceAccounts));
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
        if (!sourceAccounts.isEmpty()) {
            accountBox.getSelectionModel().selectFirst();
        }

        amountField.setPromptText(mode == Mode.WITHDRAW
                ? "До " + FormatUtil.money(goal.getSavedAmountMinor())
                : "0,00");
        amountField.setMaxWidth(Double.MAX_VALUE);
        datePicker.setValue(LocalDate.now());
        datePicker.setMaxWidth(Double.MAX_VALUE);
        noteField.setPromptText("Необязательно");
        noteField.setMaxWidth(Double.MAX_VALUE);

        GridPane grid = new GridPane();
        grid.setHgap(12);
        grid.setVgap(12);
        grid.setPadding(new Insets(16));
        grid.add(goalLabel, 0, 0, 2, 1);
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
    static String validate(boolean deposit, long amountMinor, long savedMinor) {
        if (amountMinor <= 0) {
            return "Введите сумму больше нуля.";
        }
        if (!deposit && amountMinor > savedMinor) {
            return "Нельзя снять больше, чем накоплено ("
                    + FormatUtil.money(savedMinor) + ").";
        }
        return null;
    }

    private void submit(Button sendButton) {
        AccountDto account = accountBox.getSelectionModel().getSelectedItem();
        if (account == null) {
            AlertUtil.error(getOwner(), "Проверьте данные", "Выберите счёт.");
            return;
        }
        long amountMinor = FormatUtil.parseAmountMinor(amountField.getText());
        String error = validate(mode == Mode.DEPOSIT, amountMinor, goal.getSavedAmountMinor());
        if (error != null) {
            AlertUtil.error(getOwner(), "Проверьте данные", error);
            return;
        }
        if (datePicker.getValue() == null) {
            AlertUtil.error(getOwner(), "Проверьте данные", "Выберите дату.");
            return;
        }

        String note = noteField.getText() == null ? "" : noteField.getText().trim();
        String occurredOn = datePicker.getValue().toString();
        String operationId = UUID.randomUUID().toString();
        String noteOrNull = note.isEmpty() ? null : note;

        sendButton.setDisable(true);
        String originalText = sendButton.getText();
        sendButton.setText(mode == Mode.DEPOSIT ? "Пополнение…" : "Снятие…");

        Call<GoalTransferResponse> call;
        if (mode == Mode.DEPOSIT) {
            call = ApiClient.service(config).depositToGoal(goal.getId(),
                    new GoalDepositRequest(account.getId(), amountMinor, occurredOn, noteOrNull, operationId));
        } else {
            call = ApiClient.service(config).withdrawFromGoal(goal.getId(),
                    new GoalWithdrawRequest(account.getId(), amountMinor, occurredOn, noteOrNull, operationId));
        }

        call.enqueue(new Callback<>() {
            @Override
            public void onResponse(Call<GoalTransferResponse> call, Response<GoalTransferResponse> response) {
                if (response.isSuccessful() && response.body() != null
                        && response.body().getGoal() != null) {
                    resultSummary = (mode == Mode.DEPOSIT ? "Пополнение цели: " : "Снятие с цели: ")
                            + goal.getName() + " · " + FormatUtil.money(amountMinor);
                    GoalDto result = response.body().getGoal();
                    Platform.runLater(() -> {
                        setResult(result);
                        close();
                    });
                } else {
                    String message = ApiErrors.message(response);
                    Platform.runLater(() -> {
                        restore(sendButton, originalText);
                        AlertUtil.error(getOwner(),
                                mode == Mode.DEPOSIT ? "Не удалось пополнить цель" : "Не удалось снять средства",
                                message);
                    });
                }
            }

            @Override
            public void onFailure(Call<GoalTransferResponse> call, Throwable throwable) {
                String message = ApiErrors.network(throwable);
                Platform.runLater(() -> {
                    restore(sendButton, originalText);
                    AlertUtil.error(getOwner(),
                            mode == Mode.DEPOSIT ? "Не удалось пополнить цель" : "Не удалось снять средства",
                            message);
                });
            }
        });
    }

    private static void restore(Button button, String text) {
        button.setDisable(false);
        button.setText(text == null || text.isEmpty() ? "Сохранить" : text);
    }

    public String getResultSummary() {
        return resultSummary;
    }
}
