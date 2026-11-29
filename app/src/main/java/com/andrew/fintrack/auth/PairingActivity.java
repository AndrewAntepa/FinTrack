package com.andrew.fintrack.auth;

import android.content.Intent;
import android.os.Build;
import android.os.Bundle;
import android.text.InputFilter;
import android.text.Spanned;
import android.view.View;
import android.view.inputmethod.InputMethodManager;
import android.widget.TextView;

import androidx.annotation.NonNull;

import com.andrew.fintrack.R;
import com.andrew.fintrack.network.ApiClient;
import com.andrew.fintrack.network.ApiService;
import com.andrew.fintrack.network.dto.PairRequest;
import com.andrew.fintrack.network.dto.PairResponse;
import com.andrew.fintrack.v4.BaseActivity;
import com.andrew.fintrack.v4.MainActivityV4;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.progressindicator.CircularProgressIndicator;
import com.google.android.material.textfield.TextInputEditText;

import java.util.Locale;

import retrofit2.Call;
import retrofit2.Callback;
import retrofit2.Response;

public class PairingActivity extends BaseActivity {
    static final int CODE_LENGTH = 8;
    static final String ALLOWED_CODE_CHARS = "ABCDEFGHJKMNPQRSTUVWXYZ23456789";

    private AuthManager authManager;
    private TextInputEditText inputServerUrl;
    private TextInputEditText inputCode;
    private TextInputEditText inputDeviceName;
    private MaterialButton btnConnect;
    private CircularProgressIndicator progressPairing;
    private TextView tvPairingError;
    private boolean isPairing = false;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_pairing);

        authManager = AuthManager.getInstance(this);

        inputCode = findViewById(R.id.inputCode);
        inputServerUrl = findViewById(R.id.inputServerUrl);
        inputDeviceName = findViewById(R.id.inputDeviceName);
        btnConnect = findViewById(R.id.btnConnect);
        progressPairing = findViewById(R.id.progressPairing);
        tvPairingError = findViewById(R.id.tvPairingError);

        inputCode.setFilters(new InputFilter[]{codeFilter()});
        inputDeviceName.setText(defaultDeviceName());
        inputServerUrl.setText(ApiClient.resolveBaseUrl(this));

        btnConnect.setOnClickListener(v -> attemptPair());
    }

    static String normalizeCode(String value) {
        if (value == null) {
            return "";
        }
        return value.trim().toUpperCase(Locale.US);
    }

    static boolean isValidCode(String value) {
        String code = normalizeCode(value);
        if (code.length() != CODE_LENGTH) {
            return false;
        }
        for (int i = 0; i < code.length(); i++) {
            if (ALLOWED_CODE_CHARS.indexOf(code.charAt(i)) < 0) {
                return false;
            }
        }
        return true;
    }

    private static String defaultDeviceName() {
        String model = Build.MODEL == null ? "" : Build.MODEL.trim();
        return model.isEmpty() ? "Android" : model;
    }

    private static InputFilter codeFilter() {
        return new InputFilter() {
            @Override
            public CharSequence filter(@NonNull CharSequence source, int start, int end,
                                       @NonNull Spanned dest, int dstart, int dend) {
                int keep = CODE_LENGTH - (dest.length() - (dend - dstart));
                if (keep <= 0) {
                    return "";
                }
                StringBuilder result = new StringBuilder(keep);
                for (int i = start; i < end && result.length() < keep; i++) {
                    char c = Character.toUpperCase(source.charAt(i));
                    if (ALLOWED_CODE_CHARS.indexOf(c) >= 0) {
                        result.append(c);
                    }
                }
                return result;
            }
        };
    }

    private void attemptPair() {
        if (isPairing) {
            return;
        }

        String code = normalizeCode(textOf(inputCode));
        String deviceName = textOf(inputDeviceName).trim();
        String serverUrl = ApiClient.normalizeBaseUrl(textOf(inputServerUrl));

        if (serverUrl == null) {
            showError("Неверный адрес сервера: нужен http:// или https:// и /api/v1/");
            return;
        }
        if (!serverUrl.equals(ApiClient.resolveBaseUrl(this))) {
            ApiClient.saveBaseUrl(this, serverUrl);
        }
        if (!isValidCode(code)) {
            showError("Код должен содержать 8 символов (A-Z, 2-9, без 0/O/1/I/L)");
            return;
        }
        if (deviceName.isEmpty()) {
            showError("Введите имя устройства");
            return;
        }

        hideKeyboard();
        showError(null);
        setLoading(true);

        ApiService service = ApiClient.getService(this);
        service.pair(new PairRequest(code, deviceName, "android"))
                .enqueue(new Callback<PairResponse>() {
                    @Override
                    public void onResponse(@NonNull Call<PairResponse> call,
                                           @NonNull Response<PairResponse> response) {
                        setLoading(false);
                        if (response.isSuccessful() && response.body() != null
                                && response.body().getToken() != null
                                && !response.body().getToken().isEmpty()) {
                            PairResponse body = response.body();
                            authManager.saveToken(body.getToken());
                            authManager.saveDeviceInfo(
                                    body.getDeviceId(),
                                    body.getUserId(),
                                    deviceName,
                                    "android"
                            );
                            openMain();
                            return;
                        }

                        if (response.code() == 401) {
                            authManager.clearToken();
                        }
                        showError(ApiClient.errorMessage(response,
                                "Не удалось подключить устройство"));
                    }

                    @Override
                    public void onFailure(@NonNull Call<PairResponse> call,
                                          @NonNull Throwable t) {
                        setLoading(false);
                        showError("Нет соединения с сервером");
                    }
                });
    }

    private void setLoading(boolean loading) {
        isPairing = loading;
        btnConnect.setEnabled(!loading);
        progressPairing.setVisibility(loading ? View.VISIBLE : View.GONE);
        inputServerUrl.setEnabled(!loading);
        inputCode.setEnabled(!loading);
        inputDeviceName.setEnabled(!loading);
    }

    private void showError(String message) {
        if (message == null || message.isEmpty()) {
            tvPairingError.setText("");
            tvPairingError.setVisibility(View.GONE);
            return;
        }
        tvPairingError.setText(message);
        tvPairingError.setVisibility(View.VISIBLE);
    }

    private void hideKeyboard() {
        View focus = getCurrentFocus();
        if (focus == null) {
            return;
        }
        InputMethodManager manager = (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
        if (manager != null) {
            manager.hideSoftInputFromWindow(focus.getWindowToken(), 0);
        }
    }

    private void openMain() {
        Intent intent = new Intent(this, MainActivityV4.class);
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
        startActivity(intent);
        finish();
    }

    private static String textOf(TextInputEditText input) {
        return input.getText() == null ? "" : input.getText().toString();
    }
}
