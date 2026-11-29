package com.andrew.fintrack.pc.view;

import com.andrew.fintrack.pc.config.AppConfig;
import com.andrew.fintrack.pc.network.ApiClient;
import com.andrew.fintrack.pc.network.ApiErrors;
import com.andrew.fintrack.pc.network.dto.AccountDto;
import com.andrew.fintrack.pc.network.dto.BudgetDto;
import com.andrew.fintrack.pc.network.dto.CreateBudgetRequest;
import com.andrew.fintrack.pc.network.dto.UpdateBudgetRequest;
import com.andrew.fintrack.pc.util.AlertUtil;
import com.andrew.fintrack.pc.util.FormatUtil;

import javafx.application.Platform;
import javafx.collections.FXCollections;
import javafx.event.ActionEvent;
import javafx.geometry.Insets;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonBar;
import javafx.scene.control.ButtonType;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Dialog;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.Priority;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;

import retrofit2.Call;
import retrofit2.Callback;
import retrofit2.Response;

/**
 * Creates or edits a monthly category budget.
 */
public final class AddEditBudgetDialog extends Dialog<BudgetDto> {
    static final List<String> CATEGORIES = List.of(
            "Еда", "Продукты", "Транспорт", "Такси", "Жильё", "Подписки",
            "Покупки", "Развлечения", "Здоровье", "Образование", "Кредитная карта", "Другое");

    private final AppConfig config;
    private final BudgetDto existing;
    private final ButtonType saveType;

    private final ComboBox<String> categoryBox = new ComboBox<>();
    private final TextField limitField = new TextField();
    private final ComboBox<BudgetAccountChoice> accountBox = new ComboBox<>();
    private final CheckBox activeCheck = new CheckBox("Бюджет активен");
    private final TextField thresholdField = new TextField();

    public AddEditBudgetDialog(AppConfig config, List<AccountDto> accounts, BudgetDto existing) {
        this.config = config;
        this.existing = existing;
        this.saveType = new ButtonType(existing == null ? "Создать" : "Сохранить",
                ButtonBar.ButtonData.OK_DONE);

        setTitle(existing == null ? "Новый бюджет" : "Редактировать бюджет");
        setResizable(true);
        getDialogPane().getButtonTypes().addAll(saveType, ButtonType.CANCEL);
        getDialogPane().setContent(buildForm(accounts));
        getDialogPane().setPrefWidth(450);
        AlertUtil.style(getDialogPane());

        Button saveButton = (Button) getDialogPane().lookupButton(saveType);
        saveButton.addEventFilter(ActionEvent.ACTION, event -> {
            event.consume();
            submit(saveButton);
        });
    }

    private GridPane buildForm(List<AccountDto> accounts) {
        categoryBox.setItems(FXCollections.observableArrayList(CATEGORIES));
        categoryBox.setEditable(true);
        categoryBox.setMaxWidth(Double.MAX_VALUE);
        categoryBox.getSelectionModel().selectFirst();

        limitField.setPromptText("0,00");
        limitField.setMaxWidth(Double.MAX_VALUE);

        List<BudgetAccountChoice> choices = new ArrayList<>();
        choices.add(new BudgetAccountChoice(null, "Все счета"));
        for (AccountDto account : accounts) {
            choices.add(new BudgetAccountChoice(account.getId(), account.getName()));
        }
        accountBox.setItems(FXCollections.observableArrayList(choices));
        accountBox.getSelectionModel().selectFirst();
        accountBox.setMaxWidth(Double.MAX_VALUE);

        activeCheck.setSelected(true);
        thresholdField.setText("80");
        thresholdField.setMaxWidth(Double.MAX_VALUE);

        if (existing != null) {
            categoryBox.setValue(existing.getCategory());
            limitField.setText(String.format(Locale.US, "%.2f", existing.getLimitMinor() / 100.0));
            activeCheck.setSelected(existing.isActive());
            thresholdField.setText(String.valueOf(existing.getWarningThresholdPercent()));
            for (BudgetAccountChoice choice : choices) {
                if (Objects.equals(choice.id(), existing.getAccountId())) {
                    accountBox.getSelectionModel().select(choice);
                    break;
                }
            }
        }

        GridPane grid = new GridPane();
        grid.setHgap(12);
        grid.setVgap(12);
        grid.setPadding(new Insets(16));
        addRow(grid, 0, "Категория", categoryBox);
        addRow(grid, 1, "Лимит, ₽", limitField);
        addRow(grid, 2, "Счёт", accountBox);
        addRow(grid, 3, "Порог, %", thresholdField);
        grid.add(activeCheck, 1, 4);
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
    static String validate(String category, long limitMinor, int thresholdPercent) {
        if (category == null || category.trim().isEmpty()) {
            return "Выберите или введите категорию.";
        }
        if (limitMinor <= 0) {
            return "Лимит должен быть больше нуля.";
        }
        if (thresholdPercent < 1 || thresholdPercent > 100) {
            return "Порог уведомления должен быть от 1 до 100.";
        }
        return null;
    }

    private void submit(Button saveButton) {
        String category = categoryBox.getEditor().getText();
        if (category == null || category.trim().isEmpty()) {
            category = categoryBox.getValue();
        }
        category = category == null ? "" : category.trim();

        long limitMinor = FormatUtil.parseAmountMinor(limitField.getText());
        int threshold = parseIntOrDefault(thresholdField.getText(), 0);

        String error = validate(category, limitMinor, threshold);
        if (error != null) {
            AlertUtil.error(getOwner(), "Проверьте данные", error);
            return;
        }

        BudgetAccountChoice account = accountBox.getSelectionModel().getSelectedItem();
        String accountId = account == null ? null : account.id();

        saveButton.setDisable(true);
        String originalText = saveButton.getText();
        saveButton.setText("Сохранение…");

        Call<BudgetDto> call;
        if (existing == null) {
            call = ApiClient.service(config).createBudget(
                    new CreateBudgetRequest(category, limitMinor, accountId, activeCheck.isSelected(), threshold));
        } else {
            call = ApiClient.service(config).updateBudget(existing.getId(),
                    new UpdateBudgetRequest(category, limitMinor, accountId == null ? "" : accountId,
                            activeCheck.isSelected(), threshold));
        }

        call.enqueue(new Callback<>() {
            @Override
            public void onResponse(Call<BudgetDto> call, Response<BudgetDto> response) {
                if (response.isSuccessful() && response.body() != null) {
                    BudgetDto result = response.body();
                    Platform.runLater(() -> {
                        setResult(result);
                        close();
                    });
                } else {
                    String message = ApiErrors.message(response);
                    Platform.runLater(() -> {
                        restore(saveButton, originalText);
                        AlertUtil.error(getOwner(), "Не удалось сохранить бюджет", message);
                    });
                }
            }

            @Override
            public void onFailure(Call<BudgetDto> call, Throwable throwable) {
                String message = ApiErrors.network(throwable);
                Platform.runLater(() -> {
                    restore(saveButton, originalText);
                    AlertUtil.error(getOwner(), "Не удалось сохранить бюджет", message);
                });
            }
        });
    }

    private static int parseIntOrDefault(String value, int fallback) {
        try {
            return Integer.parseInt(value == null ? "" : value.trim());
        } catch (NumberFormatException e) {
            return fallback;
        }
    }

    private static void restore(Button button, String text) {
        button.setDisable(false);
        button.setText(text == null || text.isEmpty() ? "Сохранить" : text);
    }

    /** Combo-box item representing "all accounts" (null id). */
    public record BudgetAccountChoice(String id, String label) {
        @Override
        public String toString() {
            return label;
        }
    }
}
