package com.andrew.fintrack.pc.network;

import com.andrew.fintrack.pc.config.AppConfig;

import java.io.IOException;

import okhttp3.Interceptor;
import okhttp3.Request;
import okhttp3.Response;

/**
 * Adds the opaque bearer token to every request when the device is paired.
 */
public final class AuthInterceptor implements Interceptor {
    private final AppConfig config;

    public AuthInterceptor(AppConfig config) {
        this.config = config;
    }

    @Override
    public Response intercept(Chain chain) throws IOException {
        Request original = chain.request();
        String token = config.getToken();
        if (token == null || token.trim().isEmpty()) {
            return chain.proceed(original);
        }
        Request authenticated = original.newBuilder()
                .header("Authorization", "Bearer " + token)
                .build();
        return chain.proceed(authenticated);
    }
}
