package com.andrew.fintrack.pc.view;

import com.andrew.fintrack.pc.config.AppConfig;
import com.andrew.fintrack.pc.network.ApiClient;
import com.andrew.fintrack.pc.network.ApiErrors;
import com.andrew.fintrack.pc.network.dto.AccountDto;
import com.andrew.fintrack.pc.network.dto.CreateGoalRequest;
import com.andrew.fintrack.pc.network.dto.GoalCreateResponse;
import com.andrew.fintrack.pc.network.dto.GoalDto;
import com.andrew.fintrack.pc.network.dto.UpdateGoalRequest;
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
import javafx.scene.control.DatePicker;
import javafx.scene.control.Dialog;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.Priority;
import javafx.util.StringConverter;

import java.time.LocalDate;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

import retrofit2.Call;
import retrofit2.Callback;
import retrofit2.Response;

/**
 * Creates or edits a savings goal. The initial saved amount is only editable
 * on creation (the server fixes it with a GOAL_INITIAL operation).
 */
public final class AddEditGoalDialog extends Dialog<GoalDto> {
    private static final List<String> PRIORITY_LABELS = List.of("Низкий", "Средний", "Высокий");

    private final AppConfig config;
    private final GoalDto existing;
    private final ButtonType saveType;

    private final TextField nameField = new TextField();
    private final TextField targetField = new TextField();
    private final DatePicker targetDate = new DatePicker();
    private final TextField descriptionField = new TextField();
    private final ComboBox<String> priorityBox = new ComboBox<>();
    private final CheckBox includeCheck = new CheckBox("Учитывать в общем балансе");
    private final TextField initialField = new TextField();
    private final ComboBox<AccountDto> initialAccountBox = new ComboBox<>();

    public AddEditGoalDialog(AppConfig config, List<AccountDto> accounts, GoalDto existing) {
        this.config = config;
        this.existing = existing;
        this.saveType = new ButtonType(existing == null ? "Создать" : "Сохранить",
                ButtonBar.ButtonData.OK_DONE);

        setTitle(existing == null ? "Новая цель" : "Редактировать цель");
        setResizable(true);
        getDialogPane().getButtonTypes().addAll(saveType, ButtonType.CANCEL);
        getDialogPane().setContent(buildForm(accounts));
        getDialogPane().setPrefWidth(470);
        AlertUtil.style(getDialogPane());

        Button saveButton = (Button) getDialogPane().lookupButton(saveType);
        saveButton.addEventFilter(ActionEvent.ACTION, event -> {
            event.consume();
            submit(saveButton);
        });
    }

    private GridPane buildForm(List<AccountDto> accounts) {
        nameField.setPromptText("Например, Отпуск");
        nameField.setMaxWidth(Double.MAX_VALUE);

        targetField.setPromptText("0,00");
        targetField.setMaxWidth(Double.MAX_VALUE);

        targetDate.setPromptText("Необязательно");
        targetDate.setMaxWidth(Double.MAX_VALUE);

        descriptionField.setPromptText("Необязательно");
        descriptionField.setMaxWidth(Double.MAX_VALUE);

        priorityBox.setItems(FXCollections.observableArrayList(PRIORITY_LABELS));
        priorityBox.getSelectionModel().select(1);
        priorityBox.setMaxWidth(Double.MAX_VALUE);

        includeCheck.setSelected(true);

        List<AccountDto> sourceAccounts = accounts.stream()
                .filter(account -> !account.isCreditCard())
                .toList();
        initialAccountBox.setItems(FXCollections.observableArrayList(sourceAccounts));
        initialAccountBox.setConverter(new StringConverter<>() {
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
        initialAccountBox.setMaxWidth(Double.MAX_VALUE);
        initialField.setPromptText("0,00 — необязательно");
        initialField.setMaxWidth(Double.MAX_VALUE);

        if (existing != null) {
            nameField.setText(existing.getName());
            targetField.setText(String.format(Locale.US, "%.2f", existing.getTargetAmountMinor() / 100.0));
            if (existing.getTargetOn() != null && !existing.getTargetOn().isBlank()) {
                try {
                    targetDate.setValue(LocalDate.parse(existing.getTargetOn()));
                } catch (Exception ignored) {
                    targetDate.setValue(null);
                }
            }
            descriptionField.setText(existing.getDescription() == null ? "" : existing.getDescription());
            priorityBox.getSelectionModel().select(priorityIndex(existing.getPriority()));
            includeCheck.setSelected(existing.isIncludeInTotal());
        }

        GridPane grid = new GridPane();
        grid.setHgap(12);
        grid.setVgap(12);
        grid.setPadding(new Insets(16));
        addRow(grid, 0, "Название", nameField);
        addRow(grid, 1, "Цель, ₽", targetField);
        addRow(grid, 2, "Дата цели", targetDate);
        addRow(grid, 3, "Описание", descriptionField);
        addRow(grid, 4, "Приоритет", priorityBox);

        int row = 5;
        if (existing == null) {
            addRow(grid, row++, "Начальная сумма, ₽", initialField);
            addRow(grid, row++, "Счёт списания", initialAccountBox);
        }
        grid.add(includeCheck, 1, row);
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
    static String validate(String name, long targetMinor, long initialMinor, AccountDto initialAccount) {
        if (name == null || name.trim().isEmpty()) {
            return "Введите название цели.";
        }
        if (targetMinor <= 0) {
            return "Целевая сумма должна быть больше нуля.";
        }
        if (initialMinor < 0) {
            return "Начальная сумма не может быть отрицательной.";
        }
        if (initialMinor > 0) {
            if (initialAccount == null) {
                return "Выберите счёт для начальной суммы.";
            }
            if (initialAccount.isCreditCard()) {
                return "Начальная сумма списывается с обычного счёта.";
            }
        }
        return null;
    }

    private void submit(Button saveButton) {
        String name = nameField.getText() == null ? "" : nameField.getText().trim();
        long targetMinor = FormatUtil.parseAmountMinor(targetField.getText());
        long initialMinor = existing == null ? FormatUtil.parseAmountMinor(initialField.getText()) : 0;
        AccountDto initialAccount = existing == null
                ? initialAccountBox.getSelectionModel().getSelectedItem() : null;

        String error = validate(name, targetMinor, initialMinor, initialAccount);
        if (error != null) {
            AlertUtil.error(getOwner(), "Проверьте данные", error);
            return;
        }

        String targetOn = targetDate.getValue() == null ? "" : targetDate.getValue().toString();
        String description = descriptionField.getText() == null ? "" : descriptionField.getText().trim();
        String priority = priorityCode(priorityBox.getSelectionModel().getSelectedIndex());
        boolean include = includeCheck.isSelected();

        saveButton.setDisable(true);
        String originalText = saveButton.getText();
        saveButton.setText("Сохранение…");

        if (existing == null) {
            Long initialSaved = initialMinor > 0 ? initialMinor : null;
            String fromAccountId = initialMinor > 0 ? initialAccount.getId() : null;
            String operationId = initialMinor > 0 ? UUID.randomUUID().toString() : null;
            CreateGoalRequest request = new CreateGoalRequest(
                    name, targetMinor, targetOn, description, null, priority, include,
                    initialSaved, fromAccountId, operationId);

            ApiClient.service(config).createGoal(request).enqueue(new Callback<>() {
                @Override
                public void onResponse(Call<GoalCreateResponse> call, Response<GoalCreateResponse> response) {
                    if (response.isSuccessful() && response.body() != null
                            && response.body().getGoal() != null) {
                        GoalDto result = response.body().getGoal();
                        Platform.runLater(() -> {
                            setResult(result);
                            close();
                        });
                    } else {
                        String message = ApiErrors.message(response);
                        Platform.runLater(() -> {
                            restore(saveButton, originalText);
                            AlertUtil.error(getOwner(), "Не удалось создать цель", message);
                        });
                    }
                }

                @Override
                public void onFailure(Call<GoalCreateResponse> call, Throwable throwable) {
                    String message = ApiErrors.network(throwable);
                    Platform.runLater(() -> {
                        restore(saveButton, originalText);
                        AlertUtil.error(getOwner(), "Не удалось создать цель", message);
                    });
                }
            });
        } else {
            UpdateGoalRequest request = new UpdateGoalRequest(
                    name, targetMinor, targetOn, description,
                    existing.getIcon(), priority, include);

            ApiClient.service(config).updateGoal(existing.getId(), request).enqueue(new Callback<>() {
                @Override
                public void onResponse(Call<GoalDto> call, Response<GoalDto> response) {
                    if (response.isSuccessful() && response.body() != null) {
                        GoalDto result = response.body();
                        Platform.runLater(() -> {
                            setResult(result);
                            close();
                        });
                    } else {
                        String message = ApiErrors.message(response);
                        Platform.runLater(() -> {
                            restore(saveButton, originalText);
                            AlertUtil.error(getOwner(), "Не удалось сохранить цель", message);
                        });
                    }
                }

                @Override
                public void onFailure(Call<GoalDto> call, Throwable throwable) {
                    String message = ApiErrors.network(throwable);
                    Platform.runLater(() -> {
                        restore(saveButton, originalText);
                        AlertUtil.error(getOwner(), "Не удалось сохранить цель", message);
                    });
                }
            });
        }
    }

    static int priorityIndex(String code) {
        if ("low".equalsIgnoreCase(code)) {
            return 0;
        }
        if ("high".equalsIgnoreCase(code)) {
            return 2;
        }
        return 1;
    }

    static String priorityCode(int index) {
        if (index == 0) {
            return "low";
        }
        if (index == 2) {
            return "high";
        }
        return "medium";
    }

    private static void restore(Button button, String text) {
        button.setDisable(false);
        button.setText(text == null || text.isEmpty() ? "Сохранить" : text);
    }
}
