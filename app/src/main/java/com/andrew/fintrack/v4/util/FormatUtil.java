package com.andrew.fintrack.v4.util;

import java.util.Locale;

/**
 * Olive money display: no ".00" noise, comma decimals, non-breaking grouping
 * spaces and a non-breaking space before the ruble sign.
 */
public final class FormatUtil {
    private static final char NBSP = '\u00A0';

    private FormatUtil() {
    }

    public static String money(double amount) {
        return moneyMinor(Math.round(amount * 100.0));
    }

    public static String moneyMinor(long minor) {
        boolean negative = minor < 0;
        long absolute = Math.abs(minor);
        long rubles = absolute / 100;
        int kopecks = (int) (absolute % 100);

        String digits = Long.toString(rubles);
        StringBuilder grouped = new StringBuilder(digits.length() + 8);
        for (int i = 0; i < digits.length(); i++) {
            if (i > 0 && (digits.length() - i) % 3 == 0) {
                grouped.append(NBSP);
            }
            grouped.append(digits.charAt(i));
        }
        if (kopecks != 0) {
            grouped.append(',')
                    .append(String.format(Locale.US, "%02d", kopecks));
        }
        grouped.append(NBSP).append('₽');
        if (negative) {
            grouped.insert(0, '−');
        }
        return grouped.toString();
    }
}
