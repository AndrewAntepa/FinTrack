package com.andrew.fintrack.v4.sync;

import com.andrew.fintrack.sync.SyncState;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/**
 * Pure formatting helpers for the sync status screen. Keeping the strings here
 * makes the status/outbox presentation testable without Android views.
 */
public final class SyncStatusFormatter {
    private static final String NEVER_SYNCED = "Ещё не выполнялась";
    private static final String EMPTY_VALUE = "—";

    private SyncStatusFormatter() {
    }

    public static String statusTitle(SyncState.Status status) {
        if (status == null) {
            return "Ожидание синхронизации";
        }
        switch (status) {
            case SUCCESS:
                return "Синхронизировано";
            case SYNCING:
                return "Идёт синхронизация…";
            case OFFLINE:
                return "Нет сети (офлайн)";
            case ERROR:
                return "Ошибка синхронизации";
            case NOT_PAIRED:
                return "Устройство не подключено";
            case IDLE:
            default:
                return "Ожидание синхронизации";
        }
    }

    public static String statusDescription(SyncState.Status status) {
        if (status == null) {
            return "Нажмите «Синхронизировать сейчас»";
        }
        switch (status) {
            case SUCCESS:
                return "Все изменения отправлены на сервер";
            case SYNCING:
                return "Отправка и получение изменений";
            case OFFLINE:
                return "Нет подключения к сети — изменения ждут в очереди";
            case ERROR:
                return "Не удалось завершить синхронизацию";
            case NOT_PAIRED:
                return "Сначала подключите устройство по коду";
            case IDLE:
            default:
                return "Нажмите «Синхронизировать сейчас»";
        }
    }

    /** Full timestamp for the last successful sync. */
    public static String formatTimestamp(long millis) {
        if (millis <= 0) {
            return NEVER_SYNCED;
        }
        return new SimpleDateFormat("dd.MM.yyyy HH:mm:ss", Locale.getDefault())
                .format(new Date(millis));
    }

    /** Timestamp for an outbox row; invalid values render as a dash. */
    public static String formatOutboxCreatedAt(long millis) {
        if (millis <= 0) {
            return EMPTY_VALUE;
        }
        return new SimpleDateFormat("dd.MM.yyyy HH:mm:ss", Locale.getDefault())
                .format(new Date(millis));
    }

    /** e.g. "transaction • update". */
    public static String outboxTitle(String entity, String action) {
        return safe(entity, "unknown") + " • " + safe(action, "unknown");
    }

    public static String attemptsLabel(int retryCount) {
        return "Попыток: " + Math.max(0, retryCount);
    }

    public static String lastErrorText(String error) {
        return error == null ? "" : error.trim();
    }

    private static String safe(String value, String fallback) {
        return value == null || value.trim().isEmpty() ? fallback : value.trim();
    }
}
