package com.andrew.fintrack.pc;

import javafx.application.Application;

/**
 * Plain launcher that keeps JavaFX off the main-class inheritance check.
 * Required when the application is started from a classpath distribution
 * (for example {@code installDist} start scripts).
 */
public final class Launcher {
    private Launcher() {
    }

    public static void main(String[] args) {
        Application.launch(MainApp.class, args);
    }
}
