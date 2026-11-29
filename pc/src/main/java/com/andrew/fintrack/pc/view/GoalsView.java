package com.andrew.fintrack.pc.view;

import com.andrew.fintrack.pc.config.AppConfig;
import com.andrew.fintrack.pc.network.ApiClient;
import com.andrew.fintrack.pc.network.ApiErrors;
import com.andrew.fintrack.pc.network.dto.AccountDto;
import com.andrew.fintrack.pc.network.dto.AccountListResponse;
import com.andrew.fintrack.pc.network.dto.GoalDto;
import com.andrew.fintrack.pc.network.dto.GoalListResponse;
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
import java.util.List;

import retrofit2.Call;
import retrofit2.Callback;
import retrofit2.Response;

/**
 * Savings goals CRUD with deposit/withdraw operations.
 */
public final class GoalsView extends BorderPane {
    private final AppConfig config;
    private final Runnable onChanged;

    private final TableView<GoalDto> table = new TableView<>();
    private final Label statusLabel = new Label();
    private final List<AccountDto> accounts = new ArrayList<>();

    public GoalsView(AppConfig config, Runnable onChanged) {
        this.config = config;
        this.onChanged = onChanged;

        setPadding(new Insets(16));
        setTop(buildToolbar());
        setCenter(buildTable());
        refresh();
    }

    private VBox buildToolbar() {
        Button deposit = new Button("Пополнить");
        deposit.getStyleClass().add("primary-button");
        deposit.setOnAction(event -> openTransfer(GoalTransferDialog.Mode.DEPOSIT));

        Button withdraw = new Button("Снять");
        withdraw.setOnAction(event -> openTransfer(GoalTransferDialog.Mode.WITHDRAW));

        Button edit = new Button("Редактировать");
        edit.setOnAction(event -> {
            GoalDto selected = table.getSelectionModel().getSelectedItem();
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
        HBox actions = new HBox(8, spacer, refresh, withdraw, deposit, edit, delete, add);
        actions.setAlignment(Pos.CENTER_RIGHT);

        Label title = new Label("Цели");
        title.getStyleClass().add("section-title");

        HBox toolbar = new HBox(12, title, actions);
        HBox.setHgrow(actions, Priority.ALWAYS);

        statusLabel.getStyleClass().add("muted");
        VBox box = new VBox(8, toolbar, statusLabel);
        box.setPadding(new Insets(0, 0, 10, 0));
        return box;
    }

    private TableView<GoalDto> buildTable() {
        TableColumn<GoalDto, String> name = new TableColumn<>("Название");
        name.setCellValueFactory(cell -> new ReadOnlyStringWrapper(cell.getValue().getName()));
        name.setPrefWidth(180);

        TableColumn<GoalDto, String> target = new TableColumn<>("Цель");
        target.setCellValueFactory(cell -> new ReadOnlyStringWrapper(
                FormatUtil.money(cell.getValue().getTargetAmountMinor())));
        target.setPrefWidth(130);
        target.setStyle("-fx-alignment: CENTER-RIGHT;");

        TableColumn<GoalDto, String> saved = new TableColumn<>("Накоплено");
        saved.setCellValueFactory(cell -> new ReadOnlyStringWrapper(
                FormatUtil.money(cell.getValue().getSavedAmountMinor())));
        saved.setPrefWidth(130);
        saved.setStyle("-fx-alignment: CENTER-RIGHT;");

        TableColumn<GoalDto, String> progress = new TableColumn<>("Прогресс");
        progress.setCellValueFactory(cell -> new ReadOnlyStringWrapper(
                cell.getValue().progressPercent() + "%"));
        progress.setPrefWidth(90);
        progress.setStyle("-fx-alignment: CENTER;");

        TableColumn<GoalDto, String> date = new TableColumn<>("Дата");
        date.setCellValueFactory(cell -> new ReadOnlyStringWrapper(
                FormatUtil.date(cell.getValue().getTargetOn())));
        date.setPrefWidth(110);

        TableColumn<GoalDto, String> priority = new TableColumn<>("Приоритет");
        priority.setCellValueFactory(cell -> new ReadOnlyStringWrapper(priorityLabel(
                cell.getValue().getPriority())));
        priority.setPrefWidth(100);

        TableColumn<GoalDto, String> status = new TableColumn<>("Статус");
        status.setCellValueFactory(cell -> new ReadOnlyStringWrapper(statusLabel(
                cell.getValue().getStatus())));
        status.setPrefWidth(110);

        table.getColumns().addAll(name, target, saved, progress, date, priority, status);
        table.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);
        table.setPlaceholder(new Label("Целей пока нет"));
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
                        loadGoals();
                    });
                } else {
                    String message = ApiErrors.message(response);
                    Platform.runLater(() -> {
                        AlertUtil.error(getScene() == null ? null : getScene().getWindow(),
                                "Не удалось загрузить счета", message);
                        loadGoals();
                    });
                }
            }

            @Override
            public void onFailure(Call<AccountListResponse> call, Throwable throwable) {
                String message = ApiErrors.network(throwable);
                Platform.runLater(() -> {
                    AlertUtil.error(getScene() == null ? null : getScene().getWindow(),
                            "Не удалось загрузить счета", message);
                    loadGoals();
                });
            }
        });
    }

    private void loadGoals() {
        ApiClient.service(config).getGoals().enqueue(new Callback<>() {
            @Override
            public void onResponse(Call<GoalListResponse> call, Response<GoalListResponse> response) {
                if (response.isSuccessful() && response.body() != null) {
                    List<GoalDto> items = response.body().getItems();
                    Platform.runLater(() -> {
                        table.getItems().setAll(items);
                        statusLabel.setText("Целей: " + items.size());
                    });
                } else {
                    String message = ApiErrors.message(response);
                    Platform.runLater(() -> {
                        statusLabel.setText("Ошибка загрузки");
                        AlertUtil.error(getScene() == null ? null : getScene().getWindow(),
                                "Не удалось загрузить цели", message);
                    });
                }
            }

            @Override
            public void onFailure(Call<GoalListResponse> call, Throwable throwable) {
                String message = ApiErrors.network(throwable);
                Platform.runLater(() -> {
                    statusLabel.setText("Ошибка загрузки");
                    AlertUtil.error(getScene() == null ? null : getScene().getWindow(),
                            "Не удалось загрузить цели", message);
                });
            }
        });
    }

    private void openDialog(GoalDto existing) {
        AddEditGoalDialog dialog = new AddEditGoalDialog(config, accounts, existing);
        if (getScene() != null) {
            dialog.initOwner(getScene().getWindow());
        }
        dialog.showAndWait().ifPresent(result -> {
            refresh();
            if (existing == null) {
                onChanged.run();
            }
        });
    }

    private void openTransfer(GoalTransferDialog.Mode mode) {
        GoalDto selected = table.getSelectionModel().getSelectedItem();
        if (selected == null) {
            warnSelect();
            return;
        }
        if (accounts.stream().noneMatch(account -> !account.isCreditCard())) {
            AlertUtil.error(getScene() == null ? null : getScene().getWindow(),
                    "Нет подходящего счёта", "Для операции с целью нужен обычный счёт.");
            return;
        }
        GoalTransferDialog dialog = new GoalTransferDialog(config, accounts, selected, mode);
        if (getScene() != null) {
            dialog.initOwner(getScene().getWindow());
        }
        dialog.showAndWait().ifPresent(result -> {
            AlertUtil.info(getScene() == null ? null : getScene().getWindow(),
                    mode == GoalTransferDialog.Mode.DEPOSIT ? "Цель пополнена" : "Средства сняты",
                    dialog.getResultSummary());
            refresh();
            onChanged.run();
        });
    }

    private void deleteSelected() {
        GoalDto selected = table.getSelectionModel().getSelectedItem();
        if (selected == null) {
            warnSelect();
            return;
        }
        boolean confirmed = AlertUtil.confirm(getScene() == null ? null : getScene().getWindow(),
                "Удалить цель?",
                "Цель «" + selected.getName() + "» будет удалена.");
        if (!confirmed) {
            return;
        }
        ApiClient.service(config).deleteGoal(selected.getId()).enqueue(new Callback<>() {
            @Override
            public void onResponse(Call<Void> call, Response<Void> response) {
                if (response.isSuccessful()) {
                    Platform.runLater(GoalsView.this::refresh);
                } else {
                    String message = ApiErrors.message(response);
                    Platform.runLater(() -> AlertUtil.error(getScene() == null ? null : getScene().getWindow(),
                            "Не удалось удалить цель", message));
                }
            }

            @Override
            public void onFailure(Call<Void> call, Throwable throwable) {
                String message = ApiErrors.network(throwable);
                Platform.runLater(() -> AlertUtil.error(getScene() == null ? null : getScene().getWindow(),
                        "Не удалось удалить цель", message));
            }
        });
    }

    private void warnSelect() {
        AlertUtil.error(getScene() == null ? null : getScene().getWindow(),
                "Цель не выбрана", "Выберите строку в таблице.");
    }

    static String priorityLabel(String priority) {
        if ("low".equalsIgnoreCase(priority)) {
            return "Низкий";
        }
        if ("high".equalsIgnoreCase(priority)) {
            return "Высокий";
        }
        return "Средний";
    }

    static String statusLabel(String status) {
        if ("completed".equalsIgnoreCase(status)) {
            return "Завершена";
        }
        if ("paused".equalsIgnoreCase(status)) {
            return "Приостановлена";
        }
        if ("archived".equalsIgnoreCase(status)) {
            return "Архив";
        }
        return "Активна";
    }
}
