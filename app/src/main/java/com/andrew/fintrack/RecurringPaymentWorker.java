package com.andrew.fintrack;

import android.content.Context;
import android.util.Log;

import androidx.annotation.NonNull;
import androidx.work.Worker;
import androidx.work.WorkerParameters;

import com.andrew.fintrack.auth.AuthManager;
import com.andrew.fintrack.sync.SyncRepository;
import com.andrew.fintrack.sync.SyncState;

/**
 * Offline fallback for recurring payments.
 *
 * <p>The server scheduler (step 8c) is the primary generator. Local generation is
 * used only when the device is not paired or the last sync failed because of the
 * network. Fallback transactions carry the same deterministic UUIDv5
 * {@code operation_id} as the server, so a later sync cannot create duplicates.</p>
 */
public class RecurringPaymentWorker extends Worker {
    private static final String TAG = "RecurringPaymentWorker";

    public RecurringPaymentWorker(@NonNull Context context, @NonNull WorkerParameters workerParams) {
        super(context, workerParams);
    }

    @NonNull
    @Override
    public Result doWork() {
        Context context = getApplicationContext();
        try {
            boolean paired = AuthManager.getInstance(context).isPaired();
            SyncState.Status status = SyncState.getInstance().getStatus();
            if (!isFallbackMode(paired, status)) {
                Log.d(TAG, "skip (server is source of truth) paired=" + paired + " status=" + status);
                return Result.success();
            }

            Log.d(TAG, "fallback (offline) paired=" + paired + " status=" + status);
            int generated = SyncRepository.getInstance(context).processDueRecurringFallback();
            Log.d(TAG, "fallback generated=" + generated);
            return Result.success();
        } catch (Exception e) {
            Log.e(TAG, "fallback failed", e);
            return Result.failure();
        }
    }

    /**
     * Local generation is allowed for unpaired devices and for paired devices whose
     * last sync attempt failed with a network error. Any other paired state means the
     * server owns recurring generation.
     */
    static boolean isFallbackMode(boolean paired, SyncState.Status status) {
        if (!paired) {
            return true;
        }
        return status == SyncState.Status.OFFLINE;
    }
}
