package com.andrew.fintrack.pc.view;

import com.andrew.fintrack.pc.config.AppConfig;
import com.andrew.fintrack.pc.network.ApiClient;
import com.andrew.fintrack.pc.network.ApiErrors;
import com.andrew.fintrack.pc.network.dto.AccountDto;
import com.andrew.fintrack.pc.network.dto.AccountListResponse;
import com.andrew.fintrack.pc.network.dto.DebtDto;
import com.andrew.fintrack.pc.network.dto.DebtListResponse;
import com.andrew.fintrack.pc.util.AlertUtil;
import com.andrew.fintrack.pc.util.FormatUtil;

import javafx.application.Platform;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.collections.FXCollections;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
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
 * Debts CRUD with repayments and repayment history.
 */
public final class DebtsView extends BorderPane {
    private final AppConfig config;
    private final Runnable onChanged;

    private final TableView<DebtDto> table = new TableView<>();
    private final ComboBox<String> directionFilter = new ComboBox<>();
    private final Label statusLabel = new Label();
    private final List<AccountDto> accounts = new ArrayList<>();

    public DebtsView(AppConfig config, Runnable onChanged) {
        this.config = config;
        this.onChanged = onChanged;

        setPadding(new Insets(16));
        setTop(buildToolbar());
        setCenter(buildTable());
        refresh();
    }

    private VBox buildToolbar() {
        directionFilter.setItems(FXCollections.observableArrayList(
                "Все долги", "Я должен", "Мне должны"));
        directionFilter.getSelectionModel().selectFirst();
        directionFilter.setPrefWidth(160);
        directionFilter.valueProperty().addListener((observable, oldValue, newValue) -> loadDebts());

        Button repay = new Button("Погасить");
        repay.getStyleClass().add("primary-button");
        repay.setOnAction(event -> openRepayment());

        Button history = new Button("История");
        history.setOnAction(event -> openHistory());

        Button edit = new Button("Редактировать");
        edit.setOnAction(event -> {
            DebtDto selected = table.getSelectionModel().getSelectedItem();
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
        HBox actions = new HBox(8, refresh, history, repay, edit, delete, add);
        actions.setAlignment(Pos.CENTER_RIGHT);

        Label title = new Label("Долги");
        title.getStyleClass().add("section-title");

        HBox topRow = new HBox(12, title, spacer, labeled("Направление", directionFilter));
        topRow.setAlignment(Pos.CENTER_LEFT);

        statusLabel.getStyleClass().add("muted");
        VBox box = new VBox(8, topRow, actions, statusLabel);
        box.setPadding(new Insets(0, 0, 10, 0));
        return box;
    }

    private VBox labeled(String caption, javafx.scene.Node control) {
        Label label = new Label(caption);
        label.getStyleClass().add("field-label");
        VBox box = new VBox(4, label, control);
        return box;
    }

    private TableView<DebtDto> buildTable() {
        TableColumn<DebtDto, String> counterparty = new TableColumn<>("Кто");
        counterparty.setCellValueFactory(cell -> new ReadOnlyStringWrapper(
                cell.getValue().getCounterparty()));

        TableColumn<DebtDto, String> direction = new TableColumn<>("Направление");
        direction.setCellValueFactory(cell -> new ReadOnlyStringWrapper(
                AddEditDebtDialog.directionLabel(cell.getValue().getDirection())));
        direction.setPrefWidth(120);

        TableColumn<DebtDto, String> original = new TableColumn<>("Сумма");
        original.setCellValueFactory(cell -> new ReadOnlyStringWrapper(
                FormatUtil.money(cell.getValue().getOriginalAmountMinor())));
        original.setPrefWidth(120);
        original.setStyle("-fx-alignment: CENTER-RIGHT;");

        TableColumn<DebtDto, String> remaining = new TableColumn<>("Остаток");
        remaining.setCellValueFactory(cell -> new ReadOnlyStringWrapper(
                FormatUtil.money(cell.getValue().getRemainingAmountMinor())));
        remaining.setPrefWidth(120);
        remaining.setStyle("-fx-alignment: CENTER-RIGHT;");

        TableColumn<DebtDto, String> description = new TableColumn<>("Описание");
        description.setCellValueFactory(cell -> new ReadOnlyStringWrapper(
                cell.getValue().getDescription() == null ? "" : cell.getValue().getDescription()));

        TableColumn<DebtDto, String> dueOn = new TableColumn<>("Срок");
        dueOn.setCellValueFactory(cell -> new ReadOnlyStringWrapper(
                FormatUtil.date(cell.getValue().getDueOn())));
        dueOn.setPrefWidth(110);

        table.getColumns().addAll(counterparty, direction, original, remaining, description, dueOn);
        table.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);
        table.setPlaceholder(new Label("Долгов пока нет"));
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
                        loadDebts();
                    });
                } else {
                    String message = ApiErrors.message(response);
                    Platform.runLater(() -> {
                        AlertUtil.error(getScene() == null ? null : getScene().getWindow(),
                                "Не удалось загрузить счета", message);
                        loadDebts();
                    });
                }
            }

            @Override
            public void onFailure(Call<AccountListResponse> call, Throwable throwable) {
                String message = ApiErrors.network(throwable);
                Platform.runLater(() -> {
                    AlertUtil.error(getScene() == null ? null : getScene().getWindow(),
                            "Не удалось загрузить счета", message);
                    loadDebts();
                });
            }
        });
    }

    private void loadDebts() {
        String direction = null;
        int index = directionFilter.getSelectionModel().getSelectedIndex();
        if (index == 1) {
            direction = "i_owe";
        } else if (index == 2) {
            direction = "owed_to_me";
        }

        ApiClient.service(config).getDebts(direction).enqueue(new Callback<>() {
            @Override
            public void onResponse(Call<DebtListResponse> call, Response<DebtListResponse> response) {
                if (response.isSuccessful() && response.body() != null) {
                    List<DebtDto> items = response.body().getItems();
                    Platform.runLater(() -> {
                        table.getItems().setAll(items);
                        statusLabel.setText("Долгов: " + items.size());
                    });
                } else {
                    String message = ApiErrors.message(response);
                    Platform.runLater(() -> {
                        statusLabel.setText("Ошибка загрузки");
                        AlertUtil.error(getScene() == null ? null : getScene().getWindow(),
                                "Не удалось загрузить долги", message);
                    });
                }
            }

            @Override
            public void onFailure(Call<DebtListResponse> call, Throwable throwable) {
                String message = ApiErrors.network(throwable);
                Platform.runLater(() -> {
                    statusLabel.setText("Ошибка загрузки");
                    AlertUtil.error(getScene() == null ? null : getScene().getWindow(),
                            "Не удалось загрузить долги", message);
                });
            }
        });
    }

    private void openDialog(DebtDto existing) {
        AddEditDebtDialog dialog = new AddEditDebtDialog(config, existing);
        if (getScene() != null) {
            dialog.initOwner(getScene().getWindow());
        }
        dialog.showAndWait().ifPresent(result -> refresh());
    }

    private void openRepayment() {
        DebtDto selected = table.getSelectionModel().getSelectedItem();
        if (selected == null) {
            warnSelect();
            return;
        }
        if (accounts.isEmpty()) {
            AlertUtil.error(getScene() == null ? null : getScene().getWindow(),
                    "Нет счетов", "Сначала загрузите список счетов.");
            return;
        }
        DebtRepaymentDialog dialog = new DebtRepaymentDialog(config, accounts, selected);
        if (getScene() != null) {
            dialog.initOwner(getScene().getWindow());
        }
        dialog.showAndWait().ifPresent(result -> {
            AlertUtil.info(getScene() == null ? null : getScene().getWindow(),
                    "Долг погашен", dialog.getResultSummary());
            refresh();
            onChanged.run();
        });
    }

    private void openHistory() {
        DebtDto selected = table.getSelectionModel().getSelectedItem();
        if (selected == null) {
            warnSelect();
            return;
        }
        DebtHistoryDialog dialog = new DebtHistoryDialog(config, accounts, selected);
        if (getScene() != null) {
            dialog.initOwner(getScene().getWindow());
        }
        dialog.showAndWait();
    }

    private void deleteSelected() {
        DebtDto selected = table.getSelectionModel().getSelectedItem();
        if (selected == null) {
            warnSelect();
            return;
        }
        boolean confirmed = AlertUtil.confirm(getScene() == null ? null : getScene().getWindow(),
                "Удалить долг?",
                "Долг «" + selected.getCounterparty() + "» будет удалён.");
        if (!confirmed) {
            return;
        }
        ApiClient.service(config).deleteDebt(selected.getId()).enqueue(new Callback<>() {
            @Override
            public void onResponse(Call<Void> call, Response<Void> response) {
                if (response.isSuccessful()) {
                    Platform.runLater(DebtsView.this::refresh);
                } else {
                    String message = ApiErrors.message(response);
                    Platform.runLater(() -> AlertUtil.error(getScene() == null ? null : getScene().getWindow(),
                            "Не удалось удалить долг", message));
                }
            }

            @Override
            public void onFailure(Call<Void> call, Throwable throwable) {
                String message = ApiErrors.network(throwable);
                Platform.runLater(() -> AlertUtil.error(getScene() == null ? null : getScene().getWindow(),
                        "Не удалось удалить долг", message));
            }
        });
    }

    private void warnSelect() {
        AlertUtil.error(getScene() == null ? null : getScene().getWindow(),
                "Долг не выбран", "Выберите строку в таблице.");
    }
}
