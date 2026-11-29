package com.andrew.fintrack.auth;

import android.content.Context;
import android.content.SharedPreferences;

import androidx.security.crypto.EncryptedSharedPreferences;
import androidx.security.crypto.MasterKey;

/**
 * Stores the device bearer token and pairing metadata in encrypted preferences.
 */
public final class AuthManager {
    private static final String PREFS_NAME = "fintrack_auth_secure";
    private static final String KEY_TOKEN = "token";
    private static final String KEY_DEVICE_ID = "device_id";
    private static final String KEY_USER_ID = "user_id";
    private static final String KEY_DEVICE_NAME = "device_name";
    private static final String KEY_PLATFORM = "platform";

    private static volatile AuthManager instance;

    private final SharedPreferences prefs;

    /** Visible for tests: inject any SharedPreferences implementation. */
    AuthManager(SharedPreferences prefs) {
        this.prefs = prefs;
    }

    public static AuthManager getInstance(Context context) {
        AuthManager local = instance;
        if (local == null) {
            synchronized (AuthManager.class) {
                local = instance;
                if (local == null) {
                    local = new AuthManager(createEncryptedPrefs(context.getApplicationContext()));
                    instance = local;
                }
            }
        }
        return local;
    }

    public void saveToken(String token) {
        prefs.edit().putString(KEY_TOKEN, token).apply();
    }

    public String getToken() {
        return prefs.getString(KEY_TOKEN, null);
    }

    public void clearToken() {
        prefs.edit().remove(KEY_TOKEN).apply();
    }

    public void saveDeviceInfo(String deviceId, String userId, String deviceName, String platform) {
        prefs.edit()
                .putString(KEY_DEVICE_ID, deviceId)
                .putString(KEY_USER_ID, userId)
                .putString(KEY_DEVICE_NAME, deviceName)
                .putString(KEY_PLATFORM, platform)
                .apply();
    }

    public String getDeviceId() {
        return prefs.getString(KEY_DEVICE_ID, null);
    }

    public String getUserId() {
        return prefs.getString(KEY_USER_ID, null);
    }

    public String getDeviceName() {
        return prefs.getString(KEY_DEVICE_NAME, null);
    }

    public String getPlatform() {
        return prefs.getString(KEY_PLATFORM, null);
    }

    public boolean isPaired() {
        String token = getToken();
        return token != null && !token.trim().isEmpty();
    }

    /** Clears the token and all pairing metadata. */
    public void clearSession() {
        prefs.edit().clear().apply();
    }

    private static SharedPreferences createEncryptedPrefs(Context context) {
        try {
            MasterKey masterKey = new MasterKey.Builder(context)
                    .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
                    .build();
            return EncryptedSharedPreferences.create(
                    context,
                    PREFS_NAME,
                    masterKey,
                    EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                    EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
            );
        } catch (Exception e) {
            throw new IllegalStateException("Unable to open encrypted auth preferences", e);
        }
    }
}
