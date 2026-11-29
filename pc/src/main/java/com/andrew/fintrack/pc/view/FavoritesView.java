package com.andrew.fintrack.pc.view;

import com.andrew.fintrack.pc.config.AppConfig;
import com.andrew.fintrack.pc.network.ApiClient;
import com.andrew.fintrack.pc.network.ApiErrors;
import com.andrew.fintrack.pc.network.dto.AccountDto;
import com.andrew.fintrack.pc.network.dto.AccountListResponse;
import com.andrew.fintrack.pc.network.dto.FavoriteDto;
import com.andrew.fintrack.pc.network.dto.FavoriteListResponse;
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
 * Favorite transaction templates with a quick "apply" action.
 */
public final class FavoritesView extends BorderPane {
    private final AppConfig config;
    private final Runnable onChanged;

    private final TableView<FavoriteDto> table = new TableView<>();
    private final Label statusLabel = new Label();
    private final List<AccountDto> accounts = new ArrayList<>();
    private final Map<String, String> accountNames = new HashMap<>();

    public FavoritesView(AppConfig config, Runnable onChanged) {
        this.config = config;
        this.onChanged = onChanged;

        setPadding(new Insets(16));
        setTop(buildToolbar());
        setCenter(buildTable());
        refresh();
    }

    private VBox buildToolbar() {
        Button apply = new Button("Применить");
        apply.getStyleClass().add("primary-button");
        apply.setOnAction(event -> applySelected());

        Button edit = new Button("Редактировать");
        edit.setOnAction(event -> {
            FavoriteDto selected = table.getSelectionModel().getSelectedItem();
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
        HBox actions = new HBox(8, spacer, refresh, edit, delete, apply, add);
        actions.setAlignment(Pos.CENTER_RIGHT);

        Label title = new Label("Избранное");
        title.getStyleClass().add("section-title");
        HBox toolbar = new HBox(12, title, actions);
        HBox.setHgrow(actions, Priority.ALWAYS);

        statusLabel.getStyleClass().add("muted");
        VBox box = new VBox(8, toolbar, statusLabel);
        box.setPadding(new Insets(0, 0, 10, 0));
        return box;
    }

    private TableView<FavoriteDto> buildTable() {
        TableColumn<FavoriteDto, String> name = new TableColumn<>("Название");
        name.setCellValueFactory(cell -> new ReadOnlyStringWrapper(cell.getValue().getName()));
        name.setPrefWidth(180);

        TableColumn<FavoriteDto, String> type = new TableColumn<>("Тип");
        type.setCellValueFactory(cell -> new ReadOnlyStringWrapper(
                FormatUtil.typeLabel(cell.getValue().getType())));
        type.setPrefWidth(90);

        TableColumn<FavoriteDto, String> amount = new TableColumn<>("Сумма");
        amount.setCellValueFactory(cell -> new ReadOnlyStringWrapper(
                FormatUtil.money(cell.getValue().getAmountMinor())));
        amount.setPrefWidth(130);
        amount.setStyle("-fx-alignment: CENTER-RIGHT;");

        TableColumn<FavoriteDto, String> category = new TableColumn<>("Категория");
        category.setCellValueFactory(cell -> new ReadOnlyStringWrapper(cell.getValue().getCategory()));
        category.setPrefWidth(150);

        TableColumn<FavoriteDto, String> account = new TableColumn<>("Счёт");
        account.setCellValueFactory(cell -> new ReadOnlyStringWrapper(
                accountNames.getOrDefault(cell.getValue().getAccountId(), "—")));
        account.setPrefWidth(160);

        table.getColumns().addAll(name, type, amount, category, account);
        table.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);
        table.setPlaceholder(new Label("Шаблонов пока нет"));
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
                        loadFavorites();
                    });
                } else {
                    String message = ApiErrors.message(response);
                    Platform.runLater(() -> {
                        AlertUtil.error(getScene() == null ? null : getScene().getWindow(),
                                "Не удалось загрузить счета", message);
                        loadFavorites();
                    });
                }
            }

            @Override
            public void onFailure(Call<AccountListResponse> call, Throwable throwable) {
                String message = ApiErrors.network(throwable);
                Platform.runLater(() -> {
                    AlertUtil.error(getScene() == null ? null : getScene().getWindow(),
                            "Не удалось загрузить счета", message);
                    loadFavorites();
                });
            }
        });
    }

    private void loadFavorites() {
        ApiClient.service(config).getFavorites().enqueue(new Callback<>() {
            @Override
            public void onResponse(Call<FavoriteListResponse> call, Response<FavoriteListResponse> response) {
                if (response.isSuccessful() && response.body() != null) {
                    List<FavoriteDto> items = response.body().getItems();
                    Platform.runLater(() -> {
                        table.getItems().setAll(items);
                        statusLabel.setText("Шаблонов: " + items.size());
                    });
                } else {
                    String message = ApiErrors.message(response);
                    Platform.runLater(() -> {
                        statusLabel.setText("Ошибка загрузки");
                        AlertUtil.error(getScene() == null ? null : getScene().getWindow(),
                                "Не удалось загрузить избранное", message);
                    });
                }
            }

            @Override
            public void onFailure(Call<FavoriteListResponse> call, Throwable throwable) {
                String message = ApiErrors.network(throwable);
                Platform.runLater(() -> {
                    statusLabel.setText("Ошибка загрузки");
                    AlertUtil.error(getScene() == null ? null : getScene().getWindow(),
                            "Не удалось загрузить избранное", message);
                });
            }
        });
    }

    private void openDialog(FavoriteDto existing) {
        if (accounts.isEmpty()) {
            AlertUtil.error(getScene() == null ? null : getScene().getWindow(),
                    "Нет счетов", "Сначала загрузите список счетов.");
            return;
        }
        AddEditFavoriteDialog dialog = new AddEditFavoriteDialog(config, accounts, existing);
        if (getScene() != null) {
            dialog.initOwner(getScene().getWindow());
        }
        dialog.showAndWait().ifPresent(result -> refresh());
    }

    private void applySelected() {
        FavoriteDto selected = table.getSelectionModel().getSelectedItem();
        if (selected == null) {
            warnSelect();
            return;
        }
        if (accounts.isEmpty()) {
            AlertUtil.error(getScene() == null ? null : getScene().getWindow(),
                    "Нет счетов", "Сначала загрузите список счетов.");
            return;
        }
        AddTransactionDialog dialog = new AddTransactionDialog(config, accounts, selected);
        if (getScene() != null) {
            dialog.initOwner(getScene().getWindow());
        }
        dialog.showAndWait().ifPresent(created -> {
            statusLabel.setText("Операция создана: " + selected.getName());
            onChanged.run();
        });
    }

    private void deleteSelected() {
        FavoriteDto selected = table.getSelectionModel().getSelectedItem();
        if (selected == null) {
            warnSelect();
            return;
        }
        boolean confirmed = AlertUtil.confirm(getScene() == null ? null : getScene().getWindow(),
                "Удалить шаблон?",
                "Шаблон «" + selected.getName() + "» будет удалён.");
        if (!confirmed) {
            return;
        }
        ApiClient.service(config).deleteFavorite(selected.getId()).enqueue(new Callback<>() {
            @Override
            public void onResponse(Call<Void> call, Response<Void> response) {
                if (response.isSuccessful()) {
                    Platform.runLater(FavoritesView.this::refresh);
                } else {
                    String message = ApiErrors.message(response);
                    Platform.runLater(() -> AlertUtil.error(getScene() == null ? null : getScene().getWindow(),
                            "Не удалось удалить шаблон", message));
                }
            }

            @Override
            public void onFailure(Call<Void> call, Throwable throwable) {
                String message = ApiErrors.network(throwable);
                Platform.runLater(() -> AlertUtil.error(getScene() == null ? null : getScene().getWindow(),
                        "Не удалось удалить шаблон", message));
            }
        });
    }

    private void warnSelect() {
        AlertUtil.error(getScene() == null ? null : getScene().getWindow(),
                "Шаблон не выбран", "Выберите строку в таблице.");
    }
}
