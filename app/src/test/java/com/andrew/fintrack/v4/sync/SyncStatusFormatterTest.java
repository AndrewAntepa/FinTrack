package com.andrew.fintrack.v4.sync;

import com.andrew.fintrack.sync.SyncState;

import org.junit.Test;

import java.util.Calendar;

import static org.junit.Assert.assertEquals;

public class SyncStatusFormatterTest {
    @Test
    public void statusTitlesCoverEveryState() {
        assertEquals("Синхронизировано",
                SyncStatusFormatter.statusTitle(SyncState.Status.SUCCESS));
        assertEquals("Идёт синхронизация…",
                SyncStatusFormatter.statusTitle(SyncState.Status.SYNCING));
        assertEquals("Нет сети (офлайн)",
                SyncStatusFormatter.statusTitle(SyncState.Status.OFFLINE));
        assertEquals("Ошибка синхронизации",
                SyncStatusFormatter.statusTitle(SyncState.Status.ERROR));
        assertEquals("Устройство не подключено",
                SyncStatusFormatter.statusTitle(SyncState.Status.NOT_PAIRED));
        assertEquals("Ожидание синхронизации",
                SyncStatusFormatter.statusTitle(SyncState.Status.IDLE));
        assertEquals("Ожидание синхронизации",
                SyncStatusFormatter.statusTitle(null));
    }

    @Test
    public void formatsTimestampsAndNeverSyncedState() {
        assertEquals("Ещё не выполнялась", SyncStatusFormatter.formatTimestamp(0));
        assertEquals("—", SyncStatusFormatter.formatOutboxCreatedAt(-1));
        assertEquals("Ещё не выполнялась", SyncStatusFormatter.formatTimestamp(-5));

        Calendar calendar = Calendar.getInstance();
        calendar.clear();
        calendar.set(2026, Calendar.NOVEMBER, 29, 14, 30, 45);
        long millis = calendar.getTimeInMillis();
        assertEquals("29.11.2026 14:30:45", SyncStatusFormatter.formatTimestamp(millis));
        assertEquals("29.11.2026 14:30:45", SyncStatusFormatter.formatOutboxCreatedAt(millis));
    }

    @Test
    public void formatsOutboxRows() {
        assertEquals("transaction • update",
                SyncStatusFormatter.outboxTitle("transaction", "update"));
        assertEquals("unknown • create",
                SyncStatusFormatter.outboxTitle(null, "create"));
        assertEquals("Попыток: 0", SyncStatusFormatter.attemptsLabel(0));
        assertEquals("Попыток: 3", SyncStatusFormatter.attemptsLabel(3));
        assertEquals("Попыток: 0", SyncStatusFormatter.attemptsLabel(-2));
        assertEquals("timeout", SyncStatusFormatter.lastErrorText("  timeout  "));
        assertEquals("", SyncStatusFormatter.lastErrorText(null));
    }
}
