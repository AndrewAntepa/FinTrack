package com.andrew.fintrack.v4;

import android.os.Bundle;

import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;

import com.andrew.fintrack.v4.theme.ThemeManager;

/** Applies the selected color scheme before any V4 UI is inflated. */
public abstract class BaseActivity extends AppCompatActivity {
    private String appliedScheme;

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        ThemeManager manager = ThemeManager.getInstance(this);
        manager.applyTheme(this);
        appliedScheme = manager.getScheme();
        super.onCreate(savedInstanceState);
    }

    /**
     * Recreates the activity when the user selected another scheme in the
     * appearance screen. Returns true when a recreate was requested.
     */
    protected boolean refreshThemeIfChanged() {
        String current = ThemeManager.getInstance(this).getScheme();
        if (!current.equals(appliedScheme)) {
            recreate();
            return true;
        }
        return false;
    }
}
