package com.andrew.fintrack.sync;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import android.database.Cursor;

import com.andrew.fintrack.DB;
import com.andrew.fintrack.network.ApiService;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import java.util.UUID;

import okhttp3.mockwebserver.MockResponse;
import okhttp3.mockwebserver.MockWebServer;
import okhttp3.mockwebserver.RecordedRequest;
import retrofit2.Retrofit;
import retrofit2.converter.gson.GsonConverterFactory;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class SyncWorkerTest {
    private static final String EMPTY_PULL =
            "{\"changes\":{\"accounts\":[],\"transactions\":[],\"debts\":[],\"debt_repayments\":[]," +
                    "\"goals\":[],\"budgets\":[],\"recurring_tx\":[],\"favorite_tx\":[]," +
                    "\"user_classification_rules\":[],\"balance_adjustments\":[]}," +
                    "\"next_cursor\":{\"updated_at\":\"2026-11-24T10:00:00Z\",\"id\":\"00000000-0000-0000-0000-000000000001\"}," +
                    "\"has_more\":false,\"requires_full_resync\":false,\"server_time\":\"2026-11-24T10:00:00Z\"}";

    private Context context;
    private DB db;
    private MockWebServer server;
    private ApiService api;

    @Before
    public void setUp() throws Exception {
        context = RuntimeEnvironment.getApplication();
        context.deleteDatabase(DB.DB_NAME);
        db = new DB(context);

        server = new MockWebServer();
        server.start();
        api = new Retrofit.Builder()
                .baseUrl(server.url("/api/v1/"))
                .addConverterFactory(GsonConverterFactory.create())
                .build()
                .create(ApiService.class);
    }

    @After
    public void tearDown() throws Exception {
        db.close();
        context.deleteDatabase(DB.DB_NAME);
        server.shutdown();
    }

    @Test
    public void pushAppliedClearsOutbox() throws Exception {
        enqueueOutbox("op-1", "transaction", "create", "{\"amount_minor\":100}");
        enqueueOutbox("op-2", "account", "create", "{\"name\":\"Cash\"}");

        server.enqueue(jsonResponse("{\"results\":[" +
                "{\"operation_id\":\"op-1\",\"status\":\"applied\",\"server_entity\":null," +
                "\"error\":null,\"message\":null,\"server_revision\":1}," +
                "{\"operation_id\":\"op-2\",\"status\":\"applied\",\"server_entity\":null," +
                "\"error\":null,\"message\":null,\"server_revision\":1}]," +
                "\"server_time\":\"2026-11-24T10:00:00Z\"}"));
        server.enqueue(jsonResponse(EMPTY_PULL));

        SyncResult result = SyncWorker.performSync(context, db, api, true);

        assertFalse(result.getLastError(), result.isRetry());
        assertFalse(result.isUnauthorized());
        assertEquals(2, result.getLastPushCount());
        assertEquals(0, countOutbox());

        RecordedRequest push = server.takeRequest();
        assertTrue(push.getPath().contains("/api/v1/sync/push"));
        String body = push.getBody().readUtf8();
        assertTrue(body.contains("\"op-1\""));
        assertTrue(body.contains("\"op-2\""));

        RecordedRequest pull = server.takeRequest();
        assertTrue(pull.getPath().contains("/api/v1/sync/pull"));
    }

    @Test
    public void pushRejectedDropsOutboxAndIsNotRetried() throws Exception {
        enqueueOutbox("op-rejected", "favorite_tx", "delete", "{\"id\":\"f1\"}");

        server.enqueue(jsonResponse("{\"results\":[" +
                "{\"operation_id\":\"op-rejected\",\"status\":\"rejected\",\"server_entity\":null," +
                "\"error\":\"not_found\",\"message\":\"favorite not found\",\"server_revision\":null}]," +
                "\"server_time\":\"2026-11-24T10:00:00Z\"}"));
        server.enqueue(jsonResponse(EMPTY_PULL));

        SyncResult result = SyncWorker.performSync(context, db, api, true);

        assertFalse(result.getLastError(), result.isRetry());
        assertEquals(0, result.getLastPushCount());
        assertEquals(0, countOutbox());

        server.takeRequest(); // push of the rejected operation
        server.takeRequest(); // pull

        server.enqueue(jsonResponse(EMPTY_PULL));
        SyncResult second = SyncWorker.performSync(context, db, api, true);

        assertFalse(second.isRetry());
        assertEquals(0, countOutbox());
        RecordedRequest onlyPull = server.takeRequest();
        assertTrue(onlyPull.getPath().contains("/api/v1/sync/pull"));
    }

    @Test
    public void pushConflictDropsOutboxAndIsNotRetried() {
        enqueueOutbox("op-conflict", "budget", "update", "{\"id\":\"b1\"}");

        server.enqueue(jsonResponse("{\"results\":[" +
                "{\"operation_id\":\"op-conflict\",\"status\":\"conflict\",\"server_entity\":null," +
                "\"error\":\"revision_conflict\",\"message\":\"budget revision mismatch\",\"server_revision\":2}]," +
                "\"server_time\":\"2026-11-24T10:00:00Z\"}"));
        server.enqueue(jsonResponse(EMPTY_PULL));

        SyncResult result = SyncWorker.performSync(context, db, api, true);

        assertFalse(result.getLastError(), result.isRetry());
        assertEquals(0, result.getLastPushCount());
        assertEquals(0, countOutbox());
    }

    @Test
    public void pushUnsupportedDropsOutboxAndIsNotRetried() {
        enqueueOutbox("op-unsupported", "unknown_entity", "create", "{}");

        server.enqueue(jsonResponse("{\"results\":[" +
                "{\"operation_id\":\"op-unsupported\",\"status\":\"unsupported_yet\",\"server_entity\":null," +
                "\"error\":\"unknown_entity\",\"message\":\"unknown entity\",\"server_revision\":null}]," +
                "\"server_time\":\"2026-11-24T10:00:00Z\"}"));
        server.enqueue(jsonResponse(EMPTY_PULL));

        SyncResult result = SyncWorker.performSync(context, db, api, true);

        assertFalse(result.getLastError(), result.isRetry());
        assertEquals(0, countOutbox());
    }

    @Test
    public void pullAppliesAccountAndUpdatesSyncState() {
        String accountUuid = UUID.randomUUID().toString();
        String pull = "{\"changes\":{\"accounts\":[{" +
                "\"id\":\"" + accountUuid + "\"," +
                "\"name\":\"Pulled\"," +
                "\"type\":\"cash\"," +
                "\"balance_minor\":5000," +
                "\"credit_limit_minor\":0," +
                "\"description\":null," +
                "\"color\":null," +
                "\"sort_order\":0," +
                "\"created_at\":\"2026-11-24T10:00:00Z\"," +
                "\"updated_at\":\"2026-11-24T10:00:00Z\"," +
                "\"revision\":1}]," +
                "\"transactions\":[],\"debts\":[],\"debt_repayments\":[],\"goals\":[],\"budgets\":[]," +
                "\"recurring_tx\":[],\"favorite_tx\":[],\"user_classification_rules\":[]," +
                "\"balance_adjustments\":[]}," +
                "\"next_cursor\":{\"updated_at\":\"2026-11-24T10:00:00Z\"," +
                "\"id\":\"" + accountUuid + "\"}," +
                "\"has_more\":false,\"requires_full_resync\":false," +
                "\"server_time\":\"2026-11-24T10:00:00Z\"}";

        server.enqueue(jsonResponse(pull));

        SyncResult result = SyncWorker.performSync(context, db, api, true);

        assertFalse(result.isRetry());
        assertEquals(1, result.getLastPullCount());
        assertTrue(db.getLocalIdByUuid("account", accountUuid) > 0);

        Cursor state = db.getSyncState();
        try {
            assertTrue(state.moveToFirst());
            assertTrue(state.getLong(state.getColumnIndexOrThrow("last_pulled_at")) > 0);
            assertEquals(accountUuid,
                    state.getString(state.getColumnIndexOrThrow("last_pulled_id")));
        } finally {
            state.close();
        }
    }

    @Test
    public void pullUpsertsSameUuidWithoutDuplicate() throws Exception {
        String accountUuid = UUID.randomUUID().toString();

        server.enqueue(jsonResponse(accountPull(accountUuid, "Pulled",
                "2026-11-24T10:00:00Z")));
        SyncResult first = SyncWorker.performSync(context, db, api, true);
        assertFalse(first.getLastError(), first.isRetry());
        assertEquals(1, first.getLastPullCount());

        server.enqueue(jsonResponse(accountPull(accountUuid, "Pulled updated",
                "2026-11-24T11:00:00Z")));
        SyncResult second = SyncWorker.performSync(context, db, api, true);
        assertFalse(second.getLastError(), second.isRetry());
        assertEquals(1, second.getLastPullCount());

        Cursor cursor = db.getReadableDatabase().rawQuery(
                "SELECT name FROM account WHERE uuid = ?",
                new String[]{accountUuid});
        try {
            assertEquals(1, cursor.getCount());
            assertTrue(cursor.moveToFirst());
            assertEquals("Pulled updated", cursor.getString(0));
        } finally {
            cursor.close();
        }
    }

    private static String accountPull(String uuid, String name, String updatedAt) {
        return "{\"changes\":{\"accounts\":[{" +
                "\"id\":\"" + uuid + "\"," +
                "\"name\":\"" + name + "\"," +
                "\"type\":\"cash\"," +
                "\"balance_minor\":5000," +
                "\"credit_limit_minor\":0," +
                "\"description\":null," +
                "\"color\":null," +
                "\"sort_order\":0," +
                "\"created_at\":\"2026-11-24T10:00:00Z\"," +
                "\"updated_at\":\"" + updatedAt + "\"," +
                "\"revision\":1}]," +
                "\"transactions\":[],\"debts\":[],\"debt_repayments\":[],\"goals\":[],\"budgets\":[]," +
                "\"recurring_tx\":[],\"favorite_tx\":[],\"user_classification_rules\":[]," +
                "\"balance_adjustments\":[]}," +
                "\"next_cursor\":{\"updated_at\":\"" + updatedAt + "\"," +
                "\"id\":\"" + uuid + "\"}," +
                "\"has_more\":false,\"requires_full_resync\":false," +
                "\"server_time\":\"" + updatedAt + "\"}";
    }

    private void enqueueOutbox(String operationId, String entity, String action, String payload) {
        db.enqueueOutbox(entity, action, payload, null, operationId);
    }

    private int countOutbox() {
        Cursor cursor = db.getPendingOutbox(100);
        try {
            return cursor.getCount();
        } finally {
            cursor.close();
        }
    }

    private static MockResponse jsonResponse(String body) {
        return new MockResponse()
                .setResponseCode(200)
                .setHeader("Content-Type", "application/json")
                .setBody(body);
    }
}
