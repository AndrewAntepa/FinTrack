package com.andrew.fintrack;

import android.os.Bundle;
import android.view.View;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import androidx.biometric.BiometricPrompt;
import androidx.core.content.ContextCompat;

import java.util.concurrent.Executor;

public class LockScreenActivity extends AppCompatActivity {
    private final StringBuilder enteredPin = new StringBuilder();

    private TextView tvLockError;
    private View dot1, dot2, dot3, dot4;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_lock_screen);

        tvLockError = findViewById(R.id.tvLockError);
        dot1 = findViewById(R.id.dot1);
        dot2 = findViewById(R.id.dot2);
        dot3 = findViewById(R.id.dot3);
        dot4 = findViewById(R.id.dot4);

        setupKeypad();

        if (SecurityManager.isBiometricEnabled(this) && SecurityManager.isBiometricHardwareAvailable(this)) {
            promptBiometricAuth();
        }
    }

    private void setupKeypad() {
        int[] numKeyIds = {
                R.id.btnKey0, R.id.btnKey1, R.id.btnKey2, R.id.btnKey3, R.id.btnKey4,
                R.id.btnKey5, R.id.btnKey6, R.id.btnKey7, R.id.btnKey8, R.id.btnKey9
        };

        for (int id : numKeyIds) {
            findViewById(id).setOnClickListener(v -> {
                String digit = ((TextView) v).getText().toString();
                appendDigit(digit);
            });
        }

        findViewById(R.id.btnKeyDelete).setOnClickListener(v -> removeDigit());

        View btnBio = findViewById(R.id.btnKeyBio);
        if (SecurityManager.isBiometricEnabled(this) && SecurityManager.isBiometricHardwareAvailable(this)) {
            btnBio.setVisibility(View.VISIBLE);
            btnBio.setOnClickListener(v -> promptBiometricAuth());
        } else {
            btnBio.setVisibility(View.INVISIBLE);
        }
    }

    private void appendDigit(String digit) {
        if (enteredPin.length() < 4) {
            enteredPin.append(digit);
            updateDots();
            tvLockError.setVisibility(View.INVISIBLE);

            if (enteredPin.length() == 4) {
                verifyEnteredPin();
            }
        }
    }

    private void removeDigit() {
        if (enteredPin.length() > 0) {
            enteredPin.deleteCharAt(enteredPin.length() - 1);
            updateDots();
            tvLockError.setVisibility(View.INVISIBLE);
        }
    }

    private void updateDots() {
        int len = enteredPin.length();
        dot1.setAlpha(len >= 1 ? 1.0f : 0.3f);
        dot2.setAlpha(len >= 2 ? 1.0f : 0.3f);
        dot3.setAlpha(len >= 3 ? 1.0f : 0.3f);
        dot4.setAlpha(len >= 4 ? 1.0f : 0.3f);
    }

    private void verifyEnteredPin() {
        if (SecurityManager.verifyPin(this, enteredPin.toString())) {
            unlockSuccess();
        } else {
            tvLockError.setText("Неверный PIN-код");
            tvLockError.setVisibility(View.VISIBLE);
            enteredPin.setLength(0);
            updateDots();
        }
    }

    private void promptBiometricAuth() {
        Executor executor = ContextCompat.getMainExecutor(this);
        BiometricPrompt biometricPrompt = new BiometricPrompt(this, executor,
                new BiometricPrompt.AuthenticationCallback() {
                    @Override
                    public void onAuthenticationError(int errorCode, @NonNull CharSequence errString) {
                        super.onAuthenticationError(errorCode, errString);
                    }

                    @Override
                    public void onAuthenticationSucceeded(@NonNull BiometricPrompt.AuthenticationResult result) {
                        super.onAuthenticationSucceeded(result);
                        unlockSuccess();
                    }

                    @Override
                    public void onAuthenticationFailed() {
                        super.onAuthenticationFailed();
                        tvLockError.setText("Биометрическая аутентификация не распознана");
                        tvLockError.setVisibility(View.VISIBLE);
                    }
                });

        BiometricPrompt.PromptInfo promptInfo = new BiometricPrompt.PromptInfo.Builder()
                .setTitle("Вход в FinTrack")
                .setSubtitle("Подтвердите личность для входа")
                .setNegativeButtonText("Использовать PIN-код")
                .build();

        biometricPrompt.authenticate(promptInfo);
    }

    private void unlockSuccess() {
        SecurityManager.setSessionUnlocked(true);
        setResult(RESULT_OK);
        finish();
    }

    @Override
    public void onBackPressed() {
        // Prevent back press from bypassing lock screen
        finishAffinity();
    }
}
