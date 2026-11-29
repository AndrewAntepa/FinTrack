package com.andrew.fintrack;

import android.content.Intent;
import android.os.Bundle;
import android.view.View;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;

import com.andrew.fintrack.auth.AuthManager;
import com.andrew.fintrack.auth.PairingActivity;
import com.andrew.fintrack.network.ApiClient;
import com.andrew.fintrack.network.dto.MeResponse;
import com.google.android.material.appbar.MaterialToolbar;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.progressindicator.CircularProgressIndicator;
import com.google.android.material.textfield.TextInputEditText;
import com.google.android.material.textview.MaterialTextView;

import retrofit2.Call;
import retrofit2.Callback;
import retrofit2.Response;

public class ServerSettingsActivity extends AppCompatActivity {
    private TextInputEditText serverUrlEdit;
    private MaterialTextView tvServerStatus;
    private CircularProgressIndicator progressCheck;
    private MaterialButton btnCheckServer, btnSaveServer, btnUnpairDevice;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_server_settings);

        MaterialToolbar toolbar = findViewById(R.id.toolbar);
        toolbar.setNavigationOnClickListener(v -> finish());

        serverUrlEdit = findViewById(R.id.serverUrlEdit);
        tvServerStatus = findViewById(R.id.tvServerStatus);
        progressCheck = findViewById(R.id.progressCheck);
        btnCheckServer = findViewById(R.id.btnCheckServer);
        btnSaveServer = findViewById(R.id.btnSaveServer);
        btnUnpairDevice = findViewById(R.id.btnUnpairDevice);

        serverUrlEdit.setText(ApiClient.resolveBaseUrl(this));

        btnCheckServer.setOnClickListener(v -> checkConnection());
        btnSaveServer.setOnClickListener(v -> saveSettings());
        btnUnpairDevice.setOnClickListener(v -> unpairDevice());
    }

    static String normalizeServerUrl(String input) {
        return ApiClient.normalizeBaseUrl(input);
    }

    static boolean isValidServerUrl(String input) {
        return ApiClient.isValidBaseUrl(input);
    }

    private void checkConnection() {
        String normalized = normalizeServerUrl(textOf(serverUrlEdit));
        if (normalized == null) {
            showStatus("Ошибка: неверный адрес. Нужен http:// или https:// и /api/v1/");
            return;
        }

        saveUrl(normalized);
        setBusy(true);
        showStatus("Проверка соединения…");

        ApiClient.getService(this).me().enqueue(new Callback<MeResponse>() {
            @Override
            public void onResponse(Call<MeResponse> call, Response<MeResponse> response) {
                setBusy(false);
                if (response.isSuccessful() && response.body() != null) {
                    String name = response.body().getDeviceName();
                    showStatus("OK" + (name == null || name.trim().isEmpty() ? "" : " (" + name + ")"));
                    return;
                }
                if (response.code() == 401) {
                    showStatus("Токен невалиден, нужно заново подключить устройство");
                    return;
                }
                showStatus("Ошибка: " + ApiClient.errorMessage(response, "HTTP " + response.code()));
            }

            @Override
            public void onFailure(Call<MeResponse> call, Throwable t) {
                setBusy(false);
                showStatus("Нет соединения с сервером");
            }
        });
    }

    private void saveSettings() {
        String normalized = normalizeServerUrl(textOf(serverUrlEdit));
        if (normalized == null) {
            showStatus("Ошибка: неверный адрес. Нужен http:// или https:// и /api/v1/");
            return;
        }
        saveUrl(normalized);
        showStatus("Сохранено: " + normalized);
        Toast.makeText(this, "Сохранено", Toast.LENGTH_SHORT).show();
    }

    private void saveUrl(String normalized) {
        serverUrlEdit.setText(normalized);
        ApiClient.saveBaseUrl(this, normalized);
    }

    private void unpairDevice() {
        AuthManager auth = AuthManager.getInstance(this);
        setBusy(true);
        ApiClient.getService(this).logout().enqueue(new Callback<Void>() {
            @Override
            public void onResponse(Call<Void> call, Response<Void> response) {
                finishUnpair(auth);
            }

            @Override
            public void onFailure(Call<Void> call, Throwable t) {
                finishUnpair(auth);
            }
        });
    }

    private void finishUnpair(AuthManager auth) {
        auth.clearToken();
        runOnUiThread(() -> {
            setBusy(false);
            Intent intent = new Intent(this, PairingActivity.class);
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
            startActivity(intent);
            finish();
        });
    }

    private void setBusy(boolean busy) {
        progressCheck.setVisibility(busy ? View.VISIBLE : View.GONE);
        btnCheckServer.setEnabled(!busy);
        btnSaveServer.setEnabled(!busy);
        btnUnpairDevice.setEnabled(!busy);
    }

    private void showStatus(String message) {
        tvServerStatus.setText(message);
        tvServerStatus.setVisibility(View.VISIBLE);
    }

    private static String textOf(TextInputEditText input) {
        return input.getText() == null ? "" : input.getText().toString();
    }
}
