package com.andrew.fintrack.auth;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.content.SharedPreferences;

import org.junit.Before;
import org.junit.Test;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

public class AuthManagerTest {
    private InMemorySharedPreferences prefs;
    private AuthManager authManager;

    @Before
    public void setUp() {
        prefs = new InMemorySharedPreferences();
        authManager = new AuthManager(prefs);
    }

    @Test
    public void startsUnpaired() {
        assertFalse(authManager.isPaired());
        assertNull(authManager.getToken());
    }

    @Test
    public void savesAndReadsToken() {
        authManager.saveToken("token-123");
        assertEquals("token-123", authManager.getToken());
        assertTrue(authManager.isPaired());
    }

    @Test
    public void blankTokenIsNotPaired() {
        authManager.saveToken("   ");
        assertFalse(authManager.isPaired());
    }

    @Test
    public void savesDeviceInfo() {
        authManager.saveDeviceInfo("device-1", "user-1", "Pixel", "android");

        assertEquals("device-1", authManager.getDeviceId());
        assertEquals("user-1", authManager.getUserId());
        assertEquals("Pixel", authManager.getDeviceName());
        assertEquals("android", authManager.getPlatform());
    }

    @Test
    public void clearTokenKeepsDeviceInfo() {
        authManager.saveToken("token-123");
        authManager.saveDeviceInfo("device-1", "user-1", "Pixel", "android");

        authManager.clearToken();

        assertNull(authManager.getToken());
        assertFalse(authManager.isPaired());
        assertEquals("device-1", authManager.getDeviceId());
    }

    @Test
    public void clearSessionRemovesEverything() {
        authManager.saveToken("token-123");
        authManager.saveDeviceInfo("device-1", "user-1", "Pixel", "android");

        authManager.clearSession();

        assertNull(authManager.getToken());
        assertNull(authManager.getDeviceId());
        assertNull(authManager.getUserId());
        assertNull(authManager.getDeviceName());
        assertNull(authManager.getPlatform());
        assertFalse(authManager.isPaired());
    }

    private static final class InMemorySharedPreferences implements SharedPreferences {
        private final Map<String, Object> values = new HashMap<>();

        @Override
        public Map<String, ?> getAll() {
            return new HashMap<>(values);
        }

        @Override
        public String getString(String key, String defValue) {
            Object value = values.get(key);
            return value instanceof String ? (String) value : defValue;
        }

        @Override
        public Set<String> getStringSet(String key, Set<String> defValues) {
            Object value = values.get(key);
            if (value instanceof Set) {
                @SuppressWarnings("unchecked")
                Set<String> stored = (Set<String>) value;
                return new HashSet<>(stored);
            }
            return defValues;
        }

        @Override
        public int getInt(String key, int defValue) {
            Object value = values.get(key);
            return value instanceof Integer ? (Integer) value : defValue;
        }

        @Override
        public long getLong(String key, long defValue) {
            Object value = values.get(key);
            return value instanceof Long ? (Long) value : defValue;
        }

        @Override
        public float getFloat(String key, float defValue) {
            Object value = values.get(key);
            return value instanceof Float ? (Float) value : defValue;
        }

        @Override
        public boolean getBoolean(String key, boolean defValue) {
            Object value = values.get(key);
            return value instanceof Boolean ? (Boolean) value : defValue;
        }

        @Override
        public boolean contains(String key) {
            return values.containsKey(key);
        }

        @Override
        public SharedPreferences.Editor edit() {
            return new InMemoryEditor(values);
        }

        @Override
        public void registerOnSharedPreferenceChangeListener(OnSharedPreferenceChangeListener listener) {
            // Not needed for unit tests.
        }

        @Override
        public void unregisterOnSharedPreferenceChangeListener(OnSharedPreferenceChangeListener listener) {
            // Not needed for unit tests.
        }
    }

    private static final class InMemoryEditor implements SharedPreferences.Editor {
        private final Map<String, Object> values;
        private final Map<String, Object> pending = new HashMap<>();
        private final Set<String> removals = new HashSet<>();
        private boolean clearRequested = false;

        InMemoryEditor(Map<String, Object> values) {
            this.values = values;
        }

        @Override
        public SharedPreferences.Editor putString(String key, String value) {
            pending.put(key, value);
            return this;
        }

        @Override
        public SharedPreferences.Editor putStringSet(String key, Set<String> values) {
            pending.put(key, values == null ? null : new HashSet<>(values));
            return this;
        }

        @Override
        public SharedPreferences.Editor putInt(String key, int value) {
            pending.put(key, value);
            return this;
        }

        @Override
        public SharedPreferences.Editor putLong(String key, long value) {
            pending.put(key, value);
            return this;
        }

        @Override
        public SharedPreferences.Editor putFloat(String key, float value) {
            pending.put(key, value);
            return this;
        }

        @Override
        public SharedPreferences.Editor putBoolean(String key, boolean value) {
            pending.put(key, value);
            return this;
        }

        @Override
        public SharedPreferences.Editor remove(String key) {
            removals.add(key);
            return this;
        }

        @Override
        public SharedPreferences.Editor clear() {
            clearRequested = true;
            return this;
        }

        @Override
        public boolean commit() {
            apply();
            return true;
        }

        @Override
        public void apply() {
            if (clearRequested) {
                values.clear();
            }
            for (String key : removals) {
                values.remove(key);
            }
            for (Map.Entry<String, Object> entry : pending.entrySet()) {
                if (entry.getValue() == null) {
                    values.remove(entry.getKey());
                } else {
                    values.put(entry.getKey(), entry.getValue());
                }
            }
        }
    }
}
