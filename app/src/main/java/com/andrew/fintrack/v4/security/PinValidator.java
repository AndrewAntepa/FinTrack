package com.andrew.fintrack.v4.security;

/**
 * Pure PIN validation used by the security screen dialogs. No Android
 * dependencies so the rules can be unit tested directly.
 */
public final class PinValidator {
    public static final int PIN_LENGTH = 4;

    public static final class Result {
        private final String oldPinError;
        private final String newPinError;
        private final String confirmationError;

        private Result(String oldPinError, String newPinError, String confirmationError) {
            this.oldPinError = oldPinError;
            this.newPinError = newPinError;
            this.confirmationError = confirmationError;
        }

        public boolean isValid() {
            return oldPinError == null && newPinError == null && confirmationError == null;
        }

        public String getOldPinError() {
            return oldPinError;
        }

        public String getNewPinError() {
            return newPinError;
        }

        public String getConfirmationError() {
            return confirmationError;
        }
    }

    public static boolean isFourDigits(String pin) {
        if (pin == null || pin.length() != PIN_LENGTH) {
            return false;
        }
        for (int i = 0; i < PIN_LENGTH; i++) {
            char ch = pin.charAt(i);
            if (ch < '0' || ch > '9') {
                return false;
            }
        }
        return true;
    }

    public static Result validateSetup(String pin, String confirmation) {
        String pinError = null;
        String confirmationError = null;

        if (!isFourDigits(pin)) {
            pinError = "PIN-код должен состоять из 4 цифр";
        } else if (!pin.equals(confirmation)) {
            confirmationError = "PIN-коды не совпадают";
        }

        return new Result(null, pinError, confirmationError);
    }

    public static Result validateChange(String oldPin, String newPin, String confirmation) {
        String oldError = null;
        String newError = null;
        String confirmationError = null;

        if (!isFourDigits(oldPin)) {
            oldError = "Введите текущий 4-значный PIN-код";
        }
        if (!isFourDigits(newPin)) {
            newError = "PIN-код должен состоять из 4 цифр";
        } else if (!newPin.equals(confirmation)) {
            confirmationError = "PIN-коды не совпадают";
        }

        return new Result(oldError, newError, confirmationError);
    }
}
