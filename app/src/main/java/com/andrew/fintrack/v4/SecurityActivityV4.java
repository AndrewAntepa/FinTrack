package com.andrew.fintrack.v4;

import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.ArrayAdapter;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;

import com.andrew.fintrack.R;
import com.andrew.fintrack.SecurityManager;
import com.andrew.fintrack.v4.security.PinValidator;
import com.google.android.material.appbar.MaterialToolbar;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.materialswitch.MaterialSwitch;
import com.google.android.material.textfield.MaterialAutoCompleteTextView;
import com.google.android.material.textfield.TextInputEditText;
import com.google.android.material.textfield.TextInputLayout;

/**
 * Olive "Безопасность" screen. All PIN / biometric / auto-lock state stays in
 * {@link SecurityManager}; this activity only renders and edits it.
 */
public class SecurityActivityV4 extends BaseActivity {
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

    private MaterialSwitch pinSwitch;
    private MaterialSwitch biometricSwitch;
    private MaterialButton changePinButton;
    private TextView biometricSubtitle;
    private TextInputLayout autoLockLayout;
    private MaterialAutoCompleteTextView autoLockInput;

    /** Guards programmatic switch updates from firing the change listeners. */
    private boolean binding;

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        WindowCompat.setDecorFitsSystemWindows(getWindow(), false);
        setContentView(R.layout.activity_security_v4);

        View root = findViewById(R.id.securityRoot);
        MaterialToolbar toolbar = findViewById(R.id.toolbar);
        toolbar.setNavigationOnClickListener(v -> finish());

        pinSwitch = findViewById(R.id.pinSwitch);
        biometricSwitch = findViewById(R.id.biometricSwitch);
        changePinButton = findViewById(R.id.changePinButton);
        biometricSubtitle = findViewById(R.id.biometricSubtitle);
        autoLockLayout = findViewById(R.id.autoLockLayout);
        autoLockInput = findViewById(R.id.autoLockInput);

        setupPinSection();
        setupBiometricSection();
        setupAutoLockSection();
        bindState();

        ViewCompat.setOnApplyWindowInsetsListener(root, (view, insets) -> {
            Insets bars = insets.getInsets(WindowInsetsCompat.Type.systemBars());
            toolbar.setPadding(0, bars.top, 0, 0);
            view.setPadding(0, 0, 0, bars.bottom);
            return insets;
        });
        ViewCompat.requestApplyInsets(root);
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (refreshThemeIfChanged()) {
            return;
        }
        bindState();
    }

    // ---------------------------------------------------------------- state

    private void bindState() {
        boolean lockEnabled = SecurityManager.isAppLockEnabled(this);
        boolean hasPin = SecurityManager.hasPinSet(this);
        boolean biometricSupported = SecurityManager.isBiometricHardwareAvailable(this);

        binding = true;
        pinSwitch.setChecked(lockEnabled);
        biometricSwitch.setChecked(SecurityManager.isBiometricEnabled(this));
        binding = false;

        changePinButton.setVisibility(lockEnabled && hasPin ? View.VISIBLE : View.GONE);

        biometricSwitch.setEnabled(biometricSupported && lockEnabled);
        if (!biometricSupported) {
            biometricSubtitle.setText("Не поддерживается на этом устройстве");
        } else if (!lockEnabled) {
            biometricSubtitle.setText("Сначала включите PIN-код");
        } else {
            biometricSubtitle.setText("Отпечаток или распознавание лица");
        }

        autoLockLayout.setEnabled(lockEnabled);
        autoLockInput.setEnabled(lockEnabled);
        autoLockLayout.setHelperText(lockEnabled
                ? null
                : "Доступно после включения PIN-кода");
        autoLockInput.setText(SecurityManager.getAutoLockTimeoutTitle(
                SecurityManager.getAutoLockTimeoutMillis(this)), false);
    }

    // ------------------------------------------------------------------ pin

    private void setupPinSection() {
        pinSwitch.setOnCheckedChangeListener((button, checked) -> {
            if (binding) {
                return;
            }
            if (checked) {
                if (SecurityManager.hasPinSet(this)) {
                    SecurityManager.setAppLockEnabled(this, true);
                    SecurityManager.setSessionUnlocked(true);
                    bindState();
                } else {
                    showPinSetupDialog();
                }
            } else {
                confirmDisablePin();
            }
        });

        changePinButton.setOnClickListener(v -> showPinChangeDialog());
    }

    private void showPinSetupDialog() {
        View view = LayoutInflater.from(this)
                .inflate(R.layout.dialog_pin_setup, null, false);
        TextInputLayout pinLayout = view.findViewById(R.id.pinSetupLayout);
        TextInputLayout confirmLayout = view.findViewById(R.id.pinSetupConfirmLayout);
        TextInputEditText pinInput = view.findViewById(R.id.pinSetupInput);
        TextInputEditText confirmInput = view.findViewById(R.id.pinSetupConfirmInput);

        AlertDialog dialog = new MaterialAlertDialogBuilder(this)
                .setTitle(SecurityManager.hasPinSet(this)
                        ? "Новый PIN-код"
                        : "Создание PIN-кода")
                .setView(view)
                .setPositiveButton("Сохранить", null)
                .setNegativeButton("Отмена", null)
                .create();

        dialog.setOnShowListener(ignored -> dialog.getButton(AlertDialog.BUTTON_POSITIVE)
                .setOnClickListener(v -> {
                    pinLayout.setError(null);
                    confirmLayout.setError(null);
                    String pin = textOf(pinInput);
                    String confirmation = textOf(confirmInput);

                    PinValidator.Result result = PinValidator.validateSetup(pin, confirmation);
                    if (result.getNewPinError() != null) {
                        pinLayout.setError(result.getNewPinError());
                        return;
                    }
                    if (result.getConfirmationError() != null) {
                        confirmLayout.setError(result.getConfirmationError());
                        return;
                    }

                    SecurityManager.savePin(this, pin);
                    SecurityManager.setAppLockEnabled(this, true);
                    SecurityManager.setSessionUnlocked(true);
                    dialog.dismiss();
                    bindState();
                    Toast.makeText(this, "PIN-код установлен", Toast.LENGTH_SHORT).show();
                }));
        dialog.setOnDismissListener(ignored -> bindState());
        dialog.show();
    }

    private void showPinChangeDialog() {
        View view = LayoutInflater.from(this)
                .inflate(R.layout.dialog_pin_change, null, false);
        TextInputLayout oldLayout = view.findViewById(R.id.pinOldLayout);
        TextInputLayout newLayout = view.findViewById(R.id.pinNewLayout);
        TextInputLayout confirmLayout = view.findViewById(R.id.pinNewConfirmLayout);
        TextInputEditText oldInput = view.findViewById(R.id.pinOldInput);
        TextInputEditText newInput = view.findViewById(R.id.pinNewInput);
        TextInputEditText confirmInput = view.findViewById(R.id.pinNewConfirmInput);

        AlertDialog dialog = new MaterialAlertDialogBuilder(this)
                .setTitle("Изменение PIN-кода")
                .setView(view)
                .setPositiveButton("Сохранить", null)
                .setNegativeButton("Отмена", null)
                .create();

        dialog.setOnShowListener(ignored -> dialog.getButton(AlertDialog.BUTTON_POSITIVE)
                .setOnClickListener(v -> {
                    oldLayout.setError(null);
                    newLayout.setError(null);
                    confirmLayout.setError(null);
                    String oldPin = textOf(oldInput);
                    String newPin = textOf(newInput);
                    String confirmation = textOf(confirmInput);

                    PinValidator.Result result =
                            PinValidator.validateChange(oldPin, newPin, confirmation);
                    if (result.getOldPinError() != null) {
                        oldLayout.setError(result.getOldPinError());
                        return;
                    }
                    if (result.getNewPinError() != null) {
                        newLayout.setError(result.getNewPinError());
                        return;
                    }
                    if (result.getConfirmationError() != null) {
                        confirmLayout.setError(result.getConfirmationError());
                        return;
                    }
                    if (!SecurityManager.verifyPin(this, oldPin)) {
                        oldLayout.setError("Неверный PIN-код");
                        return;
                    }

                    SecurityManager.savePin(this, newPin);
                    dialog.dismiss();
                    Toast.makeText(this, "PIN-код изменён", Toast.LENGTH_SHORT).show();
                }));
        dialog.show();
    }

    private void confirmDisablePin() {
        new MaterialAlertDialogBuilder(this)
                .setTitle("Отключить PIN-код?")
                .setMessage("Приложение перестанет запрашивать PIN при входе. "
                        + "Биометрия и автоблокировка не будут работать, пока PIN "
                        + "не включён снова.")
                .setPositiveButton("Отключить", (dialog, which) -> {
                    SecurityManager.setAppLockEnabled(this, false);
                    bindState();
                })
                .setNegativeButton("Отмена", (dialog, which) -> bindState())
                .setOnCancelListener(dialog -> bindState())
                .show();
    }

    // ------------------------------------------------------------- biometric

    private void setupBiometricSection() {
        biometricSwitch.setOnCheckedChangeListener((button, checked) -> {
            if (binding) {
                return;
            }
            SecurityManager.setBiometricEnabled(this, checked);
        });
    }

    // ------------------------------------------------------------- auto-lock

    private void setupAutoLockSection() {
        ArrayAdapter<String> adapter = new ArrayAdapter<>(this,
                android.R.layout.simple_dropdown_item_1line, TIMEOUT_TITLES);
        autoLockInput.setAdapter(adapter);
        autoLockInput.setText(SecurityManager.getAutoLockTimeoutTitle(
                SecurityManager.getAutoLockTimeoutMillis(this)), false);
        autoLockInput.setOnItemClickListener((parent, view, position, id) -> {
            if (position >= 0 && position < TIMEOUT_VALUES.length) {
                SecurityManager.setAutoLockTimeoutMillis(this, TIMEOUT_VALUES[position]);
                Toast.makeText(this, "Таймаут сохранён", Toast.LENGTH_SHORT).show();
            }
        });
    }

    private static String textOf(TextView view) {
        return view.getText() == null ? "" : view.getText().toString().trim();
    }
}
