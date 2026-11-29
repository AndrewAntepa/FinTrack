package com.andrew.fintrack.pc.view;

import com.andrew.fintrack.pc.auth.AuthManager;
import com.andrew.fintrack.pc.config.AppConfig;
import com.andrew.fintrack.pc.network.ApiClient;
import com.andrew.fintrack.pc.util.Categories;

import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.ToggleGroup;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.logging.Level;
import java.util.logging.Logger;

import retrofit2.Call;
import retrofit2.Callback;
import retrofit2.Response;

/**
 * Desktop shell with a top bar and an Olive sidebar. The existing views are
 * kept intact and switched inside the content host.
 */
public final class MainView extends BorderPane {
    private static final Logger LOG = Logger.getLogger(MainView.class.getName());

    private final AppConfig config;
    private final AuthManager auth;
    private final Runnable onUnpaired;

    private final DashboardView dashboardView;
    private final TransactionsView transactionsView;
    private final BudgetsView budgetsView;
    private final GoalsView goalsView;
    private final DebtsView debtsView;
    private final FavoritesView favoritesView;
    private final RecurringView recurringView;

    private final StackPane contentHost = new StackPane();
    private final Map<String, Node> sections = new LinkedHashMap<>();

    public MainView(AppConfig config, AuthManager auth, Runnable onUnpaired) {
        this.config = config;
        this.auth = auth;
        this.onUnpaired = onUnpaired;

        dashboardView = new DashboardView(config, this::refreshAll);
        transactionsView = new TransactionsView(config, this::refreshAll);
        budgetsView = new BudgetsView(config);
        goalsView = new GoalsView(config, this::refreshAll);
        debtsView = new DebtsView(config, this::refreshAll);
        favoritesView = new FavoritesView(config, this::refreshAll);
        recurringView = new RecurringView(config);

        setTop(buildHeader());
        setLeft(buildSidebar());
        setCenter(contentHost);
        contentHost.getStyleClass().add("content-host");
        showSection("Обзор");

        Categories.refresh(config);
    }

    private HBox buildHeader() {
        Label brand = new Label("FinTrack");
        brand.getStyleClass().add("app-title-small");

        Label subtitle = new Label("Self-hosted · локальные данные");
        subtitle.getStyleClass().add("app-subtitle");

        VBox title = new VBox(1, brand, subtitle);
        Label device = new Label("ПК: " + safe(auth.getDeviceName(), "PC"));
        device.getStyleClass().add("muted");

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);

        Button refresh = new Button("Обновить");
        refresh.getStyleClass().add("secondary-button");
        refresh.setOnAction(event -> refreshAll());

        Button logout = new Button("Отключить");
        logout.getStyleClass().add("danger-button");
        logout.setOnAction(event -> logout());

        HBox header = new HBox(14, title, device, spacer, refresh, logout);
        header.setAlignment(Pos.CENTER_LEFT);
        header.setPadding(new Insets(14, 22, 14, 22));
        header.getStyleClass().add("app-header");
        return header;
    }

    private VBox buildSidebar() {
        Label caption = new Label("РАЗДЕЛЫ");
        caption.getStyleClass().add("sidebar-caption");

        ToggleGroup group = new ToggleGroup();
        VBox nav = new VBox(4);
        addNav(nav, group, "▦  Обзор", dashboardView, true);
        addNav(nav, group, "⇄  Операции", transactionsView, false);
        addNav(nav, group, "◔  Бюджеты", budgetsView, false);
        addNav(nav, group, "✦  Цели", goalsView, false);
        addNav(nav, group, "↔  Долги", debtsView, false);
        addNav(nav, group, "★  Избранное", favoritesView, false);
        addNav(nav, group, "↻  Регулярные", recurringView, false);

        Region spacer = new Region();
        VBox.setVgrow(spacer, Priority.ALWAYS);

        Label footer = new Label("Olive 4.0\nДанные на вашем сервере");
        footer.getStyleClass().add("sidebar-footer");
        footer.setWrapText(true);

        VBox sidebar = new VBox(10, caption, nav, spacer, footer);
        sidebar.setPadding(new Insets(18, 14, 18, 14));
        sidebar.setPrefWidth(214);
        sidebar.getStyleClass().add("sidebar");
        return sidebar;
    }

    private void addNav(VBox nav, ToggleGroup group, String title, Node node, boolean selected) {
        sections.put(title, node);
        ToggleButton button = new ToggleButton(title);
        button.setToggleGroup(group);
        button.setMaxWidth(Double.MAX_VALUE);
        button.setAlignment(Pos.CENTER_LEFT);
        button.getStyleClass().add("nav-button");
        button.setOnAction(event -> {
            button.setSelected(true);
            contentHost.getChildren().setAll(node);
        });
        if (selected) {
            button.setSelected(true);
            contentHost.getChildren().setAll(node);
        }
        nav.getChildren().add(button);
    }

    private void showSection(String title) {
        Node node = sections.get(title);
        if (node != null) {
            contentHost.getChildren().setAll(node);
        }
    }

    public void refreshAll() {
        Categories.refresh(config);
        dashboardView.refresh();
        transactionsView.refresh();
        budgetsView.refresh();
        goalsView.refresh();
        debtsView.refresh();
        favoritesView.refresh();
        recurringView.refresh();
    }

    private void logout() {
        boolean confirmed = com.andrew.fintrack.pc.util.AlertUtil.confirm(
                getScene() == null ? null : getScene().getWindow(),
                "Отключить устройство?",
                "Токен будет удалён с этого компьютера. Для работы потребуется новое подключение.");
        if (!confirmed) {
            return;
        }
        try {
            ApiClient.service(config).logout().enqueue(new Callback<>() {
                @Override
                public void onResponse(Call<Void> call, Response<Void> response) {
                    LOG.info("Logout HTTP " + response.code());
                }

                @Override
                public void onFailure(Call<Void> call, Throwable throwable) {
                    LOG.log(Level.FINE, "Logout request failed", throwable);
                }
            });
        } catch (RuntimeException e) {
            LOG.log(Level.WARNING, "Logout request could not be created", e);
        }
        auth.clearSession();
        ApiClient.reset();
        onUnpaired.run();
    }

    private static String safe(String value, String fallback) {
        return value == null || value.trim().isEmpty() ? fallback : value;
    }
}
