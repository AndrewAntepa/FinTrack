package com.andrew.fintrack.pc.view;

import com.andrew.fintrack.pc.config.AppConfig;
import com.andrew.fintrack.pc.network.ApiClient;
import com.andrew.fintrack.pc.network.ApiErrors;
import com.andrew.fintrack.pc.network.dto.AccountDto;
import com.andrew.fintrack.pc.network.dto.AccountListResponse;
import com.andrew.fintrack.pc.network.dto.TransactionDto;
import com.andrew.fintrack.pc.network.dto.TransactionListResponse;
import com.andrew.fintrack.pc.network.dto.VoidTransactionRequest;
import com.andrew.fintrack.pc.network.dto.VoidTransactionResponse;
import com.andrew.fintrack.pc.util.AlertUtil;
import com.andrew.fintrack.pc.util.FormatUtil;
import com.andrew.fintrack.pc.util.TransactionDisplayHelper;

import javafx.application.Platform;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.collections.FXCollections;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.DatePicker;
import javafx.scene.control.Label;
import javafx.scene.control.TableCell;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import retrofit2.Call;
import retrofit2.Callback;
import retrofit2.Response;

/**
 * Transaction list with server-side filters and a create dialog.
 */
public final class TransactionsView extends BorderPane {
    private static final int PAGE_SIZE = 200;

    private final AppConfig config;
    private final Runnable onChanged;

    private final TableView<TransactionDto> table = new TableView<>();
    private final ComboBox<String> typeFilter = new ComboBox<>();
    private final ComboBox<AccountChoice> accountFilter = new ComboBox<>();
    private final DatePicker fromPicker = new DatePicker();
    private final DatePicker toPicker = new DatePicker();
    private final Label statusLabel = new Label();
    private final List<AccountDto> accounts = new ArrayList<>();
    private final Map<String, String> accountNames = new HashMap<>();

    public TransactionsView(AppConfig config, Runnable onChanged) {
        this.config = config;
        this.onChanged = onChanged;

        setPadding(new Insets(18, 22, 20, 22));
        getStyleClass().add("page");
        setTop(buildPageHeader());
        setCenter(buildTableCard());
        refresh();
    }

    private VBox buildPageHeader() {
        Label title = new Label("Операции");
        title.getStyleClass().add("page-title");
        Label subtitle = new Label("История доходов, расходов, переводов и погашений");
        subtitle.getStyleClass().add("page-subtitle");
        VBox header = new VBox(3, title, subtitle);
        header.setPadding(new Insets(0, 0, 5, 2));

        VBox box = new VBox(10, header, buildFilters());
        return box;
    }

    private VBox buildTableCard() {
        TableView<TransactionDto> tableView = buildTable();
        VBox card = new VBox(tableView);
        card.getStyleClass().addAll("card", "panel-card");
        card.setPadding(new Insets(8, 10, 10, 10));
        VBox.setVgrow(tableView, Priority.ALWAYS);
        return card;
    }

    private VBox buildFilters() {
        typeFilter.setItems(FXCollections.observableArrayList("Все типы", "Расход", "Доход"));
        typeFilter.getSelectionModel().selectFirst();
        typeFilter.setPrefWidth(130);

        accountFilter.setPrefWidth(220);
        accountFilter.getSelectionModel().selectFirst();

        fromPicker.setPromptText("с");
        toPicker.setPromptText("по");
        fromPicker.setPrefWidth(140);
        toPicker.setPrefWidth(140);

        Button apply = new Button("Применить");
        apply.getStyleClass().add("primary-button");
        apply.setOnAction(event -> loadTransactions());

        Button reset = new Button("Сбросить");
        reset.setOnAction(event -> {
            typeFilter.getSelectionModel().selectFirst();
            accountFilter.getSelectionModel().selectFirst();
            fromPicker.setValue(null);
            toPicker.setValue(null);
            loadTransactions();
        });

        Button add = new Button("+ Добавить");
        add.getStyleClass().add("primary-button");
        add.setOnAction(event -> openAddDialog());

        Button transfer = new Button("Перевод");
        transfer.setOnAction(event -> openTransferDialog());

        Button creditPayment = new Button("Погасить кредитку");
        creditPayment.setOnAction(event -> openCreditPaymentDialog(null, 0));

        Button voidButton = new Button("Сторно");
        voidButton.setOnAction(event -> voidSelected());

        Button deleteButton = new Button("Удалить");
        deleteButton.getStyleClass().add("danger-button");
        deleteButton.setOnAction(event -> deleteSelected());

        HBox primaryActions = new HBox(8, reset, apply, transfer, creditPayment, add);
        primaryActions.setAlignment(Pos.CENTER_LEFT);
        HBox destructiveActions = new HBox(8, voidButton, deleteButton);
        destructiveActions.setAlignment(Pos.CENTER_LEFT);
        HBox actions = new HBox(10, primaryActions, destructiveActions);
        actions.setAlignment(Pos.CENTER_LEFT);

        FlowPane fields = new FlowPane(10, 8,
                labeled("Тип", typeFilter),
                labeled("Счёт", accountFilter),
                labeled("Дата от", fromPicker),
                labeled("Дата до", toPicker));
        fields.setAlignment(Pos.CENTER_LEFT);

        VBox box = new VBox(10, fields, actions, statusLabel);
        box.getStyleClass().addAll("card", "filter-card");
        box.setPadding(new Insets(12, 14, 10, 14));
        statusLabel.getStyleClass().add("muted");
        return box;
    }

    private VBox labeled(String caption, javafx.scene.Node control) {
        Label label = new Label(caption);
        label.getStyleClass().add("field-label");
        VBox box = new VBox(4, label, control);
        return box;
    }

    private TableView<TransactionDto> buildTable() {
        TableColumn<TransactionDto, String> date = new TableColumn<>("Дата");
        date.setCellValueFactory(cell -> new ReadOnlyStringWrapper(
                FormatUtil.date(cell.getValue().getOccurredOn())));
        date.setPrefWidth(100);

        TableColumn<TransactionDto, String> type = new TableColumn<>("Тип");
        type.setCellValueFactory(cell -> new ReadOnlyStringWrapper(
                FormatUtil.typeLabel(cell.getValue().getType())));
        type.setPrefWidth(90);

        TableColumn<TransactionDto, String> amount = new TableColumn<>("Сумма");
        amount.setCellValueFactory(cell -> new ReadOnlyStringWrapper(
                FormatUtil.money(cell.getValue().getAmountMinor())));
        amount.setPrefWidth(130);
        amount.setStyle("-fx-alignment: CENTER-RIGHT;");
        amount.setCellFactory(column -> new TableCell<>() {
            @Override
            protected void updateItem(String value, boolean empty) {
                super.updateItem(value, empty);
                getStyleClass().removeAll("amount-income", "amount-expense");
                setText(empty ? null : value);
                if (!empty && getTableRow() != null && getTableRow().getItem() != null) {
                    getStyleClass().add("income".equalsIgnoreCase(getTableRow().getItem().getType())
                            ? "amount-income" : "amount-expense");
                }
            }
        });

        TableColumn<TransactionDto, String> category = new TableColumn<>("Категория");
        category.setCellValueFactory(cell -> new ReadOnlyStringWrapper(categoryLabel(cell.getValue())));
        category.setPrefWidth(140);

        TableColumn<TransactionDto, String> account = new TableColumn<>("Счёт");
        account.setCellValueFactory(cell -> new ReadOnlyStringWrapper(
                TransactionDisplayHelper.accountLabel(cell.getValue(), accountNames)));
        account.setPrefWidth(160);

        TableColumn<TransactionDto, String> note = new TableColumn<>("Комментарий");
        note.setCellValueFactory(cell -> new ReadOnlyStringWrapper(
                cell.getValue().getNote() == null ? "" : cell.getValue().getNote()));

        table.getColumns().addAll(date, type, amount, category, account, note);
        table.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);
        table.setPlaceholder(new Label("Операции не найдены"));
        return table;
    }

    public void refresh() {
        loadAccountsThenTransactions();
    }

    private void loadAccountsThenTransactions() {
        statusLabel.setText("Загрузка счетов…");
        ApiClient.service(config).accounts().enqueue(new Callback<>() {
            @Override
            public void onResponse(Call<AccountListResponse> call, Response<AccountListResponse> response) {
                if (response.isSuccessful() && response.body() != null) {
                    List<AccountDto> items = response.body().getItems();
                    Platform.runLater(() -> {
                        applyAccounts(items);
                        loadTransactions();
                    });
                } else {
                    String message = ApiErrors.message(response);
                    Platform.runLater(() -> {
                        statusLabel.setText("Ошибка загрузки счетов");
                        AlertUtil.error(getScene() == null ? null : getScene().getWindow(),
                                "Не удалось загрузить счета", message);
                        loadTransactions();
                    });
                }
            }

            @Override
            public void onFailure(Call<AccountListResponse> call, Throwable throwable) {
                String message = ApiErrors.network(throwable);
                Platform.runLater(() -> {
                    statusLabel.setText("Ошибка загрузки счетов");
                    AlertUtil.error(getScene() == null ? null : getScene().getWindow(),
                            "Не удалось загрузить счета", message);
                    loadTransactions();
                });
            }
        });
    }

    private void applyAccounts(List<AccountDto> items) {
        String selectedId = selectedAccountId();
        accounts.clear();
        accounts.addAll(items);
        accountNames.clear();
        List<AccountChoice> choices = new ArrayList<>();
        choices.add(new AccountChoice(null, "Все счета"));
        for (AccountDto account : items) {
            accountNames.put(account.getId(), account.getName());
            choices.add(new AccountChoice(account.getId(), account.getName()));
        }
        accountFilter.setItems(FXCollections.observableArrayList(choices));
        AccountChoice selection = choices.get(0);
        if (selectedId != null) {
            for (AccountChoice choice : choices) {
                if (selectedId.equals(choice.id())) {
                    selection = choice;
                    break;
                }
            }
        }
        accountFilter.getSelectionModel().select(selection);
    }

    private void loadTransactions() {
        LocalDate from = fromPicker.getValue();
        LocalDate to = toPicker.getValue();
        if (from != null && to != null && from.isAfter(to)) {
            AlertUtil.error(getScene() == null ? null : getScene().getWindow(),
                    "Неверный период", "Дата «от» не может быть позже даты «по».");
            return;
        }

        String type = null;
        int typeIndex = typeFilter.getSelectionModel().getSelectedIndex();
        if (typeIndex == 1) {
            type = "expense";
        } else if (typeIndex == 2) {
            type = "income";
        }

        statusLabel.setText("Загрузка операций…");
        ApiClient.service(config).transactions(
                        PAGE_SIZE, 0,
                        from == null ? null : from.toString(),
                        to == null ? null : to.toString(),
                        selectedAccountId(),
                        type)
                .enqueue(new Callback<>() {
                    @Override
                    public void onResponse(Call<TransactionListResponse> call,
                                           Response<TransactionListResponse> response) {
                        if (response.isSuccessful() && response.body() != null) {
                            List<TransactionDto> items = response.body().getItems();
                            List<TransactionDto> displayItems =
                                    TransactionDisplayHelper.prepareForDisplay(items);
                            Platform.runLater(() -> {
                                table.getItems().setAll(displayItems);
                                statusLabel.setText("Операций: " + displayItems.size());
                            });
                        } else {
                            String message = ApiErrors.message(response);
                            Platform.runLater(() -> {
                                statusLabel.setText("Ошибка загрузки");
                                AlertUtil.error(getScene() == null ? null : getScene().getWindow(),
                                        "Не удалось загрузить операции", message);
                            });
                        }
                    }

                    @Override
                    public void onFailure(Call<TransactionListResponse> call, Throwable throwable) {
                        String message = ApiErrors.network(throwable);
                        Platform.runLater(() -> {
                            statusLabel.setText("Ошибка загрузки");
                            AlertUtil.error(getScene() == null ? null : getScene().getWindow(),
                                    "Не удалось загрузить операции", message);
                        });
                    }
                });
    }

    private void openAddDialog() {
        if (accounts.isEmpty()) {
            AlertUtil.error(getScene() == null ? null : getScene().getWindow(),
                    "Нет счетов", "Сначала загрузите список счетов или создайте счёт на телефоне.");
            return;
        }
        AddTransactionDialog dialog = new AddTransactionDialog(config, accounts);
        if (getScene() != null) {
            dialog.initOwner(getScene().getWindow());
        }
        dialog.showAndWait().ifPresent(created -> {
            statusLabel.setText("Операция добавлена");
            onChanged.run();
        });
    }

    private void deleteSelected() {
        TransactionDto selected = table.getSelectionModel().getSelectedItem();
        if (!canModifySelected(selected)) {
            return;
        }
        boolean confirmed = AlertUtil.confirm(getScene() == null ? null : getScene().getWindow(),
                "Удалить операцию?",
                "Операция будет удалена, баланс счёта скорректирован. Продолжить?");
        if (!confirmed) {
            return;
        }
        ApiClient.service(config).deleteTransaction(selected.getId()).enqueue(new Callback<>() {
            @Override
            public void onResponse(Call<Void> call, Response<Void> response) {
                if (response.isSuccessful()) {
                    Platform.runLater(() -> {
                        statusLabel.setText("Операция удалена");
                        onChanged.run();
                    });
                } else {
                    String message = ApiErrors.message(response);
                    Platform.runLater(() -> AlertUtil.error(
                            getScene() == null ? null : getScene().getWindow(),
                            "Не удалось удалить операцию", message));
                }
            }

            @Override
            public void onFailure(Call<Void> call, Throwable throwable) {
                String message = ApiErrors.network(throwable);
                Platform.runLater(() -> AlertUtil.error(
                        getScene() == null ? null : getScene().getWindow(),
                        "Не удалось удалить операцию", message));
            }
        });
    }

    private void voidSelected() {
        TransactionDto selected = table.getSelectionModel().getSelectedItem();
        if (!canModifySelected(selected)) {
            return;
        }
        boolean confirmed = AlertUtil.confirm(getScene() == null ? null : getScene().getWindow(),
                "Сторнировать операцию?",
                "Будет создана обратная операция, исходная помечается удалённой. Продолжить?");
        if (!confirmed) {
            return;
        }
        VoidTransactionRequest request = new VoidTransactionRequest(UUID.randomUUID().toString());
        ApiClient.service(config).voidTransaction(selected.getId(), request).enqueue(new Callback<>() {
            @Override
            public void onResponse(Call<VoidTransactionResponse> call,
                                   Response<VoidTransactionResponse> response) {
                if (response.isSuccessful()) {
                    Platform.runLater(() -> {
                        statusLabel.setText("Операция сторнирована");
                        onChanged.run();
                    });
                } else {
                    String message = ApiErrors.message(response);
                    Platform.runLater(() -> AlertUtil.error(
                            getScene() == null ? null : getScene().getWindow(),
                            "Не удалось сторнировать операцию", message));
                }
            }

            @Override
            public void onFailure(Call<VoidTransactionResponse> call,
                                  Throwable throwable) {
                String message = ApiErrors.network(throwable);
                Platform.runLater(() -> AlertUtil.error(
                        getScene() == null ? null : getScene().getWindow(),
                        "Не удалось сторнировать операцию", message));
            }
        });
    }

    static boolean canModify(TransactionDto transaction) {
        if (transaction == null) {
            return false;
        }
        return "expense".equalsIgnoreCase(transaction.getType())
                || "income".equalsIgnoreCase(transaction.getType());
    }

    private boolean canModifySelected(TransactionDto selected) {
        if (selected == null) {
            AlertUtil.error(getScene() == null ? null : getScene().getWindow(),
                    "Операция не выбрана", "Выберите строку в таблице.");
            return false;
        }
        if (!canModify(selected)) {
            AlertUtil.error(getScene() == null ? null : getScene().getWindow(),
                    "Действие недоступно",
                    "Удалить или сторнировать можно только расход и доход.");
            return false;
        }
        return true;
    }

    private void openTransferDialog() {
        boolean hasSource = accounts.stream().anyMatch(account -> !account.isCreditCard());
        if (!hasSource || accounts.size() < 2) {
            AlertUtil.error(getScene() == null ? null : getScene().getWindow(),
                    "Недостаточно счетов",
                    "Для перевода нужны минимум два счёта, и счёт списания не должен быть кредитной картой.");
            return;
        }

        TransferDialog dialog = new TransferDialog(config, accounts);
        if (getScene() != null) {
            dialog.initOwner(getScene().getWindow());
        }
        boolean completed = dialog.showAndWait().isPresent();

        if (dialog.isCreditPaymentRequested()) {
            String creditId = dialog.getRequestedCreditAccountId();
            long amountMinor = dialog.getRequestedAmountMinor();
            Platform.runLater(() -> openCreditPaymentDialog(creditId, amountMinor));
            return;
        }

        if (completed) {
            AlertUtil.info(getScene() == null ? null : getScene().getWindow(),
                    "Перевод выполнен", dialog.getResultSummary());
            onChanged.run();
        }
    }

    private void openCreditPaymentDialog() {
        openCreditPaymentDialog(null, 0);
    }

    private void openCreditPaymentDialog(String preferredCreditAccountId, long preferredAmountMinor) {
        boolean hasCreditCard = accounts.stream().anyMatch(AccountDto::isCreditCard);
        boolean hasSource = accounts.stream().anyMatch(account -> !account.isCreditCard());
        if (!hasCreditCard || !hasSource) {
            AlertUtil.error(getScene() == null ? null : getScene().getWindow(),
                    "Нет подходящих счетов",
                    "Для погашения нужны кредитная карта и обычный счёт списания.");
            return;
        }

        CreditPaymentDialog dialog = new CreditPaymentDialog(
                config, accounts, preferredCreditAccountId, preferredAmountMinor);
        if (getScene() != null) {
            dialog.initOwner(getScene().getWindow());
        }
        dialog.showAndWait().ifPresent(result -> {
            AlertUtil.info(getScene() == null ? null : getScene().getWindow(),
                    "Кредитка погашена", dialog.getResultSummary());
            onChanged.run();
        });
    }

    private static String categoryLabel(TransactionDto transaction) {
        return FormatUtil.categoryLabel(transaction.getType(), transaction.getCategory());
    }

    private String selectedAccountId() {
        AccountChoice choice = accountFilter.getSelectionModel().getSelectedItem();
        return choice == null ? null : choice.id();
    }

    /** Combo-box item representing "all accounts". */
    public record AccountChoice(String id, String label) {
        @Override
        public String toString() {
            return label;
        }
    }
}
