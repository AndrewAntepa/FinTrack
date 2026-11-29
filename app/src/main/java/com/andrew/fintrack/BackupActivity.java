package com.andrew.fintrack;

import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;

import com.google.android.material.appbar.MaterialToolbar;

import java.io.InputStream;
import java.io.OutputStream;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

public class BackupActivity extends AppCompatActivity {
    private DB db;
    private String pendingImportJsonString = null;

    private ActivityResultLauncher<Intent> exportJsonLauncher;
    private ActivityResultLauncher<Intent> exportCsvLauncher;
    private ActivityResultLauncher<Intent> importJsonLauncher;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_backup);

        db = new DB(this);

        MaterialToolbar toolbar = findViewById(R.id.toolbar);
        toolbar.setNavigationOnClickListener(v -> finish());

        setupLaunchers();

        findViewById(R.id.btnExportJson).setOnClickListener(v -> startExportJson());
        findViewById(R.id.btnExportCsv).setOnClickListener(v -> startExportCsv());
        findViewById(R.id.btnImportJson).setOnClickListener(v -> startImportJson());
    }

    private void setupLaunchers() {
        exportJsonLauncher = registerForActivityResult(
                new ActivityResultContracts.StartActivityForResult(),
                result -> {
                    if (result.getResultCode() == RESULT_OK && result.getData() != null) {
                        Uri uri = result.getData().getData();
                        if (uri != null) {
                            writeExportJsonToUri(uri);
                        }
                    }
                }
        );

        exportCsvLauncher = registerForActivityResult(
                new ActivityResultContracts.StartActivityForResult(),
                result -> {
                    if (result.getResultCode() == RESULT_OK && result.getData() != null) {
                        Uri uri = result.getData().getData();
                        if (uri != null) {
                            writeExportCsvToUri(uri);
                        }
                    }
                }
        );

        importJsonLauncher = registerForActivityResult(
                new ActivityResultContracts.StartActivityForResult(),
                result -> {
                    if (result.getResultCode() == RESULT_OK && result.getData() != null) {
                        Uri uri = result.getData().getData();
                        if (uri != null) {
                            readImportJsonFromUri(uri);
                        }
                    }
                }
        );
    }

    private void startExportJson() {
        Intent intent = new Intent(Intent.ACTION_CREATE_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("application/json");
        String timeStamp = new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.getDefault()).format(new Date());
        intent.putExtra(Intent.EXTRA_TITLE, "fintrack_backup_" + timeStamp + ".json");
        exportJsonLauncher.launch(intent);
    }

    private void startExportCsv() {
        Intent intent = new Intent(Intent.ACTION_CREATE_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("text/csv");
        String timeStamp = new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.getDefault()).format(new Date());
        intent.putExtra(Intent.EXTRA_TITLE, "fintrack_transactions_" + timeStamp + ".csv");
        exportCsvLauncher.launch(intent);
    }

    private void startImportJson() {
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("application/json");
        importJsonLauncher.launch(intent);
    }

    private void writeExportJsonToUri(Uri uri) {
        try {
            String json = BackupManager.createJsonBackup(this, db);
            OutputStream os = getContentResolver().openOutputStream(uri);
            if (os != null) {
                os.write(json.getBytes("UTF-8"));
                os.close();
                Toast.makeText(this, "Резервная копия успешно сохранена!", Toast.LENGTH_LONG).show();
            }
        } catch (Exception e) {
            Toast.makeText(this, "Ошибка экспорта: " + e.getMessage(), Toast.LENGTH_LONG).show();
        }
    }

    private void writeExportCsvToUri(Uri uri) {
        try {
            String csv = BackupManager.createTransactionsCsv(db);
            OutputStream os = getContentResolver().openOutputStream(uri);
            if (os != null) {
                os.write(csv.getBytes("UTF-8"));
                os.close();
                Toast.makeText(this, "Экспорт в CSV успешно завершён!", Toast.LENGTH_LONG).show();
            }
        } catch (Exception e) {
            Toast.makeText(this, "Ошибка экспорта CSV: " + e.getMessage(), Toast.LENGTH_LONG).show();
        }
    }

    private void readImportJsonFromUri(Uri uri) {
        try {
            InputStream is = getContentResolver().openInputStream(uri);
            if (is != null) {
                byte[] bytes = new byte[is.available()];
                int read = is.read(bytes);
                is.close();

                pendingImportJsonString = new String(bytes, 0, read, "UTF-8");
                showRestoreConfirmationDialog();
            }
        } catch (Exception e) {
            Toast.makeText(this, "Ошибка чтения файла: " + e.getMessage(), Toast.LENGTH_LONG).show();
        }
    }

    private void showRestoreConfirmationDialog() {
        if (pendingImportJsonString == null) return;

        new AlertDialog.Builder(this)
                .setTitle("Восстановление из резервной копии")
                .setMessage("Как вы хотите восстановить данные из выбранного файла резервной копии?\n\n" +
                        "• Заменить существующие — заменяет все текущие счета и операции данными из файла.\n" +
                        "• Объединить — добавляет записи из файла к текущим данным.")
                .setPositiveButton("Заменить всё", (dialog, which) -> executeRestore(true))
                .setNeutralButton("Объединить", (dialog, which) -> executeRestore(false))
                .setNegativeButton("Отмена", null)
                .show();
    }

    private void executeRestore(boolean replaceExisting) {
        if (pendingImportJsonString == null) return;

        try {
            BackupManager.restoreJsonBackup(this, db, pendingImportJsonString, replaceExisting);
            pendingImportJsonString = null;
            Toast.makeText(this, "Данные успешно восстановлены!", Toast.LENGTH_LONG).show();
        } catch (Exception e) {
            Toast.makeText(this, "Ошибка восстановления: " + e.getMessage(), Toast.LENGTH_LONG).show();
        }
    }
}
