package com.andrew.fintrack.v4.accounts;

/**
 * Pure validation for the account form. Keeps the rules out of the dialog so
 * they can be unit tested without Android dependencies.
 */
public final class AccountFormValidator {
    public static final String CREDIT_CARD_TYPE = "Кредитная карта";

    private final String nameError;
    private final String balanceError;
    private final String limitError;
    private final double balance;
    private final double creditLimit;

    private AccountFormValidator(String nameError, String balanceError, String limitError,
                                 double balance, double creditLimit) {
        this.nameError = nameError;
        this.balanceError = balanceError;
        this.limitError = limitError;
        this.balance = balance;
        this.creditLimit = creditLimit;
    }

    public static boolean isCreditCard(String type) {
        return CREDIT_CARD_TYPE.equalsIgnoreCase(type);
    }

    /**
     * @param balanceText  initial balance or current debt; ignored when editing
     *                     because the balance is read-only after creation
     * @param editing      true when the form edits an existing account
     * @param existingDebt current debt of an edited credit card (0 otherwise)
     */
    public static AccountFormValidator validate(String name, String balanceText, String limitText,
                                                boolean creditCard, boolean editing,
                                                double existingDebt) {
        String nameError = null;
        String balanceError = null;
        String limitError = null;
        double balance = 0;
        double creditLimit = 0;

        if (name == null || name.trim().isEmpty()) {
            nameError = "Введите название счёта";
        }

        if (!editing) {
            Double parsed = parseAmount(balanceText);
            if (parsed == null) {
                balanceError = "Некорректная сумма";
            } else {
                balance = parsed;
                if (balance < 0) {
                    balanceError = "Сумма не может быть отрицательной";
                }
            }
        }

        if (creditCard) {
            Double parsedLimit = parseAmount(limitText);
            if (parsedLimit == null) {
                limitError = "Некорректная сумма";
            } else {
                creditLimit = parsedLimit;
                if (creditLimit <= 0) {
                    limitError = "Кредитный лимит должен быть больше нуля";
                } else if (!editing && balanceError == null && balance > creditLimit) {
                    balanceError = "Задолженность не может превышать лимит";
                } else if (editing && creditLimit + 0.005 < existingDebt) {
                    limitError = "Лимит не может быть меньше текущей задолженности";
                }
            }
        }

        return new AccountFormValidator(nameError, balanceError, limitError, balance, creditLimit);
    }

    /** Empty input means 0; null means the text is not a number. */
    public static Double parseAmount(String raw) {
        if (raw == null) {
            return 0.0;
        }
        String value = raw.trim()
                .replace('\u00A0', ' ')
                .replace(" ", "")
                .replace(',', '.');
        if (value.isEmpty()) {
            return 0.0;
        }
        try {
            return Double.parseDouble(value);
        } catch (NumberFormatException error) {
            return null;
        }
    }

    public boolean isValid() {
        return nameError == null && balanceError == null && limitError == null;
    }

    public String getNameError() {
        return nameError;
    }

    public String getBalanceError() {
        return balanceError;
    }

    public String getLimitError() {
        return limitError;
    }

    /** Parsed initial balance; 0 when editing or invalid. */
    public double getBalance() {
        return balance;
    }

    /** Parsed credit limit; 0 for non-credit accounts or invalid input. */
    public double getCreditLimit() {
        return creditLimit;
    }
}
