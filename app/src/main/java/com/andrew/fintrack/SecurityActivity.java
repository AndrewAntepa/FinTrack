package com.andrew.fintrack;

import android.os.Bundle;
import android.text.InputType;
import android.view.View;
import android.widget.ArrayAdapter;
import android.widget.EditText;
import android.widget.Toast;

import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;

import com.google.android.material.appbar.MaterialToolbar;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.card.MaterialCardView;
import com.google.android.material.materialswitch.MaterialSwitch;
import com.google.android.material.textfield.MaterialAutoCompleteTextView;

public class SecurityActivity extends AppCompatActivity {
    private static final String[] TIMEOUT_TITLES = {
            "Сразу при сворачивании",
            "Через 30 секунд",
            "Через 1 минуту",
            "Через 5 минут",
            "Через 15 минут"
    };

    private static final long[] TIMEOUT_VALUES = {
            SecurityManager.TIMEOUT_IMMEDIATELY,
            SecurityManager.TIMEOUT_30_SEC,
            SecurityManager.TIMEOUT_1_MIN,
            SecurityManager.TIMEOUT_5_MIN,
            SecurityManager.TIMEOUT_15_MIN
    };

    private MaterialSwitch switchAppLock, switchBiometric;
    private MaterialButton btnChangePin;
    private MaterialCardView biometricCard, autoLockCard;
    private MaterialAutoCompleteTextView autoLockSpinner;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_security);

        MaterialToolbar toolbar = findViewById(R.id.toolbar);
        toolbar.setNavigationOnClickListener(v -> finish());

        switchAppLock = findViewById(R.id.switchAppLock);
        switchBiometric = findViewById(R.id.switchBiometric);
        btnChangePin = findViewById(R.id.btnChangePin);

        biometricCard = findViewById(R.id.biometricCard);
        autoLockCard = findViewById(R.id.autoLockCard);
        autoLockSpinner = findViewById(R.id.autoLockSpinner);

        setupUI();
    }

    private void setupUI() {
        boolean isLockOn = SecurityManager.isAppLockEnabled(this);
        switchAppLock.setChecked(isLockOn);

        if (isLockOn) {
            btnChangePin.setVisibility(View.VISIBLE);
            autoLockCard.setVisibility(View.VISIBLE);
            if (SecurityManager.isBiometricHardwareAvailable(this)) {
                biometricCard.setVisibility(View.VISIBLE);
            }
        } else {
            btnChangePin.setVisibility(View.GONE);
            autoLockCard.setVisibility(View.GONE);
            biometricCard.setVisibility(View.GONE);
        }

        switchAppLock.setOnCheckedChangeListener((buttonView, isChecked) -> {
            if (isChecked) {
                if (!SecurityManager.hasPinSet(this)) {
                    promptCreatePin();
                } else {
                    SecurityManager.setAppLockEnabled(this, true);
                    setupUI();
                }
            } else {
                SecurityManager.setAppLockEnabled(this, false);
                setupUI();
            }
        });

        btnChangePin.setOnClickListener(v -> promptCreatePin());

        switchBiometric.setChecked(SecurityManager.isBiometricEnabled(this));
        switchBiometric.setOnCheckedChangeListener((buttonView, isChecked) ->
                SecurityManager.setBiometricEnabled(this, isChecked));

        ArrayAdapter<String> adapter = new ArrayAdapter<>(this, android.R.layout.simple_dropdown_item_1line, TIMEOUT_TITLES);
        autoLockSpinner.setAdapter(adapter);

        long currentTimeout = SecurityManager.getAutoLockTimeoutMillis(this);
        autoLockSpinner.setText(SecurityManager.getAutoLockTimeoutTitle(currentTimeout), false);

        autoLockSpinner.setOnItemClickListener((parent, view, position, id) -> {
            if (position >= 0 && position < TIMEOUT_VALUES.length) {
                SecurityManager.setAutoLockTimeoutMillis(this, TIMEOUT_VALUES[position]);
                Toast.makeText(this, "Таймаут сохранён", Toast.LENGTH_SHORT).show();
            }
        });
    }

    private void promptCreatePin() {
        AlertDialog.Builder builder = new AlertDialog.Builder(this);
        builder.setTitle(SecurityManager.hasPinSet(this) ? "Изменение PIN-кода" : "Создание PIN-кода");

        final EditText input = new EditText(this);
        input.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_VARIATION_PASSWORD);
        input.setHint("Введите 4-значный PIN-код");
        builder.setView(input);

        builder.setPositiveButton("Далее", (dialog, which) -> {
            String pin1 = input.getText().toString().trim();
            if (pin1.length() != 4) {
                Toast.makeText(this, "PIN-код должен состоять ровно из 4 цифр", Toast.LENGTH_SHORT).show();
                switchAppLock.setChecked(false);
                return;
            }
            promptConfirmPin(pin1);
        });

        builder.setNegativeButton("Отмена", (dialog, which) -> {
            if (!SecurityManager.hasPinSet(this)) {
                switchAppLock.setChecked(false);
            }
        });

        builder.setCancelable(false);
        builder.show();
    }

    private void promptConfirmPin(String firstPin) {
        AlertDialog.Builder builder = new AlertDialog.Builder(this);
        builder.setTitle("Подтверждение PIN-кода");

        final EditText input = new EditText(this);
        input.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_VARIATION_PASSWORD);
        input.setHint("Повторите PIN-код");
        builder.setView(input);

        builder.setPositiveButton("Сохранить", (dialog, which) -> {
            String pin2 = input.getText().toString().trim();
            if (firstPin.equals(pin2)) {
                SecurityManager.savePin(this, pin2);
                SecurityManager.setAppLockEnabled(this, true);
                SecurityManager.setSessionUnlocked(true);
                Toast.makeText(this, "PIN-код успешно установлен!", Toast.LENGTH_SHORT).show();
                setupUI();
            } else {
                Toast.makeText(this, "PIN-коды не совпадают. Попробуйте снова.", Toast.LENGTH_SHORT).show();
                switchAppLock.setChecked(SecurityManager.hasPinSet(this));
            }
        });

        builder.setNegativeButton("Отмена", (dialog, which) -> {
            switchAppLock.setChecked(SecurityManager.hasPinSet(this));
        });

        builder.setCancelable(false);
        builder.show();
    }
}
