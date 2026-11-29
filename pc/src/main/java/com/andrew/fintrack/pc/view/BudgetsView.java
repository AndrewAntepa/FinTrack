package com.andrew.fintrack.pc.view;

import com.andrew.fintrack.pc.config.AppConfig;
import com.andrew.fintrack.pc.network.ApiClient;
import com.andrew.fintrack.pc.network.ApiErrors;
import com.andrew.fintrack.pc.network.dto.AccountDto;
import com.andrew.fintrack.pc.network.dto.AccountListResponse;
import com.andrew.fintrack.pc.network.dto.BudgetDto;
import com.andrew.fintrack.pc.network.dto.BudgetListResponse;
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
 * Monthly budgets CRUD.
 */
public final class BudgetsView extends BorderPane {
    private final AppConfig config;

    private final TableView<BudgetDto> table = new TableView<>();
    private final Label statusLabel = new Label();
    private final List<AccountDto> accounts = new ArrayList<>();
    private final Map<String, String> accountNames = new HashMap<>();

    public BudgetsView(AppConfig config) {
        this.config = config;

        setPadding(new Insets(16));
        setTop(buildToolbar());
        setCenter(buildTable());
        refresh();
    }

    private VBox buildToolbar() {
        Button add = new Button("+ Добавить");
        add.getStyleClass().add("primary-button");
        add.setOnAction(event -> openDialog(null));

        Button edit = new Button("Редактировать");
        edit.setOnAction(event -> {
            BudgetDto selected = table.getSelectionModel().getSelectedItem();
            if (selected == null) {
                warnSelect();
                return;
            }
            openDialog(selected);
        });

        Button delete = new Button("Удалить");
        delete.getStyleClass().add("danger-button");
        delete.setOnAction(event -> deleteSelected());

        Button refresh = new Button("Обновить");
        refresh.setOnAction(event -> refresh());

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        HBox actions = new HBox(8, spacer, refresh, edit, delete, add);
        actions.setAlignment(Pos.CENTER_RIGHT);

        Label title = new Label("Бюджеты");
        title.getStyleClass().add("section-title");

        HBox toolbar = new HBox(12, title, actions);
        HBox.setHgrow(actions, Priority.ALWAYS);

        statusLabel.getStyleClass().add("muted");
        VBox box = new VBox(8, toolbar, statusLabel);
        box.setPadding(new Insets(0, 0, 10, 0));
        return box;
    }

    private TableView<BudgetDto> buildTable() {
        TableColumn<BudgetDto, String> category = new TableColumn<>("Категория");
        category.setCellValueFactory(cell -> new ReadOnlyStringWrapper(cell.getValue().getCategory()));
        category.setPrefWidth(180);

        TableColumn<BudgetDto, String> limit = new TableColumn<>("Лимит");
        limit.setCellValueFactory(cell -> new ReadOnlyStringWrapper(
                FormatUtil.money(cell.getValue().getLimitMinor())));
        limit.setPrefWidth(140);
        limit.setStyle("-fx-alignment: CENTER-RIGHT;");

        TableColumn<BudgetDto, String> account = new TableColumn<>("Счёт");
        account.setCellValueFactory(cell -> new ReadOnlyStringWrapper(
                cell.getValue().getAccountId() == null
                        ? "Все счета"
                        : accountNames.getOrDefault(cell.getValue().getAccountId(), "—")));
        account.setPrefWidth(180);

        TableColumn<BudgetDto, String> active = new TableColumn<>("Активен");
        active.setCellValueFactory(cell -> new ReadOnlyStringWrapper(
                cell.getValue().isActive() ? "Да" : "Нет"));
        active.setPrefWidth(80);
        active.setStyle("-fx-alignment: CENTER;");

        TableColumn<BudgetDto, String> threshold = new TableColumn<>("Порог");
        threshold.setCellValueFactory(cell -> new ReadOnlyStringWrapper(
                cell.getValue().getWarningThresholdPercent() + "%"));
        threshold.setPrefWidth(80);
        threshold.setStyle("-fx-alignment: CENTER;");

        TableColumn<BudgetDto, String> used = new TableColumn<>("Использовано");
        used.setCellValueFactory(cell -> new ReadOnlyStringWrapper("—"));
        used.setPrefWidth(110);
        used.setStyle("-fx-alignment: CENTER-RIGHT;");

        table.getColumns().addAll(category, limit, account, active, threshold, used);
        table.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);
        table.setPlaceholder(new Label("Бюджетов пока нет"));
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
                        loadBudgets();
                    });
                } else {
                    String message = ApiErrors.message(response);
                    Platform.runLater(() -> {
                        AlertUtil.error(getScene() == null ? null : getScene().getWindow(),
                                "Не удалось загрузить счета", message);
                        loadBudgets();
                    });
                }
            }

            @Override
            public void onFailure(Call<AccountListResponse> call, Throwable throwable) {
                String message = ApiErrors.network(throwable);
                Platform.runLater(() -> {
                    AlertUtil.error(getScene() == null ? null : getScene().getWindow(),
                            "Не удалось загрузить счета", message);
                    loadBudgets();
                });
            }
        });
    }

    private void loadBudgets() {
        ApiClient.service(config).getBudgets().enqueue(new Callback<>() {
            @Override
            public void onResponse(Call<BudgetListResponse> call, Response<BudgetListResponse> response) {
                if (response.isSuccessful() && response.body() != null) {
                    List<BudgetDto> items = response.body().getItems();
                    Platform.runLater(() -> {
                        table.getItems().setAll(items);
                        statusLabel.setText("Бюджетов: " + items.size());
                    });
                } else {
                    String message = ApiErrors.message(response);
                    Platform.runLater(() -> {
                        statusLabel.setText("Ошибка загрузки");
                        AlertUtil.error(getScene() == null ? null : getScene().getWindow(),
                                "Не удалось загрузить бюджеты", message);
                    });
                }
            }

            @Override
            public void onFailure(Call<BudgetListResponse> call, Throwable throwable) {
                String message = ApiErrors.network(throwable);
                Platform.runLater(() -> {
                    statusLabel.setText("Ошибка загрузки");
                    AlertUtil.error(getScene() == null ? null : getScene().getWindow(),
                            "Не удалось загрузить бюджеты", message);
                });
            }
        });
    }

    private void openDialog(BudgetDto existing) {
        AddEditBudgetDialog dialog = new AddEditBudgetDialog(config, accounts, existing);
        if (getScene() != null) {
            dialog.initOwner(getScene().getWindow());
        }
        dialog.showAndWait().ifPresent(result -> refresh());
    }

    private void deleteSelected() {
        BudgetDto selected = table.getSelectionModel().getSelectedItem();
        if (selected == null) {
            warnSelect();
            return;
        }
        boolean confirmed = AlertUtil.confirm(getScene() == null ? null : getScene().getWindow(),
                "Удалить бюджет?",
                "Бюджет «" + selected.getCategory() + "» будет удалён.");
        if (!confirmed) {
            return;
        }
        ApiClient.service(config).deleteBudget(selected.getId()).enqueue(new Callback<>() {
            @Override
            public void onResponse(Call<Void> call, Response<Void> response) {
                if (response.isSuccessful()) {
                    Platform.runLater(BudgetsView.this::refresh);
                } else {
                    String message = ApiErrors.message(response);
                    Platform.runLater(() -> AlertUtil.error(getScene() == null ? null : getScene().getWindow(),
                            "Не удалось удалить бюджет", message));
                }
            }

            @Override
            public void onFailure(Call<Void> call, Throwable throwable) {
                String message = ApiErrors.network(throwable);
                Platform.runLater(() -> AlertUtil.error(getScene() == null ? null : getScene().getWindow(),
                        "Не удалось удалить бюджет", message));
            }
        });
    }

    private void warnSelect() {
        AlertUtil.error(getScene() == null ? null : getScene().getWindow(),
                "Бюджет не выбран", "Выберите строку в таблице.");
    }
}
