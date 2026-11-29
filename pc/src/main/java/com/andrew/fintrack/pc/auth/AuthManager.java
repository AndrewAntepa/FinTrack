package com.andrew.fintrack.pc.auth;

import com.andrew.fintrack.pc.config.AppConfig;

/**
 * Owns the pairing session stored in {@link AppConfig}.
 */
public final class AuthManager {
    private final AppConfig config;

    public AuthManager(AppConfig config) {
        this.config = config;
    }

    public boolean isPaired() {
        String token = config.getToken();
        return token != null && !token.trim().isEmpty();
    }

    public String getToken() {
        return config.getToken();
    }

    public String getDeviceId() {
        return config.getDeviceId();
    }

    public String getUserId() {
        return config.getUserId();
    }

    public String getDeviceName() {
        return config.getDeviceName();
    }

    public void saveSession(String token, String deviceId, String userId, String deviceName) {
        config.setToken(token);
        config.setDeviceId(deviceId);
        config.setUserId(userId);
        config.setDeviceName(deviceName);
        config.save();
    }

    public void clearSession() {
        config.setToken(null);
        config.setDeviceId(null);
        config.setUserId(null);
        config.save();
    }
}
