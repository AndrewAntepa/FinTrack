package com.andrew.fintrack.v4.sheets;

/**
 * Amount editing helpers for the Olive custom keypad. The raw value is kept
 * as digits plus at most one comma; display adds thousands separators.
 */
public final class AmountParser {
    private static final int MAX_INTEGER_DIGITS = 9;
    private static final int MAX_FRACTION_DIGITS = 2;

    private AmountParser() {
    }

    /** Appends one digit, respecting the two-decimal and integer limits. */
    public static String appendDigit(String raw, char digit) {
        String value = raw == null ? "" : raw;
        int comma = value.indexOf(',');
        if (comma >= 0) {
            String fraction = value.substring(comma + 1);
            if (fraction.length() >= MAX_FRACTION_DIGITS) {
                return value;
            }
            return value + digit;
        }
        if (value.length() >= MAX_INTEGER_DIGITS) {
            return value;
        }
        if (value.isEmpty()) {
            return String.valueOf(digit);
        }
        if ("0".equals(value)) {
            return digit == '0' ? value : String.valueOf(digit);
        }
        return value + digit;
    }

    /** Adds a comma only once and never as the first character. */
    public static String appendComma(String raw) {
        String value = raw == null ? "" : raw;
        if (value.isEmpty() || value.indexOf(',') >= 0) {
            return value;
        }
        return value + ",";
    }

    /** Removes the last character. */
    public static String backspace(String raw) {
        if (raw == null || raw.isEmpty()) {
            return "";
        }
        return raw.substring(0, raw.length() - 1);
    }

    /** Formats "1234,56" as "1 234,56". */
    public static String format(String raw) {
        String value = raw == null ? "" : raw;
        if (value.isEmpty()) {
            return "";
        }
        int comma = value.indexOf(',');
        String integer = comma >= 0 ? value.substring(0, comma) : value;
        String fraction = comma >= 0 ? value.substring(comma + 1) : null;
        if (integer.isEmpty()) {
            integer = "0";
        }
        StringBuilder grouped = new StringBuilder();
        int digits = 0;
        for (int i = integer.length() - 1; i >= 0; i--) {
            grouped.append(integer.charAt(i));
            digits++;
            if (digits % 3 == 0 && i > 0) {
                grouped.append('\u00A0');
            }
        }
        grouped.reverse();
        if (fraction == null) {
            return grouped.toString();
        }
        return grouped + "," + fraction;
    }

    /**
     * Parses a display/raw amount into minor units (kopecks).
     * "1 234,56" → 123456, "100" → 10000, "0,5" → 50, invalid → 0.
     */
    public static long parseMinor(String raw) {
        if (raw == null) {
            return 0;
        }
        String cleaned = raw.replace('\u00A0', ' ')
                .replace('\u202F', ' ')
                .replace(" ", "");
        if (cleaned.isEmpty()) {
            return 0;
        }
        int comma = cleaned.indexOf(',');
        String integer = comma >= 0 ? cleaned.substring(0, comma) : cleaned;
        String fraction = comma >= 0 ? cleaned.substring(comma + 1) : "";
        if (integer.isEmpty()) {
            integer = "0";
        }
        if (!isDigits(integer) || !isDigits(fraction)) {
            return 0;
        }
        if (integer.length() > MAX_INTEGER_DIGITS) {
            return 0;
        }
        if (fraction.length() > MAX_FRACTION_DIGITS) {
            fraction = fraction.substring(0, MAX_FRACTION_DIGITS);
        }
        while (fraction.length() < MAX_FRACTION_DIGITS) {
            fraction += "0";
        }
        try {
            return Long.parseLong(integer) * 100L + Long.parseLong(fraction);
        } catch (NumberFormatException ignored) {
            return 0;
        }
    }

    public static double toAmount(long minor) {
        return minor / 100.0;
    }

    private static boolean isDigits(String value) {
        for (int i = 0; i < value.length(); i++) {
            if (!Character.isDigit(value.charAt(i))) {
                return false;
            }
        }
        return true;
    }
}
