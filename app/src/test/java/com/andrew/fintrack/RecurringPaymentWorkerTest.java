package com.andrew.fintrack;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import android.database.Cursor;

import com.andrew.fintrack.sync.SyncRepository;
import com.andrew.fintrack.sync.SyncState;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.UUID;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class RecurringPaymentWorkerTest {
    private Context context;
    private DB db;
    private SyncRepository repository;

    @Before
    public void setUp() {
        context = RuntimeEnvironment.getApplication();
        context.deleteDatabase(DB.DB_NAME);
        db = new DB(context);
        repository = new SyncRepository(context, db, "device-test", false);
    }

    @After
    public void tearDown() {
        db.close();
        context.deleteDatabase(DB.DB_NAME);
    }

    @Test
    public void skipsWhenPairedAndNotOffline() {
        assertFalse(RecurringPaymentWorker.isFallbackMode(true, SyncState.Status.SUCCESS));
        assertFalse(RecurringPaymentWorker.isFallbackMode(true, SyncState.Status.IDLE));
        assertFalse(RecurringPaymentWorker.isFallbackMode(true, SyncState.Status.SYNCING));
        assertFalse(RecurringPaymentWorker.isFallbackMode(true, SyncState.Status.ERROR));
        assertFalse(RecurringPaymentWorker.isFallbackMode(true, SyncState.Status.NOT_PAIRED));

        assertTrue(RecurringPaymentWorker.isFallbackMode(true, SyncState.Status.OFFLINE));
        assertTrue(RecurringPaymentWorker.isFallbackMode(false, SyncState.Status.SUCCESS));
    }

    @Test
    public void operationIdMatchesServerVector() {
        long occurredOn = LocalDate.of(2026, 11, 24)
                .atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli();
        assertEquals("e994c9eb-c0e3-508e-9a16-78f627ca8d42",
                SyncRepository.recurringOperationId(
                        "11111111-1111-4111-8111-111111111111", occurredOn));
    }

    @Test
    public void fallbackWritesDeterministicOperationAndOutbox() {
        long accountId = db.addAccount("Cash", 1000, "Наличные", null, "#FFFFFF");
        db.setSyncIdentity("account", accountId, UUID.randomUUID().toString(), "device-test");

        long start = System.currentTimeMillis() + 86_400_000L;
        long recurringId = db.addRecurringTransaction(150, "expense", "Подписки", null,
                accountId, "Ежемесячно", start, 0);
        long occurredOn = System.currentTimeMillis() - 60_000L;
        db.updateRecurringSchedule(recurringId, 0, occurredOn, true);
        clearOutbox();

        int generated = repository.processDueRecurringFallback();
        assertEquals(1, generated);

        String recurringUuid = db.getUuidById("recurring_tx", recurringId);
        assertNotNull(recurringUuid);
        String expectedOperationId = SyncRepository.recurringOperationId(recurringUuid, occurredOn);

        boolean transactionFound = false;
        boolean recurringUpdateFound = false;
        Cursor cursor = db.getPendingOutbox(20);
        try {
            while (cursor.moveToNext()) {
                String entity = cursor.getString(cursor.getColumnIndexOrThrow("entity"));
                String action = cursor.getString(cursor.getColumnIndexOrThrow("action"));
                String operationId = cursor.getString(cursor.getColumnIndexOrThrow("operation_id"));
                String payload = cursor.getString(cursor.getColumnIndexOrThrow("payload"));
                if ("transaction".equals(entity)) {
                    transactionFound = true;
                    assertEquals("create", action);
                    assertEquals(expectedOperationId, operationId);
                    assertTrue(payload.contains("\"amount_minor\":15000"));
                    assertTrue(payload.contains("\"operation_id\":\"" + expectedOperationId + "\""));
                } else if ("recurring_tx".equals(entity)) {
                    recurringUpdateFound = true;
                    assertEquals("update", action);
                }
            }
        } finally {
            cursor.close();
        }
        assertTrue("fallback must enqueue a transaction create", transactionFound);
        assertTrue("fallback must sync the advanced recurring schedule", recurringUpdateFound);
        assertTrue(db.hasRecurringOccurrence(recurringId, occurredOn));

        RecurringTransaction updated = db.getRecurringTransaction(recurringId);
        assertNotNull(updated);
        assertTrue(updated.getNextDate() > occurredOn);
        assertTrue(updated.getLastDate() == occurredOn);

        assertEquals("second run must not duplicate the occurrence",
                0, repository.processDueRecurringFallback());
    }

    private void clearOutbox() {
        Cursor cursor = db.getPendingOutbox(100);
        try {
            while (cursor.moveToNext()) {
                db.deleteOutbox(cursor.getLong(cursor.getColumnIndexOrThrow("id")));
            }
        } finally {
            cursor.close();
        }
    }
}
