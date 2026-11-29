package com.andrew.fintrack.pc.view;

import com.andrew.fintrack.pc.config.AppConfig;
import com.andrew.fintrack.pc.network.ApiClient;
import com.andrew.fintrack.pc.network.ApiErrors;
import com.andrew.fintrack.pc.network.dto.CreateDebtRequest;
import com.andrew.fintrack.pc.network.dto.DebtDto;
import com.andrew.fintrack.pc.network.dto.UpdateDebtRequest;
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

import java.time.LocalDate;
import java.util.Locale;

import retrofit2.Call;
import retrofit2.Callback;
import retrofit2.Response;

/**
 * Creates or edits a debt. Direction and original amount are immutable after creation.
 */
public final class AddEditDebtDialog extends Dialog<DebtDto> {
    private static final String I_OWE = "i_owe";
    private static final String OWED_TO_ME = "owed_to_me";

    private final AppConfig config;
    private final DebtDto existing;
    private final ButtonType saveType;

    private final TextField counterpartyField = new TextField();
    private final ComboBox<String> directionBox = new ComboBox<>();
    private final TextField amountField = new TextField();
    private final TextField descriptionField = new TextField();
    private final DatePicker dueDate = new DatePicker();

    public AddEditDebtDialog(AppConfig config, DebtDto existing) {
        this.config = config;
        this.existing = existing;
        this.saveType = new ButtonType(existing == null ? "Создать" : "Сохранить",
                ButtonBar.ButtonData.OK_DONE);

        setTitle(existing == null ? "Новый долг" : "Редактировать долг");
        setResizable(true);
        getDialogPane().getButtonTypes().addAll(saveType, ButtonType.CANCEL);
        getDialogPane().setContent(buildForm());
        getDialogPane().setPrefWidth(450);
        AlertUtil.style(getDialogPane());

        Button saveButton = (Button) getDialogPane().lookupButton(saveType);
        saveButton.addEventFilter(ActionEvent.ACTION, event -> {
            event.consume();
            submit(saveButton);
        });
    }

    private GridPane buildForm() {
        counterpartyField.setPromptText("Имя человека или контакт");
        counterpartyField.setMaxWidth(Double.MAX_VALUE);

        directionBox.setItems(FXCollections.observableArrayList("Я должен", "Мне должны"));
        directionBox.getSelectionModel().selectFirst();
        directionBox.setMaxWidth(Double.MAX_VALUE);

        amountField.setPromptText("0,00");
        amountField.setMaxWidth(Double.MAX_VALUE);

        descriptionField.setPromptText("Необязательно");
        descriptionField.setMaxWidth(Double.MAX_VALUE);

        dueDate.setPromptText("Необязательно");
        dueDate.setMaxWidth(Double.MAX_VALUE);

        if (existing != null) {
            counterpartyField.setText(existing.getCounterparty());
            directionBox.getSelectionModel().select(
                    OWED_TO_ME.equalsIgnoreCase(existing.getDirection()) ? 1 : 0);
            amountField.setText(String.format(Locale.US, "%.2f",
                    existing.getOriginalAmountMinor() / 100.0));
            descriptionField.setText(existing.getDescription() == null ? "" : existing.getDescription());
            if (existing.getDueOn() != null && !existing.getDueOn().isBlank()) {
                try {
                    dueDate.setValue(LocalDate.parse(existing.getDueOn()));
                } catch (Exception ignored) {
                    dueDate.setValue(null);
                }
            }
            directionBox.setDisable(true);
            amountField.setDisable(true);
        }

        GridPane grid = new GridPane();
        grid.setHgap(12);
        grid.setVgap(12);
        grid.setPadding(new Insets(16));
        addRow(grid, 0, "Кто", counterpartyField);
        addRow(grid, 1, "Направление", directionBox);
        addRow(grid, 2, "Сумма, ₽", amountField);
        addRow(grid, 3, "Описание", descriptionField);
        addRow(grid, 4, "Срок", dueDate);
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
    static String validate(String counterparty, long amountMinor) {
        if (counterparty == null || counterparty.trim().isEmpty()) {
            return "Введите имя человека или контакт.";
        }
        if (amountMinor <= 0) {
            return "Сумма долга должна быть больше нуля.";
        }
        return null;
    }

    private void submit(Button saveButton) {
        String counterparty = counterpartyField.getText() == null
                ? "" : counterpartyField.getText().trim();
        long amountMinor = FormatUtil.parseAmountMinor(amountField.getText());

        String error = validate(counterparty, amountMinor);
        if (error != null) {
            AlertUtil.error(getOwner(), "Проверьте данные", error);
            return;
        }

        String description = descriptionField.getText() == null
                ? "" : descriptionField.getText().trim();
        String dueOn = dueDate.getValue() == null ? "" : dueDate.getValue().toString();
        String direction = directionBox.getSelectionModel().getSelectedIndex() == 1
                ? OWED_TO_ME : I_OWE;

        saveButton.setDisable(true);
        String originalText = saveButton.getText();
        saveButton.setText("Сохранение…");

        Call<DebtDto> call;
        if (existing == null) {
            call = ApiClient.service(config).createDebt(
                    new CreateDebtRequest(counterparty, direction, amountMinor, description, dueOn));
        } else {
            call = ApiClient.service(config).updateDebt(existing.getId(),
                    new UpdateDebtRequest(counterparty, description, dueOn));
        }

        call.enqueue(new Callback<>() {
            @Override
            public void onResponse(Call<DebtDto> call, Response<DebtDto> response) {
                if (response.isSuccessful() && response.body() != null) {
                    DebtDto result = response.body();
                    Platform.runLater(() -> {
                        setResult(result);
                        close();
                    });
                } else {
                    String message = ApiErrors.message(response);
                    Platform.runLater(() -> {
                        restore(saveButton, originalText);
                        AlertUtil.error(getOwner(), "Не удалось сохранить долг", message);
                    });
                }
            }

            @Override
            public void onFailure(Call<DebtDto> call, Throwable throwable) {
                String message = ApiErrors.network(throwable);
                Platform.runLater(() -> {
                    restore(saveButton, originalText);
                    AlertUtil.error(getOwner(), "Не удалось сохранить долг", message);
                });
            }
        });
    }

    private static void restore(Button button, String text) {
        button.setDisable(false);
        button.setText(text == null || text.isEmpty() ? "Сохранить" : text);
    }

    static String directionLabel(String direction) {
        return OWED_TO_ME.equalsIgnoreCase(direction) ? "Мне должны" : "Я должен";
    }
}
