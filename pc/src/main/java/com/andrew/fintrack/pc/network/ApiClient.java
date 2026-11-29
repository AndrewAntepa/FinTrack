package com.andrew.fintrack.pc.network;

import com.andrew.fintrack.pc.config.AppConfig;
import com.google.gson.GsonBuilder;

import java.net.Proxy;
import java.util.concurrent.TimeUnit;
import java.util.logging.Level;
import java.util.logging.Logger;

import okhttp3.ConnectionPool;
import okhttp3.OkHttpClient;
import okhttp3.logging.HttpLoggingInterceptor;
import retrofit2.Retrofit;
import retrofit2.converter.gson.GsonConverterFactory;

/**
 * Retrofit singleton. Rebuilds automatically when the base URL changes.
 */
public final class ApiClient {
    private static final Logger LOG = Logger.getLogger(ApiClient.class.getName());
    private static final Object LOCK = new Object();

    private static Retrofit retrofit;
    private static String cachedBaseUrl;

    private ApiClient() {
    }

    public static ApiService service(AppConfig config) {
        String baseUrl = AppConfig.normalizeBaseUrl(config.getBaseUrl());
        synchronized (LOCK) {
            if (retrofit == null || !baseUrl.equals(cachedBaseUrl)) {
                HttpLoggingInterceptor logging = new HttpLoggingInterceptor();
                logging.setLevel(HttpLoggingInterceptor.Level.BASIC);

                // Tailscale serve in TCP mode does not preserve idle connections:
                // its forwarder closes them, while OkHttp may try to reuse a pooled
                // socket and fail with "unexpected end of stream". Disable keep-alive
                // entirely and force "Connection: close" for every request.
                ConnectionPool noKeepAlivePool = new ConnectionPool(0, 1, TimeUnit.SECONDS);

                OkHttpClient client = new OkHttpClient.Builder()
                        .connectionPool(noKeepAlivePool)
                        .retryOnConnectionFailure(true)
                        .proxy(Proxy.NO_PROXY)
                        .addInterceptor(new AuthInterceptor(config))
                        .addInterceptor(chain -> chain.proceed(
                                chain.request().newBuilder()
                                        .header("Connection", "close")
                                        .build()))
                        .addInterceptor(logging)
                        .connectTimeout(30, TimeUnit.SECONDS)
                        .readTimeout(30, TimeUnit.SECONDS)
                        .writeTimeout(30, TimeUnit.SECONDS)
                        .callTimeout(60, TimeUnit.SECONDS)
                        .build();

                retrofit = new Retrofit.Builder()
                        .baseUrl(baseUrl)
                        .client(client)
                        .addConverterFactory(GsonConverterFactory.create(
                                new GsonBuilder().create()))
                        .build();
                cachedBaseUrl = baseUrl;
                LOG.info("API client initialized for " + baseUrl);
            }
            return retrofit.create(ApiService.class);
        }
    }

    /** Forces a rebuild after the server URL changed. */
    public static void reset() {
        synchronized (LOCK) {
            retrofit = null;
            cachedBaseUrl = null;
        }
    }
}
