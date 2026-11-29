package com.andrew.fintrack.pc.auth;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import com.andrew.fintrack.pc.config.AppConfig;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.nio.file.Path;

public class AuthManagerTest {
    @Rule
    public TemporaryFolder temporaryFolder = new TemporaryFolder();

    private AppConfig config() {
        Path file = temporaryFolder.getRoot().toPath().resolve("config.json");
        return AppConfig.load(file);
    }

    @Test
    public void isPairedReflectsTokenLifecycle() {
        AppConfig config = config();
        AuthManager auth = new AuthManager(config);
        assertFalse(auth.isPaired());

        auth.saveSession("token", "device-1", "user-1", "PC");
        assertTrue(auth.isPaired());
        assertEquals("token", auth.getToken());
        assertEquals("device-1", auth.getDeviceId());
        assertEquals("user-1", auth.getUserId());
        assertEquals("PC", auth.getDeviceName());

        auth.clearSession();
        assertFalse(auth.isPaired());
        assertNull(auth.getToken());
        assertNull(auth.getDeviceId());

        AppConfig reloaded = AppConfig.load(config.getFile());
        assertFalse(new AuthManager(reloaded).isPaired());
    }
}
