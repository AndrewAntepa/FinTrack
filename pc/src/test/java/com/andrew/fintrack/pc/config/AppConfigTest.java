package com.andrew.fintrack.pc.config;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.nio.file.Files;
import java.nio.file.Path;

public class AppConfigTest {
    @Rule
    public TemporaryFolder temporaryFolder = new TemporaryFolder();

    @Test
    public void loadReturnsDefaultsWhenFileMissing() {
        Path file = temporaryFolder.getRoot().toPath().resolve(".fintrack/config.json");
        AppConfig config = AppConfig.load(file);
        assertEquals(AppConfig.DEFAULT_BASE_URL, config.getBaseUrl());
        assertNull(config.getToken());
        assertNull(config.getDeviceId());
    }

    @Test
    public void savesAndReloadsSession() {
        Path file = temporaryFolder.getRoot().toPath().resolve(".fintrack/config.json");
        AppConfig config = AppConfig.load(file);
        config.setBaseUrl("http://100.64.0.10:18080/api/v1");
        config.setToken("token-123");
        config.setDeviceId("device-1");
        config.setUserId("user-1");
        config.setDeviceName("Desktop");
        config.save(file);

        assertTrue(Files.isRegularFile(file));

        AppConfig reloaded = AppConfig.load(file);
        assertEquals("http://100.64.0.10:18080/api/v1/", reloaded.getBaseUrl());
        assertEquals("token-123", reloaded.getToken());
        assertEquals("device-1", reloaded.getDeviceId());
        assertEquals("user-1", reloaded.getUserId());
        assertEquals("Desktop", reloaded.getDeviceName());
    }

    @Test
    public void normalizesBaseUrl() {
        assertEquals(AppConfig.DEFAULT_BASE_URL, AppConfig.normalizeBaseUrl(null));
        assertEquals(AppConfig.DEFAULT_BASE_URL, AppConfig.normalizeBaseUrl("  "));
        assertEquals("http://localhost:8080/api/v1/",
                AppConfig.normalizeBaseUrl("http://localhost:8080/api/v1"));
        assertEquals("https://example.test/api/v1/",
                AppConfig.normalizeBaseUrl("https://example.test/"));
        assertEquals("https://example.test/api/v1/",
                AppConfig.normalizeBaseUrl("https://example.test"));
        assertEquals("https://fintrack-server.tailnet-demo.ts.net/api/v1/",
                AppConfig.normalizeBaseUrl("https://fintrack-server.tailnet-demo.ts.net"));
        assertEquals("https://fintrack-server.tailnet-demo.ts.net/api/v1/",
                AppConfig.normalizeBaseUrl("https://fintrack-server.tailnet-demo.ts.net/api/v1/"));
        assertEquals("https://example.test/api/v1/",
                AppConfig.normalizeBaseUrl("https://example.test/API/V1/"));
    }
}
