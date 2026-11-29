package com.andrew.fintrack;

import android.content.Context;
import android.content.SharedPreferences;

import androidx.biometric.BiometricManager;

import java.security.MessageDigest;

public class SecurityManager {
    private static final String PREFS_NAME = "fintrack_security_prefs";

    private static final String KEY_APP_LOCK_ENABLED = "key_app_lock_enabled";
    private static final String KEY_BIOMETRIC_ENABLED = "key_biometric_enabled";
    private static final String KEY_PIN_HASH = "key_pin_hash";
    private static final String KEY_AUTO_LOCK_TIMEOUT = "key_auto_lock_timeout";
    private static final String KEY_LAST_BACKGROUND_TIME = "key_last_background_time";

    private static boolean isCurrentlyUnlockedSession = false;

    public static final long TIMEOUT_IMMEDIATELY = 0L;
    public static final long TIMEOUT_30_SEC = 30_000L;
    public static final long TIMEOUT_1_MIN = 60_000L;
    public static final long TIMEOUT_5_MIN = 300_000L;
    public static final long TIMEOUT_15_MIN = 900_000L;

    public static boolean isAppLockEnabled(Context context) {
        SharedPreferences prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        return prefs.getBoolean(KEY_APP_LOCK_ENABLED, false);
    }

    public static void setAppLockEnabled(Context context, boolean enabled) {
        SharedPreferences prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        prefs.edit().putBoolean(KEY_APP_LOCK_ENABLED, enabled).apply();
    }

    public static boolean isBiometricEnabled(Context context) {
        SharedPreferences prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        return prefs.getBoolean(KEY_BIOMETRIC_ENABLED, false);
    }

    public static void setBiometricEnabled(Context context, boolean enabled) {
        SharedPreferences prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        prefs.edit().putBoolean(KEY_BIOMETRIC_ENABLED, enabled).apply();
    }

    public static long getAutoLockTimeoutMillis(Context context) {
        SharedPreferences prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        return prefs.getLong(KEY_AUTO_LOCK_TIMEOUT, TIMEOUT_IMMEDIATELY);
    }

    public static void setAutoLockTimeoutMillis(Context context, long timeoutMillis) {
        SharedPreferences prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        prefs.edit().putLong(KEY_AUTO_LOCK_TIMEOUT, timeoutMillis).apply();
    }

    public static boolean hasPinSet(Context context) {
        SharedPreferences prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        String hash = prefs.getString(KEY_PIN_HASH, null);
        return hash != null && !hash.trim().isEmpty();
    }

    public static void savePin(Context context, String pin) {
        String hash = hashPin(pin);
        SharedPreferences prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        prefs.edit().putString(KEY_PIN_HASH, hash).apply();
    }

    public static boolean verifyPin(Context context, String inputPin) {
        String inputHash = hashPin(inputPin);
        SharedPreferences prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        String savedHash = prefs.getString(KEY_PIN_HASH, "");
        return savedHash.equalsIgnoreCase(inputHash);
    }

    public static String hashPin(String pin) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hash = digest.digest(("fintrack_salt_" + pin).getBytes("UTF-8"));
            StringBuilder hexString = new StringBuilder();
            for (byte b : hash) {
                String hex = Integer.toHexString(0xff & b);
                if (hex.length() == 1) hexString.append('0');
                hexString.append(hex);
            }
            return hexString.toString();
        } catch (Exception e) {
            return pin;
        }
    }

    public static boolean isBiometricHardwareAvailable(Context context) {
        try {
            BiometricManager bm = BiometricManager.from(context);
            int canAuth = bm.canAuthenticate(BiometricManager.Authenticators.BIOMETRIC_STRONG);
            return canAuth == BiometricManager.BIOMETRIC_SUCCESS;
        } catch (Exception e) {
            return false;
        }
    }

    public static void onAppBackgrounded(Context context) {
        SharedPreferences prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        prefs.edit().putLong(KEY_LAST_BACKGROUND_TIME, System.currentTimeMillis()).apply();
    }

    public static boolean shouldLockApp(Context context) {
        if (!isAppLockEnabled(context) || !hasPinSet(context)) {
            return false;
        }

        if (!isCurrentlyUnlockedSession) {
            return true;
        }

        SharedPreferences prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        long lastBg = prefs.getLong(KEY_LAST_BACKGROUND_TIME, 0);
        long timeout = getAutoLockTimeoutMillis(context);

        if (lastBg == 0) {
            return false;
        }

        long diff = System.currentTimeMillis() - lastBg;
        return diff >= timeout;
    }

    public static void setSessionUnlocked(boolean unlocked) {
        isCurrentlyUnlockedSession = unlocked;
    }

    public static String getAutoLockTimeoutTitle(long timeoutMillis) {
        if (timeoutMillis == TIMEOUT_30_SEC) return "Через 30 секунд";
        if (timeoutMillis == TIMEOUT_1_MIN) return "Через 1 минуту";
        if (timeoutMillis == TIMEOUT_5_MIN) return "Через 5 минут";
        if (timeoutMillis == TIMEOUT_15_MIN) return "Через 15 минут";
        return "Сразу при сворачивании";
    }
}
