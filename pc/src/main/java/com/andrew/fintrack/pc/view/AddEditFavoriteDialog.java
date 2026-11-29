package com.andrew.fintrack.pc.view;

import com.andrew.fintrack.pc.config.AppConfig;
import com.andrew.fintrack.pc.network.ApiClient;
import com.andrew.fintrack.pc.network.ApiErrors;
import com.andrew.fintrack.pc.network.dto.AccountDto;
import com.andrew.fintrack.pc.network.dto.CreateFavoriteRequest;
import com.andrew.fintrack.pc.network.dto.FavoriteDto;
import com.andrew.fintrack.pc.network.dto.UpdateFavoriteRequest;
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
import javafx.scene.control.Dialog;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.Priority;
import javafx.util.StringConverter;

import java.util.List;
import java.util.Locale;
import java.util.Objects;

import retrofit2.Call;
import retrofit2.Callback;
import retrofit2.Response;

/**
 * Creates or edits a favorite transaction template.
 */
public final class AddEditFavoriteDialog extends Dialog<FavoriteDto> {
    private static final List<String> SPENDING_LABELS = List.of(
            "Необходимые", "Желания", "Импульсивные", "Регулярные");

    private final AppConfig config;
    private final List<AccountDto> accounts;
    private final FavoriteDto existing;
    private final ButtonType saveType;

    private final TextField nameField = new TextField();
    private final ComboBox<String> typeBox = new ComboBox<>();
    private final TextField amountField = new TextField();
    private final ComboBox<String> categoryBox = new ComboBox<>();
    private final ComboBox<AccountDto> accountBox = new ComboBox<>();
    private final TextField noteField = new TextField();
    private final ComboBox<String> spendingBox = new ComboBox<>();

    public AddEditFavoriteDialog(AppConfig config, List<AccountDto> accounts, FavoriteDto existing) {
        this.config = config;
        this.accounts = accounts;
        this.existing = existing;
        this.saveType = new ButtonType(existing == null ? "Создать" : "Сохранить",
                ButtonBar.ButtonData.OK_DONE);

        setTitle(existing == null ? "Новый шаблон" : "Редактировать шаблон");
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
        nameField.setPromptText("Например, Кофе");
        nameField.setMaxWidth(Double.MAX_VALUE);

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

        noteField.setPromptText("Необязательно");
        noteField.setMaxWidth(Double.MAX_VALUE);

        spendingBox.setItems(FXCollections.observableArrayList(SPENDING_LABELS));
        spendingBox.getSelectionModel().selectFirst();
        spendingBox.setMaxWidth(Double.MAX_VALUE);

        if (existing != null) {
            nameField.setText(existing.getName());
            typeBox.getSelectionModel().select("income".equalsIgnoreCase(existing.getType()) ? 1 : 0);
            amountField.setText(String.format(Locale.US, "%.2f", existing.getAmountMinor() / 100.0));
            if (existing.getCategory() != null && !categoryBox.getItems().contains(existing.getCategory())) {
                categoryBox.getItems().add(existing.getCategory());
            }
            categoryBox.setValue(existing.getCategory());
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
        addRow(grid, 0, "Название", nameField);
        addRow(grid, 1, "Тип", typeBox);
        addRow(grid, 2, "Сумма, ₽", amountField);
        addRow(grid, 3, "Категория", categoryBox);
        addRow(grid, 4, "Счёт", accountBox);
        addRow(grid, 5, "Комментарий", noteField);
        addRow(grid, 6, "Тип траты", spendingBox);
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
    static String validate(String name, long amountMinor) {
        if (name == null || name.trim().isEmpty()) {
            return "Введите название шаблона.";
        }
        if (amountMinor <= 0) {
            return "Сумма должна быть больше нуля.";
        }
        return null;
    }

    private void submit(Button saveButton) {
        String name = nameField.getText() == null ? "" : nameField.getText().trim();
        long amountMinor = FormatUtil.parseAmountMinor(amountField.getText());
        String error = validate(name, amountMinor);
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

        boolean expense = isExpense();
        String type = expense ? "expense" : "income";
        String note = noteField.getText() == null ? "" : noteField.getText().trim();
        String spendingType = spendingCode(spendingBox.getSelectionModel().getSelectedIndex());

        saveButton.setDisable(true);
        String originalText = saveButton.getText();
        saveButton.setText("Сохранение…");

        Call<FavoriteDto> call;
        if (existing == null) {
            call = ApiClient.service(config).createFavorite(
                    new CreateFavoriteRequest(name, type, amountMinor, category,
                            account.getId(), note, spendingType));
        } else {
            call = ApiClient.service(config).updateFavorite(existing.getId(),
                    new UpdateFavoriteRequest(name, type, amountMinor, category,
                            account.getId(), note, spendingType));
        }

        call.enqueue(new Callback<>() {
            @Override
            public void onResponse(Call<FavoriteDto> call, Response<FavoriteDto> response) {
                if (response.isSuccessful() && response.body() != null) {
                    FavoriteDto result = response.body();
                    Platform.runLater(() -> {
                        setResult(result);
                        close();
                    });
                } else {
                    String message = ApiErrors.message(response);
                    Platform.runLater(() -> {
                        restore(saveButton, originalText);
                        AlertUtil.error(getOwner(), "Не удалось сохранить шаблон", message);
                    });
                }
            }

            @Override
            public void onFailure(Call<FavoriteDto> call, Throwable throwable) {
                String message = ApiErrors.network(throwable);
                Platform.runLater(() -> {
                    restore(saveButton, originalText);
                    AlertUtil.error(getOwner(), "Не удалось сохранить шаблон", message);
                });
            }
        });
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

    private boolean isExpense() {
        return typeBox.getSelectionModel().getSelectedIndex() != 1;
    }

    private static void restore(Button button, String text) {
        button.setDisable(false);
        button.setText(text == null || text.isEmpty() ? "Сохранить" : text);
    }
}
