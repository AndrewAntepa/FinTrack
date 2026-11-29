package com.andrew.fintrack.v4;

import android.app.Activity;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.text.InputType;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.ImageButton;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;

import com.andrew.fintrack.Category;
import com.andrew.fintrack.CategorySeed;
import com.andrew.fintrack.DB;
import com.andrew.fintrack.R;
import com.andrew.fintrack.sync.SyncRepository;
import com.andrew.fintrack.v4.theme.ThemeManager;
import com.google.android.material.appbar.MaterialToolbar;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.button.MaterialButtonToggleGroup;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.textfield.TextInputEditText;
import com.google.android.material.textfield.TextInputLayout;

import java.util.List;

/**
 * Olive category editor: active expense/income categories with local SQLite
 * persistence and outbox sync.
 */
public class CategoriesActivity extends BaseActivity {
    private DB db;
    private SyncRepository syncRepository;

    private LinearLayout listContainer;
    private String currentType = "expense";

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        WindowCompat.setDecorFitsSystemWindows(getWindow(), false);
        setContentView(R.layout.activity_categories_v4);

        db = new DB(this);
        syncRepository = SyncRepository.getInstance(this);

        MaterialToolbar toolbar = findViewById(R.id.toolbar);
        toolbar.setNavigationOnClickListener(v -> finish());

        listContainer = findViewById(R.id.categoryList);
        MaterialButtonToggleGroup typeToggle = findViewById(R.id.categoryTypeToggle);
        MaterialButton addButton = findViewById(R.id.addCategoryButton);

        typeToggle.addOnButtonCheckedListener((group, checkedId, isChecked) -> {
            if (!isChecked) {
                return;
            }
            currentType = checkedId == R.id.btnIncome ? "income" : "expense";
            renderCategories();
        });
        addButton.setOnClickListener(v -> openEditor(null));

        View container = findViewById(android.R.id.content);
        ViewCompat.setOnApplyWindowInsetsListener(container, (view, insets) -> {
            Insets bars = insets.getInsets(WindowInsetsCompat.Type.systemBars());
            toolbar.setPadding(0, bars.top, 0, 0);
            view.setPadding(0, 0, 0, bars.bottom);
            return insets;
        });
        ViewCompat.requestApplyInsets(container);

        renderCategories();
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (refreshThemeIfChanged()) {
            return;
        }
        renderCategories();
    }

    @Override
    protected void onDestroy() {
        db.close();
        super.onDestroy();
    }

    private void renderCategories() {
        if (listContainer == null) {
            return;
        }
        listContainer.removeAllViews();
        List<Category> categories = db.getCategories(currentType);
        if (categories.isEmpty()) {
            TextView empty = new TextView(this);
            empty.setText("Категорий пока нет. Добавьте первую.");
            empty.setTextColor(ThemeManager.onSurfaceVariant(this));
            empty.setTextSize(14);
            int padding = dp(16);
            empty.setPadding(padding, padding, padding, padding);
            listContainer.addView(empty);
            return;
        }

        LayoutInflater inflater = LayoutInflater.from(this);
        for (Category category : categories) {
            View row = inflater.inflate(R.layout.item_manage_category_row, listContainer, false);
            TextView badge = row.findViewById(R.id.categoryBadge);
            TextView name = row.findViewById(R.id.categoryName);
            ImageButton delete = row.findViewById(R.id.categoryDelete);

            badge.setText(category.getIcon() == null || category.getIcon().trim().isEmpty()
                    ? "•" : category.getIcon());
            badge.setBackground(circle(parseColor(category.getColor(), 0xFF868E96), 0, 0, 0));
            name.setText(category.getName());

            row.setOnClickListener(v -> openEditor(category));
            delete.setOnClickListener(v -> confirmDelete(category));
            listContainer.addView(row);
        }
    }

    private void openEditor(@Nullable Category existing) {
        View content = LayoutInflater.from(this)
                .inflate(R.layout.dialog_category_form, null, false);
        TextInputLayout nameLayout = content.findViewById(R.id.categoryNameLayout);
        TextInputEditText nameInput = content.findViewById(R.id.categoryNameInput);
        LinearLayout iconRow = content.findViewById(R.id.categoryIconRow);
        LinearLayout colorRow = content.findViewById(R.id.categoryColorRow);

        nameInput.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        if (existing != null) {
            nameInput.setText(existing.getName());
            nameInput.setSelection(nameInput.getText() == null ? 0 : nameInput.getText().length());
        }

        String initialIcon = existing != null && existing.getIcon() != null
                ? existing.getIcon() : CategorySeed.ICONS[0];
        String initialColor = existing != null && existing.getColor() != null
                ? existing.getColor() : CategorySeed.COLORS[0];
        final String[] selectedIcon = {initialIcon};
        final String[] selectedColor = {initialColor};

        buildIconPresets(iconRow, selectedIcon);
        buildColorPresets(colorRow, selectedColor);

        AlertDialog dialog = new MaterialAlertDialogBuilder(this)
                .setTitle(existing == null ? "Новая категория" : "Редактировать категорию")
                .setView(content)
                .setPositiveButton("Сохранить", null)
                .setNegativeButton("Отмена", null)
                .create();

        dialog.setOnShowListener(ignored -> dialog.getButton(AlertDialog.BUTTON_POSITIVE)
                .setOnClickListener(v -> {
                    String name = nameInput.getText() == null
                            ? "" : nameInput.getText().toString().trim();
                    nameLayout.setError(null);
                    if (name.isEmpty()) {
                        nameLayout.setError("Введите название");
                        return;
                    }
                    long excludeId = existing == null ? -1 : existing.getId();
                    if (db.categoryNameExists(currentType, name, excludeId)) {
                        nameLayout.setError("Такая категория уже есть");
                        return;
                    }
                    saveCategory(existing, name, selectedIcon[0], selectedColor[0], dialog);
                }));
        dialog.show();
    }

    private void saveCategory(@Nullable Category existing, String name, String icon,
                              String color, AlertDialog dialog) {
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setEnabled(false);
        int sortOrder = existing == null
                ? db.getNextCategorySortOrder(currentType) : existing.getSortOrder();
        new Thread(() -> {
            try {
                if (existing == null) {
                    syncRepository.createCategory(name, currentType, icon, color, sortOrder);
                } else {
                    syncRepository.updateCategory(existing.getId(), name, icon, color,
                            existing.getSortOrder());
                }
                post(() -> {
                    dialog.dismiss();
                    Toast.makeText(this, "Категория сохранена", Toast.LENGTH_SHORT).show();
                    renderCategories();
                });
            } catch (Exception error) {
                post(() -> {
                    dialog.getButton(AlertDialog.BUTTON_POSITIVE).setEnabled(true);
                    Toast.makeText(this, readableError(error), Toast.LENGTH_LONG).show();
                });
            }
        }, "category-save").start();
    }

    private void confirmDelete(Category category) {
        new MaterialAlertDialogBuilder(this)
                .setTitle("Удалить категорию?")
                .setMessage("Категория «" + category.getName()
                        + "» исчезнет из списков. Существующие операции сохранят её название.")
                .setPositiveButton("Удалить", (dialog, which) -> deleteCategory(category))
                .setNegativeButton("Отмена", null)
                .show();
    }

    private void deleteCategory(Category category) {
        new Thread(() -> {
            try {
                syncRepository.deleteCategory(category.getId());
                post(() -> {
                    Toast.makeText(this, "Категория удалена", Toast.LENGTH_SHORT).show();
                    renderCategories();
                });
            } catch (Exception error) {
                post(() -> Toast.makeText(this, readableError(error), Toast.LENGTH_LONG).show());
            }
        }, "category-delete").start();
    }

    private void buildIconPresets(LinearLayout row, String[] selectedIcon) {
        row.removeAllViews();
        for (String icon : CategorySeed.ICONS) {
            TextView chip = new TextView(this);
            LinearLayout.LayoutParams params =
                    new LinearLayout.LayoutParams(dp(44), dp(44));
            params.setMarginEnd(dp(8));
            chip.setLayoutParams(params);
            chip.setGravity(android.view.Gravity.CENTER);
            chip.setText(icon);
            chip.setTextSize(21);
            chip.setTag(icon);
            chip.setOnClickListener(v -> {
                selectedIcon[0] = icon;
                refreshIconPresets(row, icon);
            });
            row.addView(chip);
        }
        refreshIconPresets(row, selectedIcon[0]);
    }

    private void refreshIconPresets(LinearLayout row, String selected) {
        int selectedBackground = ThemeManager.secondaryContainer(this);
        int normalBackground = ThemeManager.surfaceVariant(this);
        for (int i = 0; i < row.getChildCount(); i++) {
            View child = row.getChildAt(i);
            boolean isSelected = selected.equals(child.getTag());
            child.setBackground(circle(isSelected ? selectedBackground : normalBackground,
                    isSelected ? ThemeManager.primary(this) : 0,
                    isSelected ? dp(2) : 0, dp(22)));
        }
    }

    private void buildColorPresets(LinearLayout row, String[] selectedColor) {
        row.removeAllViews();
        for (String color : CategorySeed.COLORS) {
            View swatch = new View(this);
            LinearLayout.LayoutParams params =
                    new LinearLayout.LayoutParams(dp(38), dp(38));
            params.setMarginEnd(dp(10));
            swatch.setLayoutParams(params);
            swatch.setTag(color);
            swatch.setOnClickListener(v -> {
                selectedColor[0] = color;
                refreshColorPresets(row, color);
            });
            row.addView(swatch);
        }
        refreshColorPresets(row, selectedColor[0]);
    }

    private void refreshColorPresets(LinearLayout row, String selected) {
        for (int i = 0; i < row.getChildCount(); i++) {
            View child = row.getChildAt(i);
            String color = String.valueOf(child.getTag());
            boolean isSelected = selected.equalsIgnoreCase(color);
            child.setBackground(circle(parseColor(color, 0xFF868E96),
                    isSelected ? ThemeManager.onSurface(this) : ThemeManager.outlineVariant(this),
                    isSelected ? dp(3) : dp(1), dp(19)));
        }
    }

    private GradientDrawable circle(int color, int strokeColor, int strokeWidth, int size) {
        GradientDrawable drawable = new GradientDrawable();
        drawable.setShape(GradientDrawable.OVAL);
        drawable.setColor(color);
        if (strokeWidth > 0) {
            drawable.setStroke(strokeWidth, strokeColor);
        }
        if (size > 0) {
            drawable.setSize(size, size);
        }
        return drawable;
    }

    private static int parseColor(String value, int fallback) {
        try {
            return Color.parseColor(value);
        } catch (Exception ignored) {
            return fallback;
        }
    }

    private String readableError(Exception error) {
        String message = error == null ? null : error.getMessage();
        if (message == null || message.trim().isEmpty()) {
            return "Не удалось сохранить категорию";
        }
        return message;
    }

    private void post(Runnable action) {
        Activity activity = this;
        activity.runOnUiThread(() -> {
            if (!isFinishing() && !isDestroyed()) {
                action.run();
            }
        });
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}
