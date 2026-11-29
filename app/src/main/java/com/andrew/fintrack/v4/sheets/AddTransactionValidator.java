package com.andrew.fintrack.v4.sheets;

/**
 * Pure validation helpers for the Olive add-operation sheet. Kept free of
 * Android dependencies so the rules can be unit-tested without a device.
 */
public final class AddTransactionValidator {
    private AddTransactionValidator() {
    }

    /**
     * Parses a user-entered amount. Accepts comma or dot as the decimal
     * separator and ignores grouping spaces.
     *
     * @return a positive amount, or {@code -1} when the input is empty,
     *         malformed, zero or negative.
     */
    public static double parseAmount(String raw) {
        if (raw == null) {
            return -1;
        }
        String cleaned = raw.trim()
                .replace('\u00A0', ' ')
                .replace(" ", "")
                .replace('\u202F', ' ')
                .replace(" ", "")
                .replace(',', '.');
        if (cleaned.isEmpty()) {
            return -1;
        }
        try {
            double value = Double.parseDouble(cleaned);
            return Double.isFinite(value) && value > 0 ? value : -1;
        } catch (NumberFormatException ignored) {
            return -1;
        }
    }

    /** A transfer needs two different, already selected accounts. */
    public static boolean isValidTransfer(long fromAccountId, long toAccountId) {
        return fromAccountId > 0 && toAccountId > 0 && fromAccountId != toAccountId;
    }
}
