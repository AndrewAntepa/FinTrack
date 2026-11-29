package com.andrew.fintrack.pc.view;

import com.andrew.fintrack.pc.config.AppConfig;
import com.andrew.fintrack.pc.network.ApiClient;
import com.andrew.fintrack.pc.network.ApiErrors;
import com.andrew.fintrack.pc.network.dto.AccountDto;
import com.andrew.fintrack.pc.network.dto.DebtDto;
import com.andrew.fintrack.pc.network.dto.DebtRepaymentDto;
import com.andrew.fintrack.pc.network.dto.DebtRepaymentListResponse;
import com.andrew.fintrack.pc.util.AlertUtil;
import com.andrew.fintrack.pc.util.FormatUtil;

import javafx.application.Platform;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.geometry.Insets;
import javafx.scene.control.ButtonBar;
import javafx.scene.control.ButtonType;
import javafx.scene.control.Dialog;
import javafx.scene.control.Label;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.layout.VBox;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import retrofit2.Call;
import retrofit2.Callback;
import retrofit2.Response;

/**
 * Read-only history of debt repayments.
 */
public final class DebtHistoryDialog extends Dialog<Void> {
    private final TableView<DebtRepaymentDto> table = new TableView<>();
    private final Label statusLabel = new Label("Загрузка…");
    private final Map<String, String> accountNames = new HashMap<>();

    public DebtHistoryDialog(AppConfig config, List<AccountDto> accounts, DebtDto debt) {
        setTitle("История погашений");
        setResizable(true);
        getDialogPane().getButtonTypes().add(
                new ButtonType("Закрыть", ButtonBar.ButtonData.CANCEL_CLOSE));
        getDialogPane().setContent(buildContent());
        getDialogPane().setPrefWidth(650);
        getDialogPane().setPrefHeight(420);
        AlertUtil.style(getDialogPane());

        for (AccountDto account : accounts) {
            accountNames.put(account.getId(), account.getName());
        }

        Label header = new Label(debt.getCounterparty() + " · остаток "
                + FormatUtil.money(debt.getRemainingAmountMinor()));
        header.getStyleClass().add("section-title");
        ((VBox) getDialogPane().getContent()).getChildren().add(0, header);

        load(config, debt.getId());
    }

    private VBox buildContent() {
        TableColumn<DebtRepaymentDto, String> date = new TableColumn<>("Дата");
        date.setCellValueFactory(cell -> new ReadOnlyStringWrapper(
                FormatUtil.date(cell.getValue().getOccurredOn())));
        date.setPrefWidth(110);

        TableColumn<DebtRepaymentDto, String> amount = new TableColumn<>("Сумма");
        amount.setCellValueFactory(cell -> new ReadOnlyStringWrapper(
                FormatUtil.money(cell.getValue().getAmountMinor())));
        amount.setPrefWidth(130);
        amount.setStyle("-fx-alignment: CENTER-RIGHT;");

        TableColumn<DebtRepaymentDto, String> account = new TableColumn<>("Счёт");
        account.setCellValueFactory(cell -> new ReadOnlyStringWrapper(
                accountNames.getOrDefault(cell.getValue().getAccountId(), "—")));
        account.setPrefWidth(160);

        TableColumn<DebtRepaymentDto, String> note = new TableColumn<>("Комментарий");
        note.setCellValueFactory(cell -> new ReadOnlyStringWrapper(
                cell.getValue().getNote() == null ? "" : cell.getValue().getNote()));

        table.getColumns().addAll(date, amount, account, note);
        table.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);
        table.setPlaceholder(new Label("Погашений пока нет"));

        statusLabel.getStyleClass().add("muted");
        VBox box = new VBox(10, table, statusLabel);
        box.setPadding(new Insets(16));
        VBox.setVgrow(table, javafx.scene.layout.Priority.ALWAYS);
        return box;
    }

    private void load(AppConfig config, String debtId) {
        ApiClient.service(config).getDebtRepayments(debtId)
                .enqueue(new Callback<>() {
                    @Override
                    public void onResponse(Call<DebtRepaymentListResponse> call,
                                           Response<DebtRepaymentListResponse> response) {
                        if (response.isSuccessful() && response.body() != null) {
                            List<DebtRepaymentDto> items = response.body().getItems();
                            Platform.runLater(() -> {
                                table.getItems().setAll(items);
                                statusLabel.setText("Погашений: " + items.size());
                            });
                        } else {
                            String message = ApiErrors.message(response);
                            Platform.runLater(() -> {
                                statusLabel.setText("Ошибка загрузки");
                                AlertUtil.error(getOwner(), "Не удалось загрузить историю", message);
                            });
                        }
                    }

                    @Override
                    public void onFailure(Call<DebtRepaymentListResponse> call, Throwable throwable) {
                        String message = ApiErrors.network(throwable);
                        Platform.runLater(() -> {
                            statusLabel.setText("Ошибка загрузки");
                            AlertUtil.error(getOwner(), "Не удалось загрузить историю", message);
                        });
                    }
                });
    }
}
