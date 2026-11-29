package com.andrew.fintrack.pc.view;

import com.andrew.fintrack.pc.config.AppConfig;
import com.andrew.fintrack.pc.network.ApiClient;
import com.andrew.fintrack.pc.network.ApiErrors;
import com.andrew.fintrack.pc.network.dto.AccountDto;
import com.andrew.fintrack.pc.network.dto.AccountListResponse;
import com.andrew.fintrack.pc.network.dto.RecurringDto;
import com.andrew.fintrack.pc.network.dto.RecurringListResponse;
import com.andrew.fintrack.pc.network.dto.UpdateRecurringRequest;
import com.andrew.fintrack.pc.util.AlertUtil;
import com.andrew.fintrack.pc.util.FormatUtil;

import javafx.application.Platform;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import retrofit2.Call;
import retrofit2.Callback;
import retrofit2.Response;

/**
 * Recurring transaction templates. Generation belongs to the server scheduler.
 */
public final class RecurringView extends BorderPane {
    private final AppConfig config;

    private final TableView<RecurringDto> table = new TableView<>();
    private final Label statusLabel = new Label();
    private final List<AccountDto> accounts = new ArrayList<>();
    private final Map<String, String> accountNames = new HashMap<>();

    public RecurringView(AppConfig config) {
        this.config = config;

        setPadding(new Insets(16));
        setTop(buildToolbar());
        setCenter(buildTable());
        refresh();
    }

    private VBox buildToolbar() {
        Button toggle = new Button("Вкл/Выкл");
        toggle.setOnAction(event -> toggleSelected());

        Button edit = new Button("Редактировать");
        edit.setOnAction(event -> {
            RecurringDto selected = table.getSelectionModel().getSelectedItem();
            if (selected == null) {
                warnSelect();
                return;
            }
            openDialog(selected);
        });

        Button delete = new Button("Удалить");
        delete.getStyleClass().add("danger-button");
        delete.setOnAction(event -> deleteSelected());

        Button add = new Button("+ Добавить");
        add.getStyleClass().add("primary-button");
        add.setOnAction(event -> openDialog(null));

        Button refresh = new Button("Обновить");
        refresh.setOnAction(event -> refresh());

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        HBox actions = new HBox(8, spacer, refresh, toggle, edit, delete, add);
        actions.setAlignment(Pos.CENTER_RIGHT);

        Label title = new Label("Регулярные платежи");
        title.getStyleClass().add("section-title");
        HBox toolbar = new HBox(12, title, actions);
        HBox.setHgrow(actions, Priority.ALWAYS);

        statusLabel.getStyleClass().add("muted");
        VBox box = new VBox(8, toolbar, statusLabel);
        box.setPadding(new Insets(0, 0, 10, 0));
        return box;
    }

    private TableView<RecurringDto> buildTable() {
        TableColumn<RecurringDto, String> type = new TableColumn<>("Тип");
        type.setCellValueFactory(cell -> new ReadOnlyStringWrapper(
                FormatUtil.typeLabel(cell.getValue().getType())));
        type.setPrefWidth(90);

        TableColumn<RecurringDto, String> amount = new TableColumn<>("Сумма");
        amount.setCellValueFactory(cell -> new ReadOnlyStringWrapper(
                FormatUtil.money(cell.getValue().getAmountMinor())));
        amount.setPrefWidth(120);
        amount.setStyle("-fx-alignment: CENTER-RIGHT;");

        TableColumn<RecurringDto, String> category = new TableColumn<>("Категория");
        category.setCellValueFactory(cell -> new ReadOnlyStringWrapper(cell.getValue().getCategory()));
        category.setPrefWidth(140);

        TableColumn<RecurringDto, String> account = new TableColumn<>("Счёт");
        account.setCellValueFactory(cell -> new ReadOnlyStringWrapper(
                accountNames.getOrDefault(cell.getValue().getAccountId(), "—")));
        account.setPrefWidth(150);

        TableColumn<RecurringDto, String> frequency = new TableColumn<>("Частота");
        frequency.setCellValueFactory(cell -> new ReadOnlyStringWrapper(
                AddEditRecurringDialog.frequencyLabel(cell.getValue().getFrequency())));
        frequency.setPrefWidth(120);

        TableColumn<RecurringDto, String> next = new TableColumn<>("Следующий");
        next.setCellValueFactory(cell -> new ReadOnlyStringWrapper(
                FormatUtil.date(cell.getValue().getNextRunOn())));
        next.setPrefWidth(110);

        TableColumn<RecurringDto, String> active = new TableColumn<>("Активен");
        active.setCellValueFactory(cell -> new ReadOnlyStringWrapper(
                cell.getValue().isActive() ? "Да" : "Нет"));
        active.setPrefWidth(80);
        active.setStyle("-fx-alignment: CENTER;");

        table.getColumns().addAll(type, amount, category, account, frequency, next, active);
        table.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);
        table.setPlaceholder(new Label("Регулярных платежей пока нет"));
        return table;
    }

    public void refresh() {
        statusLabel.setText("Загрузка…");
        ApiClient.service(config).accounts().enqueue(new Callback<>() {
            @Override
            public void onResponse(Call<AccountListResponse> call, Response<AccountListResponse> response) {
                if (response.isSuccessful() && response.body() != null) {
                    List<AccountDto> items = response.body().getItems();
                    Platform.runLater(() -> {
                        accounts.clear();
                        accounts.addAll(items);
                        accountNames.clear();
                        for (AccountDto account : items) {
                            accountNames.put(account.getId(), account.getName());
                        }
                        loadRecurring();
                    });
                } else {
                    String message = ApiErrors.message(response);
                    Platform.runLater(() -> {
                        AlertUtil.error(getScene() == null ? null : getScene().getWindow(),
                                "Не удалось загрузить счета", message);
                        loadRecurring();
                    });
                }
            }

            @Override
            public void onFailure(Call<AccountListResponse> call, Throwable throwable) {
                String message = ApiErrors.network(throwable);
                Platform.runLater(() -> {
                    AlertUtil.error(getScene() == null ? null : getScene().getWindow(),
                            "Не удалось загрузить счета", message);
                    loadRecurring();
                });
            }
        });
    }

    private void loadRecurring() {
        ApiClient.service(config).getRecurring().enqueue(new Callback<>() {
            @Override
            public void onResponse(Call<RecurringListResponse> call, Response<RecurringListResponse> response) {
                if (response.isSuccessful() && response.body() != null) {
                    List<RecurringDto> items = response.body().getItems();
                    Platform.runLater(() -> {
                        table.getItems().setAll(items);
                        statusLabel.setText("Платежей: " + items.size());
                    });
                } else {
                    String message = ApiErrors.message(response);
                    Platform.runLater(() -> {
                        statusLabel.setText("Ошибка загрузки");
                        AlertUtil.error(getScene() == null ? null : getScene().getWindow(),
                                "Не удалось загрузить регулярные платежи", message);
                    });
                }
            }

            @Override
            public void onFailure(Call<RecurringListResponse> call, Throwable throwable) {
                String message = ApiErrors.network(throwable);
                Platform.runLater(() -> {
                    statusLabel.setText("Ошибка загрузки");
                    AlertUtil.error(getScene() == null ? null : getScene().getWindow(),
                            "Не удалось загрузить регулярные платежи", message);
                });
            }
        });
    }

    private void openDialog(RecurringDto existing) {
        if (accounts.isEmpty()) {
            AlertUtil.error(getScene() == null ? null : getScene().getWindow(),
                    "Нет счетов", "Сначала загрузите список счетов.");
            return;
        }
        AddEditRecurringDialog dialog = new AddEditRecurringDialog(config, accounts, existing);
        if (getScene() != null) {
            dialog.initOwner(getScene().getWindow());
        }
        dialog.showAndWait().ifPresent(result -> refresh());
    }

    private void toggleSelected() {
        RecurringDto selected = table.getSelectionModel().getSelectedItem();
        if (selected == null) {
            warnSelect();
            return;
        }
        UpdateRecurringRequest request = new UpdateRecurringRequest(
                null, null, null, null, null, null, !selected.isActive(), null, null);
        ApiClient.service(config).updateRecurring(selected.getId(), request)
                .enqueue(new Callback<>() {
                    @Override
                    public void onResponse(Call<RecurringDto> call, Response<RecurringDto> response) {
                        if (response.isSuccessful()) {
                            Platform.runLater(RecurringView.this::refresh);
                        } else {
                            String message = ApiErrors.message(response);
                            Platform.runLater(() -> AlertUtil.error(
                                    getScene() == null ? null : getScene().getWindow(),
                                    "Не удалось изменить активность", message));
                        }
                    }

                    @Override
                    public void onFailure(Call<RecurringDto> call, Throwable throwable) {
                        String message = ApiErrors.network(throwable);
                        Platform.runLater(() -> AlertUtil.error(
                                getScene() == null ? null : getScene().getWindow(),
                                "Не удалось изменить активность", message));
                    }
                });
    }

    private void deleteSelected() {
        RecurringDto selected = table.getSelectionModel().getSelectedItem();
        if (selected == null) {
            warnSelect();
            return;
        }
        boolean confirmed = AlertUtil.confirm(getScene() == null ? null : getScene().getWindow(),
                "Удалить регулярный платёж?",
                "Шаблон будет удалён, уже созданные операции останутся.");
        if (!confirmed) {
            return;
        }
        ApiClient.service(config).deleteRecurring(selected.getId()).enqueue(new Callback<>() {
            @Override
            public void onResponse(Call<Void> call, Response<Void> response) {
                if (response.isSuccessful()) {
                    Platform.runLater(RecurringView.this::refresh);
                } else {
                    String message = ApiErrors.message(response);
                    Platform.runLater(() -> AlertUtil.error(
                            getScene() == null ? null : getScene().getWindow(),
                            "Не удалось удалить платёж", message));
                }
            }

            @Override
            public void onFailure(Call<Void> call, Throwable throwable) {
                String message = ApiErrors.network(throwable);
                Platform.runLater(() -> AlertUtil.error(
                        getScene() == null ? null : getScene().getWindow(),
                        "Не удалось удалить платёж", message));
            }
        });
    }

    private void warnSelect() {
        AlertUtil.error(getScene() == null ? null : getScene().getWindow(),
                "Платёж не выбран", "Выберите строку в таблице.");
    }
}
