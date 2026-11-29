package com.andrew.fintrack.v4;

import android.content.Intent;
import android.database.Cursor;
import android.graphics.drawable.Drawable;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;
import androidx.core.graphics.Insets;
import androidx.core.graphics.drawable.DrawableCompat;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;

import com.andrew.fintrack.DB;
import com.andrew.fintrack.R;
import com.andrew.fintrack.ServerSettingsActivity;
import com.andrew.fintrack.auth.AuthManager;
import com.andrew.fintrack.network.ApiClient;
import com.andrew.fintrack.sync.SyncScheduler;
import com.andrew.fintrack.sync.SyncState;
import com.andrew.fintrack.v4.sync.SyncStatusFormatter;
import com.andrew.fintrack.v4.theme.ThemeManager;
import com.google.android.material.appbar.MaterialToolbar;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;

/**
 * Olive sync status screen: live state, connection details and the pending
 * outbox. All data comes from {@link SyncState}, {@link DB} and AuthManager.
 */
public class SyncStatusActivityV4 extends BaseActivity {
    private DB db;

    private ImageView statusIcon;
    private TextView statusTitle;
    private TextView statusSubtitle;
    private TextView lastSyncValue;
    private TextView lastError;
    private TextView serverValue;
    private TextView deviceValue;
    private TextView outboxCount;
    private TextView outboxEmpty;
    private LinearLayout outboxList;
    private MaterialButton outboxClearButton;

    private final SyncState.Listener syncListener = (status, syncAt, pushCount, pullCount) ->
            runOnUiThread(() -> {
                renderState();
                renderOutbox();
            });

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        WindowCompat.setDecorFitsSystemWindows(getWindow(), false);
        setContentView(R.layout.activity_sync_status_v4);

        db = new DB(this);

        View root = findViewById(R.id.syncStatusRoot);
        MaterialToolbar toolbar = findViewById(R.id.toolbar);
        toolbar.setNavigationOnClickListener(v -> finish());

        statusIcon = findViewById(R.id.syncStatusIcon);
        statusTitle = findViewById(R.id.syncStatusTitle);
        statusSubtitle = findViewById(R.id.syncStatusSubtitle);
        lastSyncValue = findViewById(R.id.syncLastSyncValue);
        lastError = findViewById(R.id.syncLastError);
        serverValue = findViewById(R.id.syncServerValue);
        deviceValue = findViewById(R.id.syncDeviceValue);
        outboxCount = findViewById(R.id.syncOutboxCount);
        outboxEmpty = findViewById(R.id.syncOutboxEmpty);
        outboxList = findViewById(R.id.syncOutboxList);
        outboxClearButton = findViewById(R.id.syncOutboxClearButton);
        MaterialButton syncNowButton = findViewById(R.id.syncNowButton);
        MaterialButton serverSettingsButton = findViewById(R.id.syncServerSettingsButton);

        syncNowButton.setOnClickListener(v -> {
            SyncScheduler.scheduleImmediate(this);
            Toast.makeText(this, "Синхронизация запущена", Toast.LENGTH_SHORT).show();
        });
        serverSettingsButton.setOnClickListener(v ->
                startActivity(new Intent(this, ServerSettingsActivity.class)));
        outboxClearButton.setOnClickListener(v -> confirmClearOutbox());

        ViewCompat.setOnApplyWindowInsetsListener(root, (view, insets) -> {
            Insets bars = insets.getInsets(WindowInsetsCompat.Type.systemBars());
            toolbar.setPadding(0, bars.top, 0, 0);
            view.setPadding(0, 0, 0, bars.bottom);
            return insets;
        });
        ViewCompat.requestApplyInsets(root);

        refreshAll();
    }

    @Override
    protected void onStart() {
        super.onStart();
        SyncState.getInstance().addListener(syncListener);
    }

    @Override
    protected void onStop() {
        SyncState.getInstance().removeListener(syncListener);
        super.onStop();
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (refreshThemeIfChanged()) {
            return;
        }
        refreshAll();
    }

    @Override
    protected void onDestroy() {
        db.close();
        super.onDestroy();
    }

    private void refreshAll() {
        renderState();
        renderConnection();
        renderOutbox();
    }

    // --------------------------------------------------------------- state

    private void renderState() {
        SyncState state = SyncState.getInstance();
        SyncState.Status status = state.getStatus();

        statusTitle.setText(SyncStatusFormatter.statusTitle(status));
        statusSubtitle.setText(SyncStatusFormatter.statusDescription(status));
        lastSyncValue.setText(SyncStatusFormatter.formatTimestamp(resolveLastSyncAt()));

        String error = SyncStatusFormatter.lastErrorText(state.getLastError());
        if (error.isEmpty()) {
            lastError.setVisibility(View.GONE);
        } else {
            lastError.setText(error);
            lastError.setVisibility(View.VISIBLE);
        }

        int iconRes;
        int color;
        switch (status) {
            case SUCCESS:
                iconRes = R.drawable.ic_cloud_done;
                color = ContextCompat.getColor(this, R.color.fin_income);
                break;
            case SYNCING:
                iconRes = R.drawable.ic_sync;
                color = ThemeManager.primary(this);
                break;
            case ERROR:
                iconRes = R.drawable.ic_error;
                color = ContextCompat.getColor(this, R.color.fin_expense);
                break;
            case IDLE:
            case OFFLINE:
            case NOT_PAIRED:
            default:
                iconRes = R.drawable.ic_cloud_off;
                color = ThemeManager.onSurfaceVariant(this);
                break;
        }

        Drawable icon = ContextCompat.getDrawable(this, iconRes);
        if (icon != null) {
            icon = DrawableCompat.wrap(icon).mutate();
            DrawableCompat.setTint(icon, color);
            statusIcon.setImageDrawable(icon);
        }
    }

    /**
     * Live state knows the exact completion time; after a process restart fall
     * back to the timestamp of the last successful pull.
     */
    private long resolveLastSyncAt() {
        SyncState state = SyncState.getInstance();
        if (state.getStatus() == SyncState.Status.SUCCESS && state.getLastSyncAt() > 0) {
            return state.getLastSyncAt();
        }
        long updatedAt = 0L;
        Cursor cursor = db.getSyncState();
        try {
            if (cursor != null && cursor.moveToFirst()) {
                int index = cursor.getColumnIndex("updated_at");
                if (index >= 0) {
                    updatedAt = cursor.getLong(index);
                }
            }
        } finally {
            if (cursor != null) {
                cursor.close();
            }
        }
        if (updatedAt > 0) {
            return updatedAt;
        }
        return state.getLastSyncAt();
    }

    // ---------------------------------------------------------- connection

    private void renderConnection() {
        serverValue.setText(ApiClient.resolveBaseUrl(this));

        AuthManager auth = AuthManager.getInstance(this);
        String deviceName = auth.getDeviceName();
        if (deviceName == null || deviceName.trim().isEmpty()) {
            deviceValue.setText(auth.isPaired() ? "Не указано" : "Устройство не подключено");
        } else {
            deviceValue.setText(auth.isPaired() ? deviceName : deviceName + " · не подключено");
        }
    }

    // -------------------------------------------------------------- outbox

    private void renderOutbox() {
        int count = db.getOutboxCount();
        outboxCount.setText(String.valueOf(count));
        outboxList.removeAllViews();

        if (count == 0) {
            outboxEmpty.setVisibility(View.VISIBLE);
            outboxClearButton.setVisibility(View.GONE);
            return;
        }

        outboxEmpty.setVisibility(View.GONE);
        outboxClearButton.setVisibility(View.VISIBLE);

        LayoutInflater inflater = LayoutInflater.from(this);
        Cursor cursor = db.getPendingOutbox(200);
        try {
            while (cursor != null && cursor.moveToNext()) {
                View item = inflater.inflate(R.layout.item_sync_outbox, outboxList, false);
                TextView title = item.findViewById(R.id.outboxItemTitle);
                TextView time = item.findViewById(R.id.outboxItemTime);
                TextView attempts = item.findViewById(R.id.outboxItemAttempts);
                TextView error = item.findViewById(R.id.outboxItemError);

                String entity = cursor.getString(cursor.getColumnIndexOrThrow("entity"));
                String action = cursor.getString(cursor.getColumnIndexOrThrow("action"));
                long createdAt = cursor.getLong(cursor.getColumnIndexOrThrow("created_at"));
                int retryCount = cursor.getInt(cursor.getColumnIndexOrThrow("retry_count"));
                String lastErrorText = cursor.getString(cursor.getColumnIndexOrThrow("last_error"));

                title.setText(SyncStatusFormatter.outboxTitle(entity, action));
                time.setText(SyncStatusFormatter.formatOutboxCreatedAt(createdAt));
                attempts.setText(SyncStatusFormatter.attemptsLabel(retryCount));

                String errorText = SyncStatusFormatter.lastErrorText(lastErrorText);
                if (errorText.isEmpty()) {
                    error.setVisibility(View.GONE);
                } else {
                    error.setText(errorText);
                    error.setVisibility(View.VISIBLE);
                }
                outboxList.addView(item);
            }
        } finally {
            if (cursor != null) {
                cursor.close();
            }
        }
    }

    private void confirmClearOutbox() {
        new MaterialAlertDialogBuilder(this)
                .setTitle("Очистить очередь?")
                .setMessage("Несинхронизированные изменения будут удалены без отправки на сервер. "
                        + "Действие нельзя отменить.")
                .setPositiveButton("Очистить", (dialog, which) -> {
                    db.clearOutbox();
                    renderOutbox();
                    Toast.makeText(this, "Очередь очищена", Toast.LENGTH_SHORT).show();
                })
                .setNegativeButton("Отмена", null)
                .show();
    }
}
