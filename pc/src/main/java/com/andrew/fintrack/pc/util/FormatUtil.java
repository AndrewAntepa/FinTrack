package com.andrew.fintrack.pc.util;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.Locale;

/**
 * Formatting helpers shared by all views.
 */
public final class FormatUtil {
    private static final DateTimeFormatter DATE_FORMAT = DateTimeFormatter.ofPattern("dd.MM.yyyy");

    private FormatUtil() {
    }

    /** Formats minor units (kopecks) as {@code 1 234,56 ₽}. */
    public static String money(long minor) {
        boolean negative = minor < 0;
        long absolute = Math.abs(minor);
        long units = absolute / 100;
        int cents = (int) (absolute % 100);
        return (negative ? "-" : "") + group(units) + ","
                + String.format(Locale.US, "%02d", cents) + " ₽";
    }

    /** Converts {@code yyyy-MM-dd} to {@code dd.MM.yyyy}; returns the input on parse errors. */
    public static String date(String isoDate) {
        if (isoDate == null || isoDate.trim().isEmpty()) {
            return "";
        }
        try {
            return LocalDate.parse(isoDate.trim()).format(DATE_FORMAT);
        } catch (DateTimeParseException e) {
            return isoDate;
        }
    }

    public static String typeLabel(String type) {
        if ("expense".equalsIgnoreCase(type)) {
            return "Расход";
        }
        if ("income".equalsIgnoreCase(type)) {
            return "Доход";
        }
        if ("transfer".equalsIgnoreCase(type)) {
            return "Перевод";
        }
        if ("credit_payment".equalsIgnoreCase(type)) {
            return "Погашение кредитки";
        }
        if ("goal_deposit".equalsIgnoreCase(type)) {
            return "Пополнение цели";
        }
        if ("goal_withdraw".equalsIgnoreCase(type)) {
            return "Снятие с цели";
        }
        return type == null ? "" : type;
    }

    public static String categoryLabel(String type, String category) {
        if ("transfer".equalsIgnoreCase(type)) {
            return "Перевод";
        }
        if ("credit_payment".equalsIgnoreCase(type)) {
            return "Погашение кредитки";
        }
        if ("transfer".equalsIgnoreCase(category)) {
            return "Перевод";
        }
        if ("credit_card".equalsIgnoreCase(category)) {
            return "Кредитная карта";
        }
        return category == null ? "" : category;
    }

    /** Parses a ruble amount ("1 234,56" or "1234.56") into minor units. */
    public static long parseAmountMinor(String raw) {        if (raw == null) {
            return 0;
        }
        String normalized = raw.replace('\u00A0', ' ')
                .replace(" ", "")
                .replace(',', '.')
                .trim();
        if (normalized.isEmpty()) {
            return 0;
        }
        try {
            return new BigDecimal(normalized)
                    .movePointRight(2)
                    .setScale(0, RoundingMode.HALF_UP)
                    .longValueExact();
        } catch (ArithmeticException | NumberFormatException e) {
            return 0;
        }
    }

    private static String group(long value) {
        String digits = Long.toString(value);
        StringBuilder result = new StringBuilder(digits.length() + digits.length() / 3);
        int count = 0;
        for (int i = digits.length() - 1; i >= 0; i--) {
            result.append(digits.charAt(i));
            count++;
            if (count == 3 && i > 0) {
                result.append(' ');
                count = 0;
            }
        }
        return result.reverse().toString();
    }
}
