package com.andrew.fintrack.pc.view;

import com.andrew.fintrack.pc.config.AppConfig;
import com.andrew.fintrack.pc.network.ApiClient;
import com.andrew.fintrack.pc.network.ApiErrors;
import com.andrew.fintrack.pc.network.dto.AccountDto;
import com.andrew.fintrack.pc.network.dto.AccountListResponse;
import com.andrew.fintrack.pc.network.dto.TransactionDto;
import com.andrew.fintrack.pc.network.dto.TransactionListResponse;
import com.andrew.fintrack.pc.util.AlertUtil;
import com.andrew.fintrack.pc.util.Categories;
import com.andrew.fintrack.pc.util.FormatUtil;
import com.andrew.fintrack.pc.util.TransactionDisplayHelper;

import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.chart.BarChart;
import javafx.scene.chart.CategoryAxis;
import javafx.scene.chart.NumberAxis;
import javafx.scene.chart.XYChart;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;

import retrofit2.Call;
import retrofit2.Callback;
import retrofit2.Response;

/**
 * Olive 4.0 desktop dashboard: balance hero, KPI cards, account list, recent
 * transactions, local insight summary and a monthly chart.
 */
public final class DashboardView extends ScrollPane {
    private final AppConfig config;
    private final Runnable onChanged;

    private final Label totalValue = new Label("—");
    private final Label statusLabel = new Label();
    private final Label incomeValue = new Label("—");
    private final Label expenseValue = new Label("—");
    private final Label netValue = new Label("—");
    private final Label savingsValue = new Label("—");
    private final Label insightText = new Label("Загрузка данных…");
    private final VBox accountsList = new VBox(8);
    private final VBox recentList = new VBox(2);
    private final BarChart<String, Number> chart;
    private final XYChart.Series<String, Number> incomeSeries = new XYChart.Series<>();
    private final XYChart.Series<String, Number> expenseSeries = new XYChart.Series<>();
    private final Map<String, String> accountNames = new HashMap<>();
    private final List<AccountDto> accountItems = new ArrayList<>();
    private final List<TransactionDto> recentItems = new ArrayList<>();

    public DashboardView(AppConfig config, Runnable onChanged) {
        this.config = config;
        this.onChanged = onChanged;

        setFitToWidth(true);
        setHbarPolicy(ScrollBarPolicy.NEVER);
        getStyleClass().add("page-scroll");

        CategoryAxis xAxis = new CategoryAxis();
        xAxis.setLabel("День месяца");
        NumberAxis yAxis = new NumberAxis();
        yAxis.setLabel("₽");
        chart = new BarChart<>(xAxis, yAxis);
        chart.setLegendVisible(true);
        chart.setAnimated(false);
        chart.setCategoryGap(4);
        chart.setBarGap(2);
        chart.setPrefHeight(230);
        chart.setMinHeight(210);
        chart.getStyleClass().add("olive-chart");
        incomeSeries.setName("Доходы");
        expenseSeries.setName("Расходы");
        chart.getData().addAll(incomeSeries, expenseSeries);

        VBox content = new VBox(16);
        content.getStyleClass().add("dashboard-content");
        content.setPadding(new Insets(20, 24, 28, 24));
        content.getChildren().addAll(buildHeroRow(), buildMiddleRow(), buildBottomRow());
        setContent(content);

        refresh();
    }

    private HBox buildHeroRow() {
        Label caption = new Label("Всего денег");
        caption.getStyleClass().add("hero-caption");
        totalValue.getStyleClass().add("hero-value");
        statusLabel.getStyleClass().add("hero-sub");

        Button add = new Button("+ Добавить операцию");
        add.getStyleClass().add("hero-button");
        add.setOnAction(event -> openAddDialog());

        VBox hero = new VBox(4, caption, totalValue, statusLabel, spacer(8), add);
        hero.getStyleClass().addAll("card", "hero-card");
        hero.setPrefWidth(310);
        hero.setMinWidth(280);

        HBox kpis = new HBox(12,
                kpi("Доходы", incomeValue, "kpi-income"),
                kpi("Расходы", expenseValue, "kpi-expense"),
                kpi("Чистый поток", netValue, "kpi-net"),
                kpi("Норма сбережений", savingsValue, "kpi-savings"));
        HBox.setHgrow(kpis, Priority.ALWAYS);

        HBox row = new HBox(14, hero, kpis);
        row.setAlignment(Pos.TOP_LEFT);
        return row;
    }

    private VBox kpi(String title, Label value, String valueStyle) {
        Label caption = new Label(title);
        caption.getStyleClass().add("kpi-caption");
        value.getStyleClass().addAll("kpi-value", valueStyle);
        VBox card = new VBox(5, caption, value);
        card.getStyleClass().addAll("card", "kpi-card");
        card.setMaxWidth(Double.MAX_VALUE);
        card.setMaxHeight(javafx.scene.layout.Region.USE_PREF_SIZE);
        HBox.setHgrow(card, Priority.ALWAYS);
        return card;
    }

    private HBox buildMiddleRow() {
        Label accountsTitle = new Label("Счета и кошельки");
        accountsTitle.getStyleClass().add("section-title");
        Label accountsHint = new Label("Все счета");
        accountsHint.getStyleClass().add("section-hint");
        Region accountsSpacer = new Region();
        HBox.setHgrow(accountsSpacer, Priority.ALWAYS);
        HBox accountsHead = new HBox(8, accountsTitle, accountsSpacer, accountsHint);
        accountsHead.setAlignment(Pos.CENTER_LEFT);
        accountsList.getStyleClass().add("account-list");

        VBox accountsCard = new VBox(10, accountsHead, accountsList);
        accountsCard.getStyleClass().addAll("card", "panel-card");
        accountsCard.setPrefWidth(320);
        accountsCard.setMinWidth(280);

        Label recentTitle = new Label("Последние операции");
        recentTitle.getStyleClass().add("section-title");
        Label recentHint = new Label("Лента");
        recentHint.getStyleClass().add("section-hint");
        Region recentSpacer = new Region();
        HBox.setHgrow(recentSpacer, Priority.ALWAYS);
        HBox recentHead = new HBox(8, recentTitle, recentSpacer, recentHint);
        recentHead.setAlignment(Pos.CENTER_LEFT);

        VBox recentCard = new VBox(8, recentHead, recentList);
        recentCard.getStyleClass().addAll("card", "panel-card");
        recentCard.setMaxWidth(Double.MAX_VALUE);
        VBox.setVgrow(recentList, Priority.ALWAYS);
        HBox.setHgrow(recentCard, Priority.ALWAYS);

        HBox row = new HBox(14, accountsCard, recentCard);
        row.setAlignment(Pos.TOP_LEFT);
        return row;
    }

    private HBox buildBottomRow() {
        Label insightTitle = new Label("ИИ-сводка");
        insightTitle.getStyleClass().add("section-title");
        Label badge = new Label("ЛОКАЛЬНО");
        badge.getStyleClass().add("ai-badge");
        HBox insightHead = new HBox(8, insightTitle, badge);
        insightHead.setAlignment(Pos.CENTER_LEFT);

        insightText.getStyleClass().add("insight-text");
        insightText.setWrapText(true);
        insightText.setMaxWidth(Double.MAX_VALUE);

        Label note = new Label("Сводка считается по операциям текущего месяца.");
        note.getStyleClass().add("muted");
        note.setWrapText(true);

        VBox insightCard = new VBox(10, insightHead, insightText, note);
        insightCard.getStyleClass().addAll("card", "panel-card", "ai-card");
        insightCard.setPrefWidth(320);
        insightCard.setMinWidth(280);

        Label chartTitle = new Label("Доходы и расходы за текущий месяц");
        chartTitle.getStyleClass().add("section-title");
        VBox chartCard = new VBox(8, chartTitle, chart);
        chartCard.getStyleClass().addAll("card", "panel-card");
        chartCard.setMaxWidth(Double.MAX_VALUE);
        VBox.setVgrow(chart, Priority.ALWAYS);
        HBox.setHgrow(chartCard, Priority.ALWAYS);

        HBox row = new HBox(14, insightCard, chartCard);
        row.setAlignment(Pos.TOP_LEFT);
        return row;
    }

    private Region spacer(double height) {
        Region region = new Region();
        region.setMinHeight(height);
        return region;
    }

    private void openAddDialog() {
        if (accountItems.isEmpty()) {
            AlertUtil.error(getScene() == null ? null : getScene().getWindow(),
                    "Нет счетов", "Сначала загрузите счета с сервера.");
            return;
        }
        AddTransactionDialog dialog = new AddTransactionDialog(config, accountItems);
        if (getScene() != null) {
            dialog.initOwner(getScene().getWindow());
        }
        dialog.showAndWait().ifPresent(created -> {
            if (onChanged != null) {
                onChanged.run();
            } else {
                refresh();
            }
        });
    }

    public void refresh() {
        statusLabel.setText("Загрузка…");
        AtomicBoolean errorShown = new AtomicBoolean(false);

        ApiClient.service(config).accounts().enqueue(new Callback<>() {
            @Override
            public void onResponse(Call<AccountListResponse> call, Response<AccountListResponse> response) {
                if (response.isSuccessful() && response.body() != null) {
                    List<AccountDto> items = new ArrayList<>(response.body().getItems());
                    Platform.runLater(() -> renderAccounts(items));
                } else {
                    reportError(errorShown, ApiErrors.message(response));
                }
            }

            @Override
            public void onFailure(Call<AccountListResponse> call, Throwable throwable) {
                reportError(errorShown, ApiErrors.network(throwable));
            }
        });

        ApiClient.service(config).transactions(10, 0, null, null, null, null)
                .enqueue(new Callback<>() {
                    @Override
                    public void onResponse(Call<TransactionListResponse> call,
                                           Response<TransactionListResponse> response) {
                        if (response.isSuccessful() && response.body() != null) {
                            List<TransactionDto> items = response.body().getItems();
                            List<TransactionDto> displayItems =
                                    TransactionDisplayHelper.prepareForDisplay(items);
                            Platform.runLater(() -> renderRecent(displayItems));
                        } else {
                            reportError(errorShown, ApiErrors.message(response));
                        }
                    }

                    @Override
                    public void onFailure(Call<TransactionListResponse> call, Throwable throwable) {
                        reportError(errorShown, ApiErrors.network(throwable));
                    }
                });

        LocalDate today = LocalDate.now();
        String from = today.withDayOfMonth(1).toString();
        String to = today.withDayOfMonth(today.lengthOfMonth()).toString();
        ApiClient.service(config).transactions(200, 0, from, to, null, null)
                .enqueue(new Callback<>() {
                    @Override
                    public void onResponse(Call<TransactionListResponse> call,
                                           Response<TransactionListResponse> response) {
                        if (response.isSuccessful() && response.body() != null) {
                            List<TransactionDto> items = response.body().getItems();
                            Platform.runLater(() -> renderChart(items));
                        } else {
                            reportError(errorShown, ApiErrors.message(response));
                        }
                    }

                    @Override
                    public void onFailure(Call<TransactionListResponse> call, Throwable throwable) {
                        reportError(errorShown, ApiErrors.network(throwable));
                    }
                });
    }

    private void renderAccounts(List<AccountDto> items) {
        items.sort(Comparator.comparingInt(AccountDto::getSortOrder)
                .thenComparing(account -> account.getName() == null ? "" : account.getName()));
        accountItems.clear();
        accountItems.addAll(items);
        accountNames.clear();
        accountsList.getChildren().clear();

        long total = 0;
        for (AccountDto account : items) {
            accountNames.put(account.getId(), account.getName());
            if (account.isCreditCard()) {
                total -= Math.max(0, account.getBalanceMinor());
            } else if (account.getBalanceMinor() > 0) {
                total += account.getBalanceMinor();
            }
            accountsList.getChildren().add(accountRow(account));
        }
        if (items.isEmpty()) {
            Label empty = new Label("Счетов пока нет");
            empty.getStyleClass().add("empty-state");
            accountsList.getChildren().add(empty);
        }
        totalValue.setText(FormatUtil.money(total));
        statusLabel.setText("Счетов: " + items.size());
        if (recentItems.isEmpty()) {
            recentList.getChildren().clear();
            Label empty = new Label("Операций пока нет");
            empty.getStyleClass().add("empty-state");
            recentList.getChildren().add(empty);
        } else {
            // Account names may arrive after the transaction feed; re-render
            // so transfer rows show "Счёт А → Счёт Б" immediately.
            renderRecentRows();
        }
    }

    private HBox accountRow(AccountDto account) {
        Label badge = new Label(firstLetter(account.getName()));
        badge.getStyleClass().add("account-badge");
        badge.setStyle("-fx-background-color: " + safeColor(account.getColor()) + ";");

        Label name = new Label(account.getName());
        name.getStyleClass().add("account-name");
        Label type = new Label(accountSubtitle(account));
        type.getStyleClass().add("account-type");
        type.setWrapText(true);
        VBox info = new VBox(2, name, type);
        info.setMinWidth(0);
        HBox.setHgrow(info, Priority.ALWAYS);

        String amountText = FormatUtil.money(account.getBalanceMinor());
        if (account.isCreditCard() && account.getBalanceMinor() > 0) {
            amountText = "−" + amountText;
        }
        Label amount = new Label(amountText);
        amount.getStyleClass().add("account-amount");
        amount.setMinWidth(Region.USE_PREF_SIZE);
        if (account.isCreditCard() && account.getBalanceMinor() > 0
                || account.getBalanceMinor() < 0) {
            amount.getStyleClass().add("account-amount-negative");
        }

        HBox row = new HBox(10, badge, info, amount);
        row.setAlignment(Pos.CENTER_LEFT);
        row.getStyleClass().add("account-row");
        return row;
    }

    private String accountSubtitle(AccountDto account) {
        if (account.isCreditCard() && account.getCreditLimitMinor() != null
                && account.getCreditLimitMinor() > 0) {
            long limit = account.getCreditLimitMinor();
            long available = Math.max(0, limit - account.getBalanceMinor());
            return "Лимит " + FormatUtil.money(limit) + " · доступно "
                    + FormatUtil.money(available);
        }
        return account.typeLabel();
    }

    private void renderRecent(List<TransactionDto> items) {
        recentItems.clear();
        recentItems.addAll(items);
        renderRecentRows();
    }

    private void renderRecentRows() {
        recentList.getChildren().clear();
        if (recentItems.isEmpty()) {
            Label empty = new Label("Операций пока нет");
            empty.getStyleClass().add("empty-state");
            recentList.getChildren().add(empty);
            return;
        }
        for (TransactionDto transaction : recentItems) {
            recentList.getChildren().add(transactionRow(transaction));
        }
    }

    private HBox transactionRow(TransactionDto transaction) {
        String type = transaction.getType() == null ? "" : transaction.getType();
        String category = transaction.getCategory();
        Label icon = new Label(Categories.iconFor(type, category));
        icon.getStyleClass().add("tx-icon");

        Label title = new Label(FormatUtil.categoryLabel(type, category));
        title.getStyleClass().add("tx-title");
        String account = TransactionDisplayHelper.accountLabel(transaction, accountNames);
        Label sub = new Label(FormatUtil.date(transaction.getOccurredOn()) + " · " + account);
        sub.getStyleClass().add("tx-sub");
        VBox info = new VBox(2, title, sub);
        info.setMinWidth(0);
        HBox.setHgrow(info, Priority.ALWAYS);

        long amount = transaction.getAmountMinor();
        String prefix = "expense".equalsIgnoreCase(type) ? "− "
                : "income".equalsIgnoreCase(type) ? "+ " : "";
        Label value = new Label(prefix + FormatUtil.money(amount));
        value.getStyleClass().add("tx-amount");
        if ("income".equalsIgnoreCase(type)) {
            value.getStyleClass().add("tx-income");
        } else if ("expense".equalsIgnoreCase(type)) {
            value.getStyleClass().add("tx-expense");
        } else {
            value.getStyleClass().add("tx-transfer");
        }

        HBox row = new HBox(10, icon, info, value);
        row.setAlignment(Pos.CENTER_LEFT);
        row.getStyleClass().add("tx-row");
        return row;
    }

    private void renderChart(List<TransactionDto> items) {
        Map<LocalDate, Long> incomes = new HashMap<>();
        Map<LocalDate, Long> expenses = new HashMap<>();
        Map<String, Long> categoryTotals = new LinkedHashMap<>();
        long totalIncome = 0;
        long totalExpense = 0;

        for (TransactionDto item : items) {
            LocalDate date = parseDate(item.getOccurredOn());
            if (date == null) {
                continue;
            }
            if ("income".equalsIgnoreCase(item.getType())) {
                incomes.merge(date, item.getAmountMinor(), Long::sum);
                totalIncome += item.getAmountMinor();
            } else if ("expense".equalsIgnoreCase(item.getType())
                    || "credit_payment".equalsIgnoreCase(item.getType())) {
                expenses.merge(date, item.getAmountMinor(), Long::sum);
                totalExpense += item.getAmountMinor();
                String category = FormatUtil.categoryLabel(item.getType(), item.getCategory());
                categoryTotals.merge(category, item.getAmountMinor(), Long::sum);
            }
        }

        incomeSeries.getData().clear();
        expenseSeries.getData().clear();
        LocalDate today = LocalDate.now();
        for (int day = 1; day <= today.lengthOfMonth(); day++) {
            LocalDate date = today.withDayOfMonth(day);
            String label = String.format("%02d", day);
            incomeSeries.getData().add(new XYChart.Data<>(label,
                    incomes.getOrDefault(date, 0L) / 100.0));
            expenseSeries.getData().add(new XYChart.Data<>(label,
                    expenses.getOrDefault(date, 0L) / 100.0));
        }

        long net = totalIncome - totalExpense;
        int savingsRate = totalIncome > 0
                ? (int) Math.round(net * 100.0 / totalIncome) : 0;
        incomeValue.setText(FormatUtil.money(totalIncome));
        expenseValue.setText(FormatUtil.money(totalExpense));
        netValue.setText(FormatUtil.money(net));
        savingsValue.setText(savingsRate + "%");
        savingsValue.getStyleClass().removeAll("kpi-positive", "kpi-negative");
        savingsValue.getStyleClass().add(savingsRate >= 0 ? "kpi-positive" : "kpi-negative");
        netValue.getStyleClass().removeAll("kpi-positive", "kpi-negative");
        netValue.getStyleClass().add(net >= 0 ? "kpi-positive" : "kpi-negative");

        String topCategory = "—";
        long topAmount = 0;
        for (Map.Entry<String, Long> entry : categoryTotals.entrySet()) {
            if (entry.getValue() > topAmount) {
                topAmount = entry.getValue();
                topCategory = entry.getKey();
            }
        }
        if (totalIncome == 0 && totalExpense == 0) {
            insightText.setText("Пока недостаточно операций за этот месяц. "
                    + "Добавьте доход или расход, и сводка обновится.");
        } else if (topAmount > 0) {
            insightText.setText(String.format(Locale.getDefault(),
                    "За месяц доходы %s, расходы %s, чистый поток %s. "
                            + "Крупнейшая категория — %s (%s). Норма сбережений %d%%.",
                    FormatUtil.money(totalIncome), FormatUtil.money(totalExpense),
                    FormatUtil.money(net), topCategory, FormatUtil.money(topAmount), savingsRate));
        } else {
            insightText.setText(String.format(Locale.getDefault(),
                    "За месяц доходы %s, расходы %s, чистый поток %s. "
                            + "Норма сбережений %d%%.",
                    FormatUtil.money(totalIncome), FormatUtil.money(totalExpense),
                    FormatUtil.money(net), savingsRate));
        }
    }

    private void reportError(AtomicBoolean errorShown, String message) {
        Platform.runLater(() -> {
            statusLabel.setText("Ошибка загрузки");
            if (errorShown.compareAndSet(false, true)) {
                AlertUtil.error(getScene() == null ? null : getScene().getWindow(),
                        "Не удалось загрузить данные", message);
            }
        });
    }

    private static String firstLetter(String value) {
        if (value == null || value.trim().isEmpty()) {
            return "•";
        }
        return value.trim().substring(0, 1).toUpperCase(Locale.ROOT);
    }

    private static String safeColor(String value) {
        if (value != null && value.matches("#[0-9a-fA-F]{6}")) {
            return value;
        }
        return "#566935";
    }

    private static LocalDate parseDate(String value) {
        if (value == null || value.trim().isEmpty()) {
            return null;
        }
        try {
            return LocalDate.parse(value.trim());
        } catch (Exception e) {
            return null;
        }
    }
}
