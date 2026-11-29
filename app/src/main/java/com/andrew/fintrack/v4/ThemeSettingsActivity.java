package com.andrew.fintrack.v4;

import android.content.res.ColorStateList;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.TextView;

import androidx.annotation.Nullable;

import com.andrew.fintrack.R;
import com.andrew.fintrack.v4.theme.ThemeManager;
import com.google.android.material.appbar.MaterialToolbar;
import com.google.android.material.radiobutton.MaterialRadioButton;

/** Appearance screen: choose Olive, Blue, Purple or the system palette. */
public class ThemeSettingsActivity extends BaseActivity {
    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_theme_settings);

        MaterialToolbar toolbar = findViewById(R.id.toolbar);
        toolbar.setNavigationOnClickListener(v -> finish());

        View container = findViewById(R.id.themeOptionsContainer);
        if (!(container instanceof android.widget.LinearLayout)) {
            return;
        }
        android.widget.LinearLayout options = (android.widget.LinearLayout) container;
        ThemeManager manager = ThemeManager.getInstance(this);
        String current = manager.getScheme();

        for (String scheme : ThemeManager.availableSchemes()) {
            View row = LayoutInflater.from(this)
                    .inflate(R.layout.item_theme_option, options, false);
            TextView name = row.findViewById(R.id.themeName);
            TextView description = row.findViewById(R.id.themeDescription);
            View primary = row.findViewById(R.id.themeSwatchPrimary);
            View secondary = row.findViewById(R.id.themeSwatchSecondary);
            View tertiary = row.findViewById(R.id.themeSwatchTertiary);
            MaterialRadioButton radio = row.findViewById(R.id.themeRadio);

            name.setText(ThemeManager.label(scheme));
            description.setText(ThemeManager.description(scheme));
            primary.setBackgroundTintList(ColorStateList.valueOf(
                    ThemeManager.previewPrimary(this, scheme)));
            secondary.setBackgroundTintList(ColorStateList.valueOf(
                    ThemeManager.previewSecondary(this, scheme)));
            tertiary.setBackgroundTintList(ColorStateList.valueOf(
                    ThemeManager.previewTertiary(this, scheme)));
            radio.setChecked(scheme.equals(current));
            row.setContentDescription(ThemeManager.label(scheme) + ": "
                    + ThemeManager.description(scheme));
            row.setOnClickListener(v -> {
                if (!scheme.equals(manager.getScheme())) {
                    manager.setScheme(scheme);
                    recreate();
                }
            });
            options.addView(row);
        }
    }
}
