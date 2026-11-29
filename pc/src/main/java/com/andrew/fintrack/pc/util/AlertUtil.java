package com.andrew.fintrack.pc.util;

import javafx.scene.control.Alert;
import javafx.scene.control.ButtonType;
import javafx.scene.control.DialogPane;
import javafx.stage.Window;

import java.net.URL;

/**
 * Small helpers for modal alerts and shared dialog styling.
 */
public final class AlertUtil {
    private static final String STYLESHEET = "/com/andrew/fintrack/pc/styles.css";

    private AlertUtil() {
    }

    public static void error(Window owner, String header, String message) {
        Alert alert = new Alert(Alert.AlertType.ERROR);
        alert.setTitle("FinTrack");
        alert.setHeaderText(header);
        alert.setContentText(message);
        if (owner != null) {
            alert.initOwner(owner);
        }
        style(alert.getDialogPane());
        alert.showAndWait();
    }

    public static boolean confirm(Window owner, String header, String message) {
        Alert alert = new Alert(Alert.AlertType.CONFIRMATION, message, ButtonType.OK, ButtonType.CANCEL);
        alert.setTitle("FinTrack");
        alert.setHeaderText(header);
        if (owner != null) {
            alert.initOwner(owner);
        }
        style(alert.getDialogPane());
        return alert.showAndWait().filter(ButtonType.OK::equals).isPresent();
    }

    public static void info(Window owner, String header, String message) {
        Alert alert = new Alert(Alert.AlertType.INFORMATION);
        alert.setTitle("FinTrack");
        alert.setHeaderText(header);
        alert.setContentText(message);
        if (owner != null) {
            alert.initOwner(owner);
        }
        style(alert.getDialogPane());
        alert.showAndWait();
    }

    public static void style(DialogPane pane) {
        URL css = AlertUtil.class.getResource(STYLESHEET);
        if (css != null && pane != null) {
            pane.getStylesheets().add(css.toExternalForm());
        }
    }
}
