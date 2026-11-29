package com.andrew.fintrack;

import android.content.Context;
import android.content.SharedPreferences;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

public class DashboardWidgetManager {
    private static final String PREFS_NAME = "fintrack_dashboard_prefs";
    private static final String KEY_WIDGET_ORDER = "key_widget_order";
    private static final String KEY_WIDGET_VISIBILITY_PREFIX = "key_widget_vis_";

    public static final String WIDGET_TOTAL_MONEY = "total_money";
    public static final String WIDGET_ACCOUNT_BALANCES = "account_balances";
    public static final String WIDGET_MONTHLY_FLOW = "monthly_flow";
    public static final String WIDGET_END_OF_MONTH_FORECAST = "end_of_month_forecast";
    public static final String WIDGET_MONTHLY_BUDGET = "monthly_budget";
    public static final String WIDGET_SAVINGS_RECOMMENDATION = "savings_recommendation";
    public static final String WIDGET_BUDGET_WARNINGS = "budget_warnings";
    public static final String WIDGET_RECENT_TRANSACTIONS = "recent_transactions";

    public static final List<String> ALL_WIDGETS = Arrays.asList(
            WIDGET_TOTAL_MONEY,
            WIDGET_ACCOUNT_BALANCES,
            WIDGET_MONTHLY_FLOW,
            WIDGET_END_OF_MONTH_FORECAST,
            WIDGET_MONTHLY_BUDGET,
            WIDGET_SAVINGS_RECOMMENDATION,
            WIDGET_BUDGET_WARNINGS,
            WIDGET_RECENT_TRANSACTIONS
    );

    public static List<String> getWidgetOrder(Context context) {
        SharedPreferences prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        String saved = prefs.getString(KEY_WIDGET_ORDER, null);
        if (saved == null || saved.trim().isEmpty()) {
            return new ArrayList<>(ALL_WIDGETS);
        }

        String[] parts = saved.split(",");
        List<String> list = new ArrayList<>();
        for (String p : parts) {
            String trimmed = p.trim();
            if (ALL_WIDGETS.contains(trimmed) && !list.contains(trimmed)) {
                list.add(trimmed);
            }
        }
        for (String w : ALL_WIDGETS) {
            if (!list.contains(w)) {
                list.add(w);
            }
        }
        return list;
    }

    public static void saveWidgetOrder(Context context, List<String> order) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < order.size(); i++) {
            sb.append(order.get(i));
            if (i < order.size() - 1) {
                sb.append(",");
            }
        }
        SharedPreferences prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        prefs.edit().putString(KEY_WIDGET_ORDER, sb.toString()).apply();
    }

    public static boolean isWidgetVisible(Context context, String widgetId) {
        SharedPreferences prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        return prefs.getBoolean(KEY_WIDGET_VISIBILITY_PREFIX + widgetId, true);
    }

    public static void setWidgetVisible(Context context, String widgetId, boolean visible) {
        SharedPreferences prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        prefs.edit().putBoolean(KEY_WIDGET_VISIBILITY_PREFIX + widgetId, visible).apply();
    }

    public static String getWidgetTitle(String widgetId) {
        switch (widgetId) {
            case WIDGET_TOTAL_MONEY:
                return "Всего денег (Общий баланс)";
            case WIDGET_ACCOUNT_BALANCES:
                return "Счета и кошельки";
            case WIDGET_MONTHLY_FLOW:
                return "Доходы и расходы за месяц";
            case WIDGET_END_OF_MONTH_FORECAST:
                return "Прогноз на конец месяца";
            case WIDGET_MONTHLY_BUDGET:
                return "Месячный бюджет и остаток";
            case WIDGET_SAVINGS_RECOMMENDATION:
                return "Рекомендация сбережений";
            case WIDGET_BUDGET_WARNINGS:
                return "Предупреждения по бюджетам";
            case WIDGET_RECENT_TRANSACTIONS:
                return "Последние операции";
            default:
                return widgetId;
        }
    }
}
