package com.andrew.fintrack.v4;

import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.RadioGroup;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;

import com.andrew.fintrack.BackupManager;
import com.andrew.fintrack.DB;
import com.andrew.fintrack.R;
import com.google.android.material.appbar.MaterialToolbar;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/**
 * Olive "Backup" screen. Export/import logic stays in {@link BackupManager};
 * this activity only drives the SAF pickers and confirmation dialogs.
 */
public class BackupActivityV4 extends BaseActivity {
    private DB db;

    private ActivityResultLauncher<Intent> exportJsonLauncher;
    private ActivityResultLauncher<Intent> exportCsvLauncher;
    private ActivityResultLauncher<Intent> importJsonLauncher;

    private String pendingImportJson;

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        WindowCompat.setDecorFitsSystemWindows(getWindow(), false);
        setContentView(R.layout.activity_backup_v4);

        db = new DB(this);

        View root = findViewById(R.id.backupRoot);
        MaterialToolbar toolbar = findViewById(R.id.toolbar);
        toolbar.setNavigationOnClickListener(v -> finish());

        setupLaunchers();

        findViewById(R.id.exportJsonButton).setOnClickListener(v -> startExportJson());
        findViewById(R.id.importJsonButton).setOnClickListener(v -> startImportJson());
        findViewById(R.id.exportCsvButton).setOnClickListener(v -> startExportCsv());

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
        refreshThemeIfChanged();
    }

    // ------------------------------------------------------------ SAF setup

    private void setupLaunchers() {
        exportJsonLauncher = registerForActivityResult(
                new ActivityResultContracts.StartActivityForResult(),
                result -> {
                    if (result.getResultCode() == RESULT_OK && result.getData() != null) {
                        Uri uri = result.getData().getData();
                        if (uri != null) {
                            exportJson(uri);
                        }
                    }
                });

        exportCsvLauncher = registerForActivityResult(
                new ActivityResultContracts.StartActivityForResult(),
                result -> {
                    if (result.getResultCode() == RESULT_OK && result.getData() != null) {
                        Uri uri = result.getData().getData();
                        if (uri != null) {
                            exportCsv(uri);
                        }
                    }
                });

        importJsonLauncher = registerForActivityResult(
                new ActivityResultContracts.StartActivityForResult(),
                result -> {
                    if (result.getResultCode() == RESULT_OK && result.getData() != null) {
                        Uri uri = result.getData().getData();
                        if (uri != null) {
                            readImportJson(uri);
                        }
                    }
                });
    }

    private void startExportJson() {
        Intent intent = new Intent(Intent.ACTION_CREATE_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("application/json");
        intent.putExtra(Intent.EXTRA_TITLE,
                "fintrack_backup_" + timestamp() + ".json");
        exportJsonLauncher.launch(intent);
    }

    private void startExportCsv() {
        Intent intent = new Intent(Intent.ACTION_CREATE_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("text/csv");
        intent.putExtra(Intent.EXTRA_TITLE,
                "fintrack_transactions_" + timestamp() + ".csv");
        exportCsvLauncher.launch(intent);
    }

    private void startImportJson() {
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("application/json");
        importJsonLauncher.launch(intent);
    }

    // -------------------------------------------------------------- export

    private void exportJson(Uri uri) {
        new Thread(() -> {
            try {
                String json = BackupManager.createJsonBackup(this, db);
                writeText(uri, json);
                post(() -> Toast.makeText(this, "Резервная копия сохранена",
                        Toast.LENGTH_LONG).show());
            } catch (Exception error) {
                post(() -> showError("Не удалось создать резервную копию", error));
            }
        }, "backup-export-json").start();
    }

    private void exportCsv(Uri uri) {
        new Thread(() -> {
            try {
                String csv = BackupManager.createTransactionsCsv(db);
                writeText(uri, csv);
                post(() -> Toast.makeText(this, "Операции экспортированы в CSV",
                        Toast.LENGTH_LONG).show());
            } catch (Exception error) {
                post(() -> showError("Не удалось экспортировать операции", error));
            }
        }, "backup-export-csv").start();
    }

    // -------------------------------------------------------------- import

    private void readImportJson(Uri uri) {
        new Thread(() -> {
            try {
                String json = readText(uri);
                post(() -> {
                    pendingImportJson = json;
                    showImportModeDialog();
                });
            } catch (Exception error) {
                post(() -> showError("Не удалось прочитать файл", error));
            }
        }, "backup-read-json").start();
    }

    private void showImportModeDialog() {
        if (pendingImportJson == null) {
            return;
        }
        View view = LayoutInflater.from(this)
                .inflate(R.layout.dialog_import_mode, null, false);
        RadioGroup group = view.findViewById(R.id.importModeGroup);
        group.check(R.id.importModeMerge);

        AlertDialog dialog = new MaterialAlertDialogBuilder(this)
                .setTitle("Восстановление из файла")
                .setView(view)
                .setPositiveButton("Импортировать", (d, which) ->
                        executeRestore(group.getCheckedRadioButtonId() == R.id.importModeReplace))
                .setNegativeButton("Отмена", (d, which) -> pendingImportJson = null)
                .create();
        dialog.setOnCancelListener(d -> pendingImportJson = null);
        dialog.show();
    }

    private void executeRestore(boolean replaceExisting) {
        String json = pendingImportJson;
        pendingImportJson = null;
        if (json == null) {
            return;
        }
        new Thread(() -> {
            try {
                BackupManager.restoreJsonBackup(this, db, json, replaceExisting);
                post(() -> Toast.makeText(this, "Данные успешно восстановлены",
                        Toast.LENGTH_LONG).show());
            } catch (Exception error) {
                post(() -> showError("Не удалось восстановить данные", error));
            }
        }, "backup-restore").start();
    }

    // --------------------------------------------------------------- utils

    private String readText(Uri uri) throws IOException {
        try (InputStream input = getContentResolver().openInputStream(uri);
             ByteArrayOutputStream output = new ByteArrayOutputStream()) {
            if (input == null) {
                throw new IOException("Не удалось открыть выбранный файл");
            }
            byte[] buffer = new byte[8192];
            int read;
            while ((read = input.read(buffer)) != -1) {
                output.write(buffer, 0, read);
            }
            return output.toString("UTF-8");
        }
    }

    private void writeText(Uri uri, String text) throws IOException {
        try (OutputStream output = getContentResolver().openOutputStream(uri)) {
            if (output == null) {
                throw new IOException("Не удалось открыть файл для записи");
            }
            output.write(text.getBytes(StandardCharsets.UTF_8));
            output.flush();
        }
    }

    private void showError(String title, Exception error) {
        String message = error.getMessage();
        if (message == null || message.trim().isEmpty()) {
            message = "Неизвестная ошибка";
        }
        new MaterialAlertDialogBuilder(this)
                .setTitle(title)
                .setMessage(message)
                .setPositiveButton("Понятно", null)
                .show();
    }

    private void post(Runnable action) {
        runOnUiThread(() -> {
            if (!isFinishing() && !isDestroyed()) {
                action.run();
            }
        });
    }

    private static String timestamp() {
        return new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.getDefault())
                .format(new Date());
    }
}
