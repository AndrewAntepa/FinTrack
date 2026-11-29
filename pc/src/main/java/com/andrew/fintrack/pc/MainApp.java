package com.andrew.fintrack.pc;

import com.andrew.fintrack.pc.auth.AuthManager;
import com.andrew.fintrack.pc.config.AppConfig;
import com.andrew.fintrack.pc.util.AlertUtil;
import com.andrew.fintrack.pc.view.MainView;
import com.andrew.fintrack.pc.view.PairingView;

import javafx.application.Application;
import javafx.scene.Scene;
import javafx.scene.layout.BorderPane;
import javafx.stage.Stage;

import java.net.URL;

/**
 * JavaFX entry point for the FinTrack desktop client.
 */
public class MainApp extends Application {
    public static final String STYLESHEET = "/com/andrew/fintrack/pc/styles.css";

    private BorderPane root;
    private AppConfig config;
    private AuthManager auth;

    @Override
    public void start(Stage stage) {
        this.config = AppConfig.load();
        this.auth = new AuthManager(config);
        this.root = new BorderPane();

        Scene scene = new Scene(root, 1240, 820);
        URL css = MainApp.class.getResource(STYLESHEET);
        if (css != null) {
            scene.getStylesheets().add(css.toExternalForm());
        }

        stage.setTitle("FinTrack — ПК");
        stage.setScene(scene);
        stage.setMinWidth(1100);
        stage.setMinHeight(720);
        stage.show();

        if (auth.isPaired()) {
            showMain();
        } else {
            showPairing();
        }
    }

    public void showPairing() {
        PairingView pairingView = new PairingView(config, auth, this::showMain);
        root.setCenter(pairingView);
        pairingView.focusCode();
    }

    public void showMain() {
        try {
            MainView mainView = new MainView(config, auth, this::showPairing);
            root.setCenter(mainView);
        } catch (RuntimeException e) {
            auth.clearSession();
            showPairing();
            AlertUtil.error(root.getScene() == null ? null : root.getScene().getWindow(),
                    "Не удалось открыть приложение",
                    "Проверьте адрес сервера и подключите устройство заново.");
        }
    }

    public static void main(String[] args) {
        launch(args);
    }
}
