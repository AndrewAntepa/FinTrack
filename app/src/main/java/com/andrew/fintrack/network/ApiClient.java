package com.andrew.fintrack.network;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.ApplicationInfo;

import com.andrew.fintrack.network.dto.ErrorResponse;
import com.google.gson.Gson;

import java.net.URI;
import java.util.concurrent.TimeUnit;

import okhttp3.OkHttpClient;
import okhttp3.logging.HttpLoggingInterceptor;
import retrofit2.Response;
import retrofit2.Retrofit;
import retrofit2.converter.gson.GsonConverterFactory;

/**
 * Singleton Retrofit client. Base URL is read from SharedPreferences
 * ("api_base_url"), defaulting to the local FinTrack server.
 */
public final class ApiClient {
    public static final String DEFAULT_BASE_URL = "https://fintrack-server.tailnet-demo.ts.net/api/v1/";
    public static final String PREFS_NAME = "fintrack_network_prefs";
    public static final String KEY_BASE_URL = "api_base_url";

    private static final long TIMEOUT_SECONDS = 30;
    private static final long AI_TIMEOUT_SECONDS = 360;
    private static final Gson GSON = new Gson();

    private static volatile ApiService service;
    private static volatile ApiService aiService;

    private ApiClient() {
    }

    public static ApiService getService(Context context) {
        ApiService local = service;
        if (local == null) {
            synchronized (ApiClient.class) {
                local = service;
                if (local == null) {
                    local = buildService(context.getApplicationContext(), TIMEOUT_SECONDS, 0);
                    service = local;
                }
            }
        }
        return local;
    }

    /**
     * Dedicated API for long-running AI analysis. Uses the same auth and base
     * URL, but 360-second read/call timeouts instead of the regular 30 seconds.
     * The server analysis timeout is 300s, so the client always waits for the
     * response or the server fallback.
     */
    public static ApiService getAiService(Context context) {
        ApiService local = aiService;
        if (local == null) {
            synchronized (ApiClient.class) {
                local = aiService;
                if (local == null) {
                    local = buildService(context.getApplicationContext(),
                            AI_TIMEOUT_SECONDS, AI_TIMEOUT_SECONDS);
                    aiService = local;
                }
            }
        }
        return local;
    }

    /** Test/debug hook to rebuild the client after changing the base URL. */
    public static void reset() {
        synchronized (ApiClient.class) {
            service = null;
            aiService = null;
        }
    }

    public static String resolveBaseUrl(Context context) {
        SharedPreferences prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        String value = prefs.getString(KEY_BASE_URL, DEFAULT_BASE_URL);
        String normalized = normalizeBaseUrl(value);
        return normalized != null ? normalized : DEFAULT_BASE_URL;
    }

    /**
     * Normalizes a user-entered server URL to http(s)://host[:port]/api/v1/.
     * Returns null when the value is not a valid http/https URL.
     */
    public static String normalizeBaseUrl(String input) {
        if (input == null) {
            return null;
        }
        String value = input.trim();
        if (value.isEmpty()) {
            return null;
        }
        if (!value.regionMatches(true, 0, "http://", 0, "http://".length())
                && !value.regionMatches(true, 0, "https://", 0, "https://".length())) {
            return null;
        }
        while (value.endsWith("/")) {
            value = value.substring(0, value.length() - 1);
        }
        if (!value.endsWith("/api/v1")) {
            value = value + "/api/v1";
        }
        value = value + "/";
        try {
            URI uri = URI.create(value);
            if (uri.getHost() == null || uri.getHost().trim().isEmpty()) {
                return null;
            }
        } catch (Exception ignored) {
            return null;
        }
        return value;
    }

    public static boolean isValidBaseUrl(String input) {
        return normalizeBaseUrl(input) != null;
    }

    /** Saves a validated base URL and forces Retrofit to rebuild. */
    public static void saveBaseUrl(Context context, String input) {
        String normalized = normalizeBaseUrl(input);
        if (normalized == null) {
            throw new IllegalArgumentException("Invalid server URL");
        }
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putString(KEY_BASE_URL, normalized)
                .apply();
        reset();
    }

    public static String errorMessage(Response<?> response, String fallback) {
        if (response == null || response.errorBody() == null) {
            return fallback;
        }
        try {
            String body = response.errorBody().string();
            ErrorResponse error = GSON.fromJson(body, ErrorResponse.class);
            if (error != null) {
                if (error.getMessage() != null && !error.getMessage().isEmpty()) {
                    return error.getMessage();
                }
                if (error.getError() != null && !error.getError().isEmpty()) {
                    return error.getError();
                }
            }
        } catch (Exception ignored) {
            // Fall back to the caller-provided message.
        }
        return fallback;
    }

    private static ApiService buildService(Context context, long readTimeoutSeconds,
                                           long callTimeoutSeconds) {
        OkHttpClient.Builder clientBuilder = new OkHttpClient.Builder()
                .connectTimeout(TIMEOUT_SECONDS, TimeUnit.SECONDS)
                .readTimeout(readTimeoutSeconds, TimeUnit.SECONDS)
                .writeTimeout(TIMEOUT_SECONDS, TimeUnit.SECONDS)
                .addInterceptor(new AuthInterceptor(context));

        if (callTimeoutSeconds > 0) {
            clientBuilder.callTimeout(callTimeoutSeconds, TimeUnit.SECONDS);
        }

        if (isDebuggable(context)) {
            HttpLoggingInterceptor logging = new HttpLoggingInterceptor();
            // BASIC logs only method/URL/status: no headers/body, so tokens and
            // pairing codes never reach logcat.
            logging.setLevel(HttpLoggingInterceptor.Level.BASIC);
            clientBuilder.addInterceptor(logging);
        }

        Retrofit retrofit = new Retrofit.Builder()
                .baseUrl(resolveBaseUrl(context))
                .client(clientBuilder.build())
                .addConverterFactory(GsonConverterFactory.create())
                .build();
        return retrofit.create(ApiService.class);
    }

    private static boolean isDebuggable(Context context) {
        return (context.getApplicationInfo().flags & ApplicationInfo.FLAG_DEBUGGABLE) != 0;
    }
}
