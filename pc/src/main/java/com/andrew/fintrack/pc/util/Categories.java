package com.andrew.fintrack.pc.util;

import com.andrew.fintrack.pc.config.AppConfig;
import com.andrew.fintrack.pc.network.ApiClient;
import com.andrew.fintrack.pc.network.dto.CategoryDto;
import com.andrew.fintrack.pc.network.dto.CategoryListResponse;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.logging.Level;
import java.util.logging.Logger;

import retrofit2.Call;
import retrofit2.Callback;
import retrofit2.Response;

/** Category lists shared by the PC dialogs, refreshed from the server. */
public final class Categories {
    private static final Logger LOG = Logger.getLogger(Categories.class.getName());

    public static final List<String> EXPENSE = List.of(
            "Еда", "Продукты", "Транспорт", "Такси", "Жильё", "Подписки",
            "Покупки", "Развлечения", "Здоровье", "Образование", "Кредитная карта", "Другое");

    public static final List<String> INCOME = List.of(
            "Зарплата", "Стипендия", "Подработка", "Подарок", "Возврат", "Другое");

    private static volatile List<String> expense = EXPENSE;
    private static volatile List<String> income = INCOME;
    private static volatile Map<String, String> expenseIcons = Map.of();
    private static volatile Map<String, String> incomeIcons = Map.of();
    private static volatile Map<String, String> expenseColors = Map.of();
    private static volatile Map<String, String> incomeColors = Map.of();

    private Categories() {
    }

    public static List<String> expense() {
        return expense;
    }

    public static List<String> income() {
        return income;
    }

    /** Accent color for a category, or the Olive primary fallback. */
    public static String colorFor(String type, String category) {
        String name = category == null ? "" : category.trim().toLowerCase(Locale.ROOT);
        Map<String, String> colors = "income".equalsIgnoreCase(type) ? incomeColors : expenseColors;
        String color = colors.get(name);
        return color == null || color.isBlank() ? "#566935" : color;
    }

    /** Emoji for a category, falling back to a built-in mapping. */
    public static String iconFor(String type, String category) {
        String name = category == null ? "" : category.trim();
        Map<String, String> icons = "income".equalsIgnoreCase(type) ? incomeIcons : expenseIcons;
        String icon = icons.get(name.toLowerCase(Locale.ROOT));
        if (icon != null && !icon.isBlank()) {
            return icon;
        }
        if ("transfer".equalsIgnoreCase(type) || "transfer".equalsIgnoreCase(name)) {
            return "⇄";
        }
        if ("credit_payment".equalsIgnoreCase(type) || "credit_card".equalsIgnoreCase(name)) {
            return "💳";
        }
        switch (name.toLowerCase(Locale.ROOT)) {
            case "еда": return "🍔";
            case "продукты": return "🛒";
            case "транспорт": return "🚌";
            case "такси": return "🚕";
            case "жильё": return "🏠";
            case "подписки": return "🔁";
            case "покупки": return "🛍";
            case "развлечения": return "🎬";
            case "здоровье": return "💊";
            case "образование": return "🎓";
            case "зарплата": return "💼";
            case "стипендия": return "🎓";
            case "подработка": return "💻";
            case "подарок": return "🎁";
            case "возврат": return "↩";
            default: return "📦";
        }
    }

    /** Refreshes the local catalog from GET /categories; keeps fallback on error. */
    public static void refresh(AppConfig config) {
        try {
            ApiClient.service(config).categories().enqueue(new Callback<>() {
                @Override
                public void onResponse(Call<CategoryListResponse> call,
                                       Response<CategoryListResponse> response) {
                    if (response.isSuccessful() && response.body() != null) {
                        update(response.body().getItems());
                    } else {
                        LOG.warning("Categories request failed: HTTP " + response.code());
                    }
                }

                @Override
                public void onFailure(Call<CategoryListResponse> call, Throwable throwable) {
                    LOG.log(Level.FINE, "Categories request failed; using fallback", throwable);
                }
            });
        } catch (RuntimeException error) {
            LOG.log(Level.FINE, "Categories request could not be created", error);
        }
    }

    /** Replaces the in-memory catalog with the server list (may be empty). */
    public static void update(List<CategoryDto> items) {
        List<CategoryDto> sorted = new ArrayList<>();
        if (items != null) {
            for (CategoryDto item : items) {
                if (item != null && item.getName() != null && !item.getName().isBlank()) {
                    sorted.add(item);
                }
            }
        }
        sorted.sort(Comparator
                .comparingInt(CategoryDto::getSortOrder)
                .thenComparing(item -> item.getName().toLowerCase()));

        List<String> expenses = new ArrayList<>();
        List<String> incomes = new ArrayList<>();
        Map<String, String> colorsExpense = new HashMap<>();
        Map<String, String> colorsIncome = new HashMap<>();
        Map<String, String> iconsExpense = new HashMap<>();
        Map<String, String> iconsIncome = new HashMap<>();
        for (CategoryDto item : sorted) {
            boolean isIncome = "income".equalsIgnoreCase(item.getType());
            if (isIncome) {
                incomes.add(item.getName());
                if (item.getIcon() != null) {
                    iconsIncome.put(item.getName().toLowerCase(Locale.ROOT), item.getIcon());
                }
                if (item.getColor() != null) {
                    colorsIncome.put(item.getName().toLowerCase(Locale.ROOT), item.getColor());
                }
            } else {
                expenses.add(item.getName());
                if (item.getIcon() != null) {
                    iconsExpense.put(item.getName().toLowerCase(Locale.ROOT), item.getIcon());
                }
                if (item.getColor() != null) {
                    colorsExpense.put(item.getName().toLowerCase(Locale.ROOT), item.getColor());
                }
            }
        }
        expense = List.copyOf(expenses);
        income = List.copyOf(incomes);
        expenseIcons = Map.copyOf(iconsExpense);
        incomeIcons = Map.copyOf(iconsIncome);
        expenseColors = Map.copyOf(colorsExpense);
        incomeColors = Map.copyOf(colorsIncome);
    }
}
