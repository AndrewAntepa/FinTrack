package com.andrew.fintrack.sync;

import android.content.Context;
import android.database.Cursor;
import android.util.Log;

import androidx.annotation.NonNull;
import androidx.work.Worker;
import androidx.work.WorkerParameters;

import com.andrew.fintrack.DB;
import com.andrew.fintrack.auth.AuthManager;
import com.andrew.fintrack.network.ApiClient;
import com.andrew.fintrack.network.ApiService;
import com.andrew.fintrack.network.dto.SyncChangesDto;
import com.andrew.fintrack.network.dto.SyncCursorDto;
import com.andrew.fintrack.network.dto.SyncOperationDto;
import com.andrew.fintrack.network.dto.SyncOperationResultDto;
import com.andrew.fintrack.network.dto.SyncPullResponse;
import com.andrew.fintrack.network.dto.SyncPushRequest;
import com.andrew.fintrack.network.dto.SyncPushResponse;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.IOException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import retrofit2.Response;

public class SyncWorker extends Worker {
    private static final String TAG = "SyncWorker";
    private static final String ZERO_UUID = "00000000-0000-0000-0000-000000000000";
    private static final int OUTBOX_BATCH = 50;
    private static final int PULL_PAGE_SIZE = 500;
    private static final int MAX_PULL_PAGES = 10;

    public SyncWorker(@NonNull Context context, @NonNull WorkerParameters params) {
        super(context, params);
    }

    @NonNull
    @Override
    public Result doWork() {
        Context context = getApplicationContext();
        Log.d(TAG, "doWork start");
        SyncState.getInstance().setSyncing();
        AuthManager auth = AuthManager.getInstance(context);
        if (!auth.isPaired()) {
            Log.d(TAG, "not paired, skip");
            SyncState.getInstance().setNotPaired();
            return Result.success();
        }

        DB db = new DB(context);
        try {
            Log.d(TAG, "running sync");
            SyncResult result = performSync(context, db, ApiClient.getService(context), true);
            Log.d(TAG, "sync result push=" + result.getLastPushCount()
                    + " pull=" + result.getLastPullCount()
                    + " error=" + result.getLastError()
                    + " retry=" + result.isRetry()
                    + " unauthorized=" + result.isUnauthorized());
            if (result.isUnauthorized()) {
                SyncState.getInstance().setNotPaired();
                auth.clearToken();
                return Result.failure();
            }
            if (result.isRetry()) {
                String error = result.getLastError();
                if (error != null && error.contains("Нет соединения")) {
                    SyncState.getInstance().setOffline();
                } else {
                    SyncState.getInstance().setError(
                            error == null || error.trim().isEmpty() ? "Ошибка синхронизации" : error);
                }
                return Result.retry();
            }
            String error = result.getLastError();
            if (error != null && !error.trim().isEmpty()) {
                SyncState.getInstance().setError(error);
            } else {
                SyncState.getInstance().setSuccess(
                        result.getLastPushCount(), result.getLastPullCount());
            }
            return Result.success();
        } catch (Exception e) {
            Log.e(TAG, "doWork failed", e);
            SyncState.getInstance().setError(e.getMessage());
            return Result.retry();
        } finally {
            db.close();
        }
    }

    /**
     * Synchronous implementation shared with unit tests. The caller owns the DB.
     */
    static SyncResult performSync(Context context, DB db, ApiService api, boolean paired) {
        SyncResult result = new SyncResult();
        if (!paired) {
            return result;
        }

        SyncRepository repository = new SyncRepository(context, db, "", false);
        int pushed = 0;
        int pulled = 0;

        try {
            PendingPush pending = buildPush(db);
            Log.d(TAG, "pending outbox=" + pending.operations.size());
            if (!pending.operations.isEmpty()) {
                Response<SyncPushResponse> response = api.syncPush(new SyncPushRequest(pending.operations)).execute();
                Log.d(TAG, "push HTTP " + response.code());
                if (response.code() == 401) {
                    result.setUnauthorized(true);
                    result.setLastError("unauthorized");
                    return result;
                }
                if (!response.isSuccessful() || response.body() == null) {
                    result.setRetry(true);
                    result.setLastError("Ошибка синхронизации: HTTP " + response.code());
                    return result;
                }

                for (SyncOperationResultDto item : response.body().getResults()) {
                    PendingOperation operation = pending.byOperationId.get(item.getOperationId());
                    if (operation == null) {
                        continue;
                    }
                    String error = item.getError() != null ? item.getError() : item.getMessage();
                    Log.d(TAG, "push result op=" + item.getOperationId()
                            + " status=" + item.getStatus()
                            + " error=" + error);
                    if ("applied".equals(item.getStatus()) || "already_applied".equals(item.getStatus())) {
                        db.deleteOutbox(operation.outboxId);
                        repository.applyServerEntity(operation.entity, item.getServerEntity());
                        pushed++;
                    } else if (isPermanentFailure(item.getStatus())) {
                        // Repeating these operations cannot change the outcome: the server
                        // already rejected them, a pull resolves conflicts, and unknown
                        // entities will stay unknown. Drop them so the outbox does not loop.
                        Log.w(TAG, "dropping outbox op=" + item.getOperationId()
                                + " entity=" + operation.entity
                                + " status=" + item.getStatus()
                                + " error=" + error);
                        db.deleteOutbox(operation.outboxId);
                    } else {
                        db.updateOutboxRetry(operation.outboxId,
                                error == null || error.trim().isEmpty() ? item.getStatus() : error);
                    }
                }
            }

            long lastPulledAt = 0L;
            String lastPulledId = ZERO_UUID;
            boolean fullResync = false;
            Cursor state = db.getSyncState();
            try {
                if (state.moveToFirst()) {
                    lastPulledAt = state.getLong(state.getColumnIndexOrThrow("last_pulled_at"));
                    String stored = state.getString(state.getColumnIndexOrThrow("last_pulled_id"));
                    if (stored != null && !stored.trim().isEmpty()) {
                        lastPulledId = stored;
                    }
                    fullResync = state.getInt(state.getColumnIndexOrThrow("full_resync_required")) == 1;
                }
            } finally {
                state.close();
            }

            boolean handledResync = false;
            for (int page = 0; page < MAX_PULL_PAGES; page++) {
                String since = (lastPulledAt > 0 && !fullResync)
                        ? Instant.ofEpochMilli(lastPulledAt).toString()
                        : null;
                Response<SyncPullResponse> response = api.syncPull(since, lastPulledId, PULL_PAGE_SIZE).execute();
                Log.d(TAG, "pull HTTP " + response.code() + " since=" + since);
                if (response.code() == 401) {
                    result.setUnauthorized(true);
                    result.setLastError("unauthorized");
                    return result;
                }
                if (!response.isSuccessful() || response.body() == null) {
                    result.setRetry(true);
                    result.setLastError("Ошибка синхронизации: HTTP " + response.code());
                    return result;
                }

                SyncPullResponse body = response.body();
                if (body.isRequiresFullResync()) {
                    if (handledResync) {
                        result.setRetry(true);
                        result.setLastError("Требуется полная пересинхронизация");
                        return result;
                    }
                    handledResync = true;
                    fullResync = true;
                    lastPulledAt = 0L;
                    lastPulledId = ZERO_UUID;
                    db.setFullResyncRequired(true);
                    continue;
                }

                SyncChangesDto changes = body.getChanges();
                repository.applyChanges(changes);
                pulled += countChanges(changes);
                Log.d(TAG, "pull page applied=" + countChanges(changes)
                        + " has_more=" + body.isHasMore());

                SyncCursorDto cursor = body.getNextCursor();
                if (cursor != null) {
                    lastPulledAt = parseIsoMillis(cursor.getUpdatedAt());
                    if (cursor.getId() != null && !cursor.getId().trim().isEmpty()) {
                        lastPulledId = cursor.getId();
                    }
                }
                db.updateSyncState(lastPulledAt, lastPulledId, false);
                fullResync = false;

                if (!body.isHasMore()) {
                    break;
                }
            }

            result.setLastPushCount(pushed);
            result.setLastPullCount(pulled);
            result.setLastSyncAt(System.currentTimeMillis());
            result.setLastError(null);
            Log.d(TAG, "push=" + pushed + " pull=" + pulled);
            return result;
        } catch (IOException e) {
            Log.e(TAG, "network error", e);
            result.setRetry(true);
            result.setLastError("Нет соединения с сервером");
            return result;
        } catch (Exception e) {
            Log.e(TAG, "sync error", e);
            result.setRetry(true);
            result.setLastError(e.getMessage());
            return result;
        }
    }

    /**
     * Server statuses that must not be pushed again. Pull applies the authoritative
     * state, so keeping the row would only produce an endless retry loop.
     */
    private static boolean isPermanentFailure(String status) {
        return "rejected".equals(status)
                || "conflict".equals(status)
                || "unsupported_yet".equals(status);
    }

    private static PendingPush buildPush(DB db) {
        PendingPush pending = new PendingPush();
        Cursor cursor = db.getPendingOutbox(OUTBOX_BATCH);
        try {
            while (cursor.moveToNext()) {
                long outboxId = cursor.getLong(cursor.getColumnIndexOrThrow("id"));
                String operationId = cursor.getString(cursor.getColumnIndexOrThrow("operation_id"));
                String entity = cursor.getString(cursor.getColumnIndexOrThrow("entity"));
                String action = cursor.getString(cursor.getColumnIndexOrThrow("action"));
                String payload = cursor.getString(cursor.getColumnIndexOrThrow("payload"));
                int baseIndex = cursor.getColumnIndexOrThrow("base_revision");
                Long baseRevision = cursor.isNull(baseIndex) ? null : cursor.getLong(baseIndex);
                String clientUpdatedAt = Instant.ofEpochMilli(
                        cursor.getLong(cursor.getColumnIndexOrThrow("client_updated_at"))).toString();

                JsonObject data = payload == null ? new JsonObject()
                        : JsonParser.parseString(payload).getAsJsonObject();
                SyncOperationDto operation = new SyncOperationDto(
                        operationId, entity, action, baseRevision, clientUpdatedAt, data);
                pending.operations.add(operation);
                pending.byOperationId.put(operationId,
                        new PendingOperation(outboxId, entity));
            }
        } finally {
            cursor.close();
        }
        return pending;
    }

    private static int countChanges(SyncChangesDto changes) {
        if (changes == null) {
            return 0;
        }
        return changes.getAccounts().size()
                + changes.getTransactions().size()
                + changes.getDebts().size()
                + changes.getDebtRepayments().size()
                + changes.getGoals().size()
                + changes.getBudgets().size()
                + changes.getRecurringTx().size()
                + changes.getFavoriteTx().size()
                + changes.getClassificationRules().size()
                + changes.getBalanceAdjustments().size();
    }

    private static long parseIsoMillis(String value) {
        if (value == null || value.trim().isEmpty()) {
            return 0L;
        }
        try {
            return Instant.parse(value).toEpochMilli();
        } catch (Exception ignored) {
            return 0L;
        }
    }

    private static final class PendingPush {
        final List<SyncOperationDto> operations = new ArrayList<>();
        final Map<String, PendingOperation> byOperationId = new HashMap<>();
    }

    private static final class PendingOperation {
        final long outboxId;
        final String entity;

        PendingOperation(long outboxId, String entity) {
            this.outboxId = outboxId;
            this.entity = entity;
        }
    }
}
