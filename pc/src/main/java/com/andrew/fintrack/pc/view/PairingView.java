package com.andrew.fintrack.pc.view;

import com.andrew.fintrack.pc.auth.AuthManager;
import com.andrew.fintrack.pc.config.AppConfig;
import com.andrew.fintrack.pc.network.ApiClient;
import com.andrew.fintrack.pc.network.ApiErrors;
import com.andrew.fintrack.pc.network.dto.PairRequest;
import com.andrew.fintrack.pc.network.dto.PairResponse;
import com.andrew.fintrack.pc.util.AlertUtil;

import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;

import java.net.URI;

import retrofit2.Call;
import retrofit2.Callback;
import retrofit2.Response;

/**
 * First-run screen: server address, pairing code, device name.
 */
public final class PairingView extends VBox {
    private final AppConfig config;
    private final AuthManager auth;
    private final Runnable onPaired;

    private final TextField urlField = new TextField();
    private final TextField codeField = new TextField();
    private final TextField deviceField = new TextField();
    private final Button connectButton = new Button("Подключить");

    public PairingView(AppConfig config, AuthManager auth, Runnable onPaired) {
        this.config = config;
        this.auth = auth;
        this.onPaired = onPaired;

        setAlignment(Pos.CENTER);
        setPadding(new Insets(40));
        getStyleClass().add("pairing-root");

        VBox card = new VBox(14);
        card.getStyleClass().add("card");
        card.setMaxWidth(460);
        card.setPadding(new Insets(28));

        Label title = new Label("FinTrack");
        title.getStyleClass().add("app-title");
        Label subtitle = new Label("Подключение ПК к вашему серверу");
        subtitle.getStyleClass().add("muted");

        urlField.setText(config.getBaseUrl());
        urlField.setPromptText("https://fintrack-server.tailnet-demo.ts.net/api/v1/");
        codeField.setPromptText("8-символьный код");
        deviceField.setText(config.getDeviceName() == null || config.getDeviceName().isBlank()
                ? "PC" : config.getDeviceName());

        card.getChildren().addAll(
                title,
                subtitle,
                field("Адрес сервера", urlField),
                field("Код подключения", codeField),
                field("Имя устройства", deviceField),
                spacer(),
                connectButton);

        connectButton.setMaxWidth(Double.MAX_VALUE);
        connectButton.getStyleClass().add("primary-button");
        connectButton.setOnAction(event -> connect());

        getChildren().add(card);
    }

    public void focusCode() {
        Platform.runLater(codeField::requestFocus);
    }

    private VBox field(String label, TextField input) {
        Label caption = new Label(label);
        caption.getStyleClass().add("field-label");
        input.setMaxWidth(Double.MAX_VALUE);
        VBox box = new VBox(6, caption, input);
        HBox.setHgrow(input, Priority.ALWAYS);
        return box;
    }

    private VBox spacer() {
        return new VBox(4);
    }

    private void connect() {
        String url = normalizeUrl(urlField.getText());
        String code = codeField.getText() == null ? "" : codeField.getText().trim().toUpperCase();
        String deviceName = deviceField.getText() == null ? "" : deviceField.getText().trim();

        if (url == null) {
            AlertUtil.error(getScene() == null ? null : getScene().getWindow(),
                    "Неверный адрес", "Укажите адрес вида https://fintrack-server.tailnet-demo.ts.net/api/v1/");
            return;
        }
        if (code.isEmpty()) {
            AlertUtil.error(getScene() == null ? null : getScene().getWindow(),
                    "Нужен код", "Введите код подключения, созданный на сервере.");
            return;
        }
        if (deviceName.isEmpty()) {
            deviceName = "PC";
        }
        final String finalDeviceName = deviceName;

        config.setBaseUrl(url);
        config.setDeviceName(deviceName);
        ApiClient.reset();

        setBusy(true);
        try {
            ApiClient.service(config)
                .pair(new PairRequest(code, finalDeviceName, "pc"))
                .enqueue(new Callback<>() {
                    @Override
                    public void onResponse(Call<PairResponse> call, Response<PairResponse> response) {
                        if (response.isSuccessful() && response.body() != null
                                && response.body().getToken() != null) {
                            PairResponse body = response.body();
                            auth.saveSession(body.getToken(), body.getDeviceId(),
                                    body.getUserId(), finalDeviceName);
                            Platform.runLater(() -> {
                                setBusy(false);
                                onPaired.run();
                            });
                        } else {
                            String message = ApiErrors.message(response);
                            Platform.runLater(() -> {
                                setBusy(false);
                                AlertUtil.error(getScene() == null ? null : getScene().getWindow(),
                                        "Не удалось подключиться", message);
                            });
                        }
                    }

                    @Override
                    public void onFailure(Call<PairResponse> call, Throwable throwable) {
                        String message = ApiErrors.network(throwable);
                        Platform.runLater(() -> {
                            setBusy(false);
                            AlertUtil.error(getScene() == null ? null : getScene().getWindow(),
                                    "Не удалось подключиться", message);
                        });
                    }
                });
        } catch (RuntimeException e) {
            setBusy(false);
            AlertUtil.error(getScene() == null ? null : getScene().getWindow(),
                    "Не удалось подключиться", "Проверьте адрес сервера: " + e.getMessage());
        }
    }

    private void setBusy(boolean busy) {
        connectButton.setDisable(busy);
        connectButton.setText(busy ? "Подключение…" : "Подключить");
    }

    private static String normalizeUrl(String raw) {
        String value = raw == null ? "" : raw.trim();
        if (value.isEmpty()) {
            return null;
        }
        if (!value.startsWith("http://") && !value.startsWith("https://")) {
            value = "http://" + value;
        }
        String normalized = AppConfig.normalizeBaseUrl(value);
        try {
            URI uri = URI.create(normalized);
            if (uri.getHost() == null || uri.getHost().isEmpty()) {
                return null;
            }
            return normalized;
        } catch (IllegalArgumentException e) {
            return null;
        }
    }
}
