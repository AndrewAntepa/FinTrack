package com.andrew.fintrack.v4.theme;

import android.app.Activity;
import android.content.Context;
import android.content.SharedPreferences;
import android.util.TypedValue;

import androidx.annotation.ColorRes;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;

import com.andrew.fintrack.R;
import com.google.android.material.color.DynamicColors;

import java.util.Arrays;
import java.util.List;

/** Persists and applies the selectable FinTrack color schemes. */
public final class ThemeManager {
    public static final String SCHEME_OLIVE = "olive";
    public static final String SCHEME_BLUE = "blue";
    public static final String SCHEME_PURPLE = "purple";
    public static final String SCHEME_SYSTEM = "system";

    private static final String PREFS = "fintrack_theme_prefs";
    private static final String KEY_SCHEME = "color_scheme";
    private static final List<String> SCHEMES =
            Arrays.asList(SCHEME_OLIVE, SCHEME_BLUE, SCHEME_PURPLE, SCHEME_SYSTEM);

    private static volatile ThemeManager instance;

    private final SharedPreferences preferences;

    private ThemeManager(Context context) {
        preferences = context.getApplicationContext()
                .getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    public static ThemeManager getInstance(Context context) {
        ThemeManager local = instance;
        if (local == null) {
            synchronized (ThemeManager.class) {
                local = instance;
                if (local == null) {
                    local = new ThemeManager(context);
                    instance = local;
                }
            }
        }
        return local;
    }

    public static List<String> availableSchemes() {
        return SCHEMES;
    }

    @NonNull
    public String getScheme() {
        return normalize(preferences.getString(KEY_SCHEME, SCHEME_OLIVE));
    }

    public void setScheme(@Nullable String scheme) {
        preferences.edit().putString(KEY_SCHEME, normalize(scheme)).apply();
    }

    public void applyTheme(@NonNull Activity activity) {
        String scheme = getScheme();
        activity.setTheme(styleForScheme(scheme));
        if (SCHEME_SYSTEM.equals(scheme)) {
            DynamicColors.applyToActivityIfAvailable(activity);
        }
    }

    public static int styleForScheme(String scheme) {
        switch (normalize(scheme)) {
            case SCHEME_BLUE:
                return R.style.Theme_FinTrack_Blue;
            case SCHEME_PURPLE:
                return R.style.Theme_FinTrack_Purple;
            case SCHEME_SYSTEM:
                return R.style.Theme_FinTrack_System;
            case SCHEME_OLIVE:
            default:
                return R.style.Theme_FinTrack_Olive;
        }
    }

    public static String normalize(@Nullable String scheme) {
        if (scheme == null) {
            return SCHEME_OLIVE;
        }
        String value = scheme.trim().toLowerCase();
        return SCHEMES.contains(value) ? value : SCHEME_OLIVE;
    }

    public static String label(String scheme) {
        switch (normalize(scheme)) {
            case SCHEME_BLUE:
                return "Blue";
            case SCHEME_PURPLE:
                return "Purple";
            case SCHEME_SYSTEM:
                return "Системная";
            case SCHEME_OLIVE:
            default:
                return "Olive";
        }
    }

    public static String description(String scheme) {
        switch (normalize(scheme)) {
            case SCHEME_BLUE:
                return "Синие акценты и прохладные поверхности";
            case SCHEME_PURPLE:
                return "Фиолетовые акценты и мягкие поверхности";
            case SCHEME_SYSTEM:
                return "Цвета обоев на Android 12+, иначе Olive";
            case SCHEME_OLIVE:
            default:
                return "Фирменная оливковая палитра FinTrack";
        }
    }

    /** Resolves a theme attribute (e.g. colorPrimary), with a resource fallback. */
    public static int color(Context context, int attrRes, @ColorRes int fallbackRes) {
        TypedValue value = new TypedValue();
        if (context.getTheme().resolveAttribute(attrRes, value, true)) {
            if (value.resourceId != 0) {
                return ContextCompat.getColor(context, value.resourceId);
            }
            if (value.type >= TypedValue.TYPE_FIRST_COLOR_INT
                    && value.type <= TypedValue.TYPE_LAST_COLOR_INT) {
                return value.data;
            }
        }
        return ContextCompat.getColor(context, fallbackRes);
    }

    public static int primary(Context context) {
        return color(context, com.google.android.material.R.attr.colorPrimary, R.color.md_primary);
    }

    public static int onPrimaryContainer(Context context) {
        return color(context, com.google.android.material.R.attr.colorOnPrimaryContainer,
                R.color.md_on_primary_container);
    }

    public static int secondaryContainer(Context context) {
        return color(context, com.google.android.material.R.attr.colorSecondaryContainer,
                R.color.md_secondary_container);
    }

    public static int onSecondaryContainer(Context context) {
        return color(context, com.google.android.material.R.attr.colorOnSecondaryContainer,
                R.color.md_on_secondary_container);
    }

    public static int tertiary(Context context) {
        return color(context, com.google.android.material.R.attr.colorTertiary, R.color.md_tertiary);
    }

    public static int error(Context context) {
        return color(context, com.google.android.material.R.attr.colorError, R.color.md_error);
    }

    public static int onSurface(Context context) {
        return color(context, com.google.android.material.R.attr.colorOnSurface,
                R.color.md_on_surface);
    }

    public static int onSurfaceVariant(Context context) {
        return color(context, com.google.android.material.R.attr.colorOnSurfaceVariant,
                R.color.md_on_surface_variant);
    }

    public static int surfaceVariant(Context context) {
        return color(context, com.google.android.material.R.attr.colorSurfaceVariant,
                R.color.md_surface_variant);
    }

    public static int outline(Context context) {
        return color(context, com.google.android.material.R.attr.colorOutline, R.color.md_outline);
    }

    public static int outlineVariant(Context context) {
        return color(context, com.google.android.material.R.attr.colorOutlineVariant,
                R.color.md_outline_variant);
    }

    public static int previewPrimary(Context context, String scheme) {
        switch (normalize(scheme)) {
            case SCHEME_BLUE:
                return ContextCompat.getColor(context, R.color.blue_primary);
            case SCHEME_PURPLE:
                return ContextCompat.getColor(context, R.color.purple_primary);
            case SCHEME_SYSTEM:
                return primary(context);
            case SCHEME_OLIVE:
            default:
                return ContextCompat.getColor(context, R.color.olive_primary);
        }
    }

    public static int previewSecondary(Context context, String scheme) {
        switch (normalize(scheme)) {
            case SCHEME_BLUE:
                return ContextCompat.getColor(context, R.color.blue_secondary);
            case SCHEME_PURPLE:
                return ContextCompat.getColor(context, R.color.purple_secondary);
            case SCHEME_SYSTEM:
                return color(context, com.google.android.material.R.attr.colorSecondary,
                        R.color.olive_secondary);
            case SCHEME_OLIVE:
            default:
                return ContextCompat.getColor(context, R.color.olive_secondary);
        }
    }

    public static int previewTertiary(Context context, String scheme) {
        switch (normalize(scheme)) {
            case SCHEME_BLUE:
                return ContextCompat.getColor(context, R.color.blue_tertiary);
            case SCHEME_PURPLE:
                return ContextCompat.getColor(context, R.color.purple_tertiary);
            case SCHEME_SYSTEM:
                return color(context, com.google.android.material.R.attr.colorTertiary,
                        R.color.olive_tertiary);
            case SCHEME_OLIVE:
            default:
                return ContextCompat.getColor(context, R.color.olive_tertiary);
        }
    }
}
