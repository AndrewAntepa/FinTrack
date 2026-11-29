package com.andrew.fintrack.pc.config;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.annotations.SerializedName;

import java.io.IOException;
import java.io.Reader;
import java.io.UncheckedIOException;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.Locale;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Persistent PC client configuration stored in {@code ~/.fintrack/config.json}.
 */
public final class AppConfig {
    private static final Logger LOG = Logger.getLogger(AppConfig.class.getName());
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    public static final String DEFAULT_BASE_URL = "http://127.0.0.1:18080/api/v1/";
    public static final Path DEFAULT_FILE =
            Paths.get(System.getProperty("user.home"), ".fintrack", "config.json");

    @SerializedName("base_url")
    private String baseUrl = DEFAULT_BASE_URL;

    @SerializedName("token")
    private String token;

    @SerializedName("device_id")
    private String deviceId;

    @SerializedName("user_id")
    private String userId;

    @SerializedName("device_name")
    private String deviceName;

    private transient Path file = DEFAULT_FILE;

    public static AppConfig load() {
        return load(DEFAULT_FILE);
    }

    public static AppConfig load(Path file) {
        AppConfig config = new AppConfig();
        config.file = file;
        if (file == null || !Files.isRegularFile(file)) {
            return config;
        }
        try (Reader reader = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
            AppConfig loaded = GSON.fromJson(reader, AppConfig.class);
            if (loaded != null) {
                config.baseUrl = normalizeBaseUrl(loaded.baseUrl);
                config.token = loaded.token;
                config.deviceId = loaded.deviceId;
                config.userId = loaded.userId;
                config.deviceName = loaded.deviceName;
            }
        } catch (Exception e) {
            LOG.log(Level.WARNING, "Failed to read config " + file, e);
        }
        return config;
    }

    public synchronized void save() {
        save(file);
    }

    public synchronized void save(Path target) {
        Path destination = target != null ? target : DEFAULT_FILE;
        try {
            Path parent = destination.toAbsolutePath().getParent();
            if (parent != null) {
                Files.createDirectories(parent);
            }
            try (Writer writer = Files.newBufferedWriter(destination, StandardCharsets.UTF_8)) {
                GSON.toJson(this, writer);
            }
            restrictPermissions(destination);
            this.file = destination;
        } catch (IOException e) {
            throw new UncheckedIOException("Не удалось сохранить конфигурацию", e);
        }
    }

    public Path getFile() {
        return file;
    }

    public String getBaseUrl() {
        return normalizeBaseUrl(baseUrl);
    }

    public void setBaseUrl(String baseUrl) {
        this.baseUrl = normalizeBaseUrl(baseUrl);
    }

    public String getToken() {
        return token;
    }

    public void setToken(String token) {
        this.token = token;
    }

    public String getDeviceId() {
        return deviceId;
    }

    public void setDeviceId(String deviceId) {
        this.deviceId = deviceId;
    }

    public String getUserId() {
        return userId;
    }

    public void setUserId(String userId) {
        this.userId = userId;
    }

    public String getDeviceName() {
        return deviceName;
    }

    public void setDeviceName(String deviceName) {
        this.deviceName = deviceName;
    }

    public static String normalizeBaseUrl(String value) {
        String normalized = value == null ? "" : value.trim();
        if (normalized.isEmpty()) {
            return DEFAULT_BASE_URL;
        }
        while (normalized.endsWith("/")) {
            normalized = normalized.substring(0, normalized.length() - 1);
        }
        String lower = normalized.toLowerCase(Locale.ROOT);
        if (lower.endsWith("/api/v1")) {
            normalized = normalized.substring(0, normalized.length() - "/api/v1".length()) + "/api/v1";
        } else {
            normalized += "/api/v1";
        }
        return normalized + "/";
    }

    private static void restrictPermissions(Path path) {
        try {
            Files.setPosixFilePermissions(path, PosixFilePermissions.fromString("rw-------"));
        } catch (UnsupportedOperationException | IOException ignored) {
            // Windows and non-POSIX filesystems: permissions are managed by the OS.
        }
    }
}
