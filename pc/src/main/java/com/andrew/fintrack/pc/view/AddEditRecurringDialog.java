package com.andrew.fintrack.pc.view;

import com.andrew.fintrack.pc.config.AppConfig;
import com.andrew.fintrack.pc.network.ApiClient;
import com.andrew.fintrack.pc.network.ApiErrors;
import com.andrew.fintrack.pc.network.dto.AccountDto;
import com.andrew.fintrack.pc.network.dto.CreateRecurringRequest;
import com.andrew.fintrack.pc.network.dto.RecurringDto;
import com.andrew.fintrack.pc.network.dto.UpdateRecurringRequest;
import com.andrew.fintrack.pc.util.AlertUtil;
import com.andrew.fintrack.pc.util.Categories;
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
import java.util.List;
import java.util.Locale;
import java.util.Objects;

import retrofit2.Call;
import retrofit2.Callback;
import retrofit2.Response;

/**
 * Creates or edits a recurring transaction template. Generation is performed
 * by the server scheduler, not by the PC client.
 */
public final class AddEditRecurringDialog extends Dialog<RecurringDto> {
    private static final List<String> FREQUENCY_LABELS = List.of(
            "Ежедневно", "Еженедельно", "Ежемесячно", "Ежегодно");
    private static final List<String> SPENDING_LABELS = List.of(
            "Необходимые", "Желания", "Импульсивные", "Регулярные");

    private final AppConfig config;
    private final List<AccountDto> accounts;
    private final RecurringDto existing;
    private final ButtonType saveType;

    private final ComboBox<String> typeBox = new ComboBox<>();
    private final TextField amountField = new TextField();
    private final ComboBox<String> categoryBox = new ComboBox<>();
    private final ComboBox<AccountDto> accountBox = new ComboBox<>();
    private final ComboBox<String> frequencyBox = new ComboBox<>();
    private final DatePicker startDate = new DatePicker(LocalDate.now());
    private final DatePicker endDate = new DatePicker();
    private final TextField noteField = new TextField();
    private final ComboBox<String> spendingBox = new ComboBox<>();

    public AddEditRecurringDialog(AppConfig config, List<AccountDto> accounts, RecurringDto existing) {
        this.config = config;
        this.accounts = accounts;
        this.existing = existing;
        this.saveType = new ButtonType(existing == null ? "Создать" : "Сохранить",
                ButtonBar.ButtonData.OK_DONE);

        setTitle(existing == null ? "Новый регулярный платёж" : "Редактировать регулярный платёж");
        setResizable(true);
        getDialogPane().getButtonTypes().addAll(saveType, ButtonType.CANCEL);
        getDialogPane().setContent(buildForm());
        getDialogPane().setPrefWidth(470);
        AlertUtil.style(getDialogPane());

        Button saveButton = (Button) getDialogPane().lookupButton(saveType);
        saveButton.addEventFilter(ActionEvent.ACTION, event -> {
            event.consume();
            submit(saveButton);
        });
    }

    private GridPane buildForm() {
        typeBox.setItems(FXCollections.observableArrayList("Расход", "Доход"));
        typeBox.getSelectionModel().selectFirst();
        typeBox.setMaxWidth(Double.MAX_VALUE);
        typeBox.valueProperty().addListener((observable, oldValue, newValue) -> {
            categoryBox.getItems().setAll(isExpense() ? Categories.expense() : Categories.income());
            categoryBox.getSelectionModel().selectFirst();
        });

        categoryBox.getItems().setAll(Categories.expense());
        categoryBox.getSelectionModel().selectFirst();
        categoryBox.setMaxWidth(Double.MAX_VALUE);

        amountField.setPromptText("0,00");
        amountField.setMaxWidth(Double.MAX_VALUE);

        accountBox.setItems(FXCollections.observableArrayList(accounts));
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

        frequencyBox.setItems(FXCollections.observableArrayList(FREQUENCY_LABELS));
        frequencyBox.getSelectionModel().select(2);
        frequencyBox.setMaxWidth(Double.MAX_VALUE);

        startDate.setValue(LocalDate.now());
        startDate.setMaxWidth(Double.MAX_VALUE);
        endDate.setPromptText("Необязательно");
        endDate.setMaxWidth(Double.MAX_VALUE);

        noteField.setPromptText("Необязательно");
        noteField.setMaxWidth(Double.MAX_VALUE);

        spendingBox.setItems(FXCollections.observableArrayList(SPENDING_LABELS));
        spendingBox.getSelectionModel().selectFirst();
        spendingBox.setMaxWidth(Double.MAX_VALUE);

        if (existing != null) {
            typeBox.getSelectionModel().select("income".equalsIgnoreCase(existing.getType()) ? 1 : 0);
            amountField.setText(String.format(Locale.US, "%.2f", existing.getAmountMinor() / 100.0));
            if (existing.getCategory() != null && !categoryBox.getItems().contains(existing.getCategory())) {
                categoryBox.getItems().add(existing.getCategory());
            }
            categoryBox.setValue(existing.getCategory());
            frequencyBox.getSelectionModel().select(frequencyIndex(existing.getFrequency()));
            if (existing.getStartOn() != null) {
                try {
                    startDate.setValue(LocalDate.parse(existing.getStartOn()));
                } catch (Exception ignored) {
                    startDate.setValue(LocalDate.now());
                }
            }
            if (existing.getEndOn() != null && !existing.getEndOn().isBlank()) {
                try {
                    endDate.setValue(LocalDate.parse(existing.getEndOn()));
                } catch (Exception ignored) {
                    endDate.setValue(null);
                }
            }
            noteField.setText(existing.getNote() == null ? "" : existing.getNote());
            spendingBox.getSelectionModel().select(spendingIndex(existing.getSpendingType()));
            for (AccountDto account : accounts) {
                if (Objects.equals(account.getId(), existing.getAccountId())) {
                    accountBox.getSelectionModel().select(account);
                    break;
                }
            }
        }

        GridPane grid = new GridPane();
        grid.setHgap(12);
        grid.setVgap(12);
        grid.setPadding(new Insets(16));
        addRow(grid, 0, "Тип", typeBox);
        addRow(grid, 1, "Сумма, ₽", amountField);
        addRow(grid, 2, "Категория", categoryBox);
        addRow(grid, 3, "Счёт", accountBox);
        addRow(grid, 4, "Частота", frequencyBox);
        addRow(grid, 5, "Начало", startDate);
        addRow(grid, 6, "Окончание", endDate);
        addRow(grid, 7, "Комментарий", noteField);
        addRow(grid, 8, "Тип траты", spendingBox);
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
    static String validate(long amountMinor, LocalDate startOn) {
        if (amountMinor <= 0) {
            return "Сумма должна быть больше нуля.";
        }
        if (startOn == null) {
            return "Выберите дату начала.";
        }
        return null;
    }

    private void submit(Button saveButton) {
        long amountMinor = FormatUtil.parseAmountMinor(amountField.getText());
        String error = validate(amountMinor, startDate.getValue());
        if (error != null) {
            AlertUtil.error(getOwner(), "Проверьте данные", error);
            return;
        }
        AccountDto account = accountBox.getSelectionModel().getSelectedItem();
        if (account == null) {
            AlertUtil.error(getOwner(), "Проверьте данные", "Выберите счёт.");
            return;
        }
        String category = categoryBox.getValue();
        if (category == null || category.trim().isEmpty()) {
            AlertUtil.error(getOwner(), "Проверьте данные", "Выберите категорию.");
            return;
        }
        if (endDate.getValue() != null && endDate.getValue().isBefore(startDate.getValue())) {
            AlertUtil.error(getOwner(), "Проверьте данные",
                    "Дата окончания не может быть раньше даты начала.");
            return;
        }

        boolean expense = isExpense();
        String type = expense ? "expense" : "income";
        String frequency = frequencyCode(frequencyBox.getSelectionModel().getSelectedIndex());
        String startOn = startDate.getValue().toString();
        String endOn = endDate.getValue() == null ? "" : endDate.getValue().toString();
        String note = noteField.getText() == null ? "" : noteField.getText().trim();
        String spendingType = spendingCode(spendingBox.getSelectionModel().getSelectedIndex());

        saveButton.setDisable(true);
        String originalText = saveButton.getText();
        saveButton.setText("Сохранение…");

        Call<RecurringDto> call;
        if (existing == null) {
            call = ApiClient.service(config).createRecurring(new CreateRecurringRequest(
                    type, amountMinor, category, account.getId(), frequency,
                    startOn, endOn, note, spendingType));
        } else {
            call = ApiClient.service(config).updateRecurring(existing.getId(),
                    new UpdateRecurringRequest(amountMinor, category, account.getId(), frequency,
                            startOn, endOn, existing.isActive(), note, spendingType));
        }

        call.enqueue(new Callback<>() {
            @Override
            public void onResponse(Call<RecurringDto> call, Response<RecurringDto> response) {
                if (response.isSuccessful() && response.body() != null) {
                    RecurringDto result = response.body();
                    Platform.runLater(() -> {
                        setResult(result);
                        close();
                    });
                } else {
                    String message = ApiErrors.message(response);
                    Platform.runLater(() -> {
                        restore(saveButton, originalText);
                        AlertUtil.error(getOwner(), "Не удалось сохранить платёж", message);
                    });
                }
            }

            @Override
            public void onFailure(Call<RecurringDto> call, Throwable throwable) {
                String message = ApiErrors.network(throwable);
                Platform.runLater(() -> {
                    restore(saveButton, originalText);
                    AlertUtil.error(getOwner(), "Не удалось сохранить платёж", message);
                });
            }
        });
    }

    private boolean isExpense() {
        return typeBox.getSelectionModel().getSelectedIndex() != 1;
    }

    static String frequencyCode(int index) {
        switch (index) {
            case 0:
                return "daily";
            case 1:
                return "weekly";
            case 3:
                return "yearly";
            default:
                return "monthly";
        }
    }

    static int frequencyIndex(String code) {
        if ("daily".equalsIgnoreCase(code)) {
            return 0;
        }
        if ("weekly".equalsIgnoreCase(code)) {
            return 1;
        }
        if ("yearly".equalsIgnoreCase(code)) {
            return 3;
        }
        return 2;
    }

    static String frequencyLabel(String code) {
        return FREQUENCY_LABELS.get(frequencyIndex(code));
    }

    static String spendingCode(int index) {
        switch (index) {
            case 1:
                return "wants";
            case 2:
                return "impulsive";
            case 3:
                return "regular";
            default:
                return "necessary";
        }
    }

    static int spendingIndex(String code) {
        if ("wants".equalsIgnoreCase(code)) {
            return 1;
        }
        if ("impulsive".equalsIgnoreCase(code)) {
            return 2;
        }
        if ("regular".equalsIgnoreCase(code)) {
            return 3;
        }
        return 0;
    }

    private static void restore(Button button, String text) {
        button.setDisable(false);
        button.setText(text == null || text.isEmpty() ? "Сохранить" : text);
    }
}
