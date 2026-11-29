package com.andrew.fintrack.sync;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import android.content.Context;
import android.database.Cursor;

import com.andrew.fintrack.DB;
import com.andrew.fintrack.Debt;
import com.andrew.fintrack.network.dto.SyncChangesDto;
import com.google.gson.Gson;
import com.google.gson.JsonObject;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import java.util.UUID;
import java.time.LocalDate;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class SyncRepositoryTest {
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
    public void createTransactionWritesOutbox() {
        long accountId = db.addAccount("Cash", 1000, "Наличные", null, "#FFFFFF");
        String accountUuid = UUID.randomUUID().toString();
        db.setSyncIdentity("account", accountId, accountUuid, "device-test");

        SyncRepository.SyncEntityRef ref = repository.createTransaction(
                200, "expense", "Еда", "lunch", accountId,
                System.currentTimeMillis(), "Необходимые");

        assertTrue(ref.getId() > 0);
        assertNotNull(ref.getUuid());

        Cursor cursor = db.getPendingOutbox(10);
        try {
            assertEquals(1, cursor.getCount());
            assertTrue(cursor.moveToFirst());
            assertEquals("transaction", cursor.getString(cursor.getColumnIndexOrThrow("entity")));
            assertEquals("create", cursor.getString(cursor.getColumnIndexOrThrow("action")));
            String payload = cursor.getString(cursor.getColumnIndexOrThrow("payload"));
            assertTrue(payload.contains("\"amount_minor\":20000"));
            assertTrue(payload.contains("\"account_id\":\"" + accountUuid + "\""));
        } finally {
            cursor.close();
        }
    }

    @Test
    public void updateTransactionRewritesFieldsAndBalance() {
        long accountId = db.addAccount("Cash", 1000, "Наличные", null, "#FFFFFF");
        String accountUuid = UUID.randomUUID().toString();
        db.setSyncIdentity("account", accountId, accountUuid, "device-test");
        SyncRepository.SyncEntityRef ref = repository.createTransaction(
                100, "expense", "Еда", "old", accountId,
                System.currentTimeMillis(), "Необходимые");
        assertEquals(900.0, db.getAccount(accountId).getBalance(), 0.001);

        clearOutbox();

        long occurredOn = System.currentTimeMillis();
        repository.updateTransaction(ref.getId(), 200, "income", "Зарплата",
                "new note", accountId, 0, occurredOn, "Желания");

        assertEquals(1200.0, db.getAccount(accountId).getBalance(), 0.001);

        Cursor cursor = db.getPendingOutbox(10);
        try {
            assertEquals(1, cursor.getCount());
            assertTrue(cursor.moveToFirst());
            assertEquals("transaction", cursor.getString(cursor.getColumnIndexOrThrow("entity")));
            assertEquals("update", cursor.getString(cursor.getColumnIndexOrThrow("action")));
            assertEquals(1, cursor.getInt(cursor.getColumnIndexOrThrow("base_revision")));
            String payload = cursor.getString(cursor.getColumnIndexOrThrow("payload"));
            assertTrue(payload.contains("\"type\":\"income\""));
            assertTrue(payload.contains("\"amount_minor\":20000"));
            assertTrue(payload.contains("\"category\":\"Зарплата\""));
            assertTrue(payload.contains("\"account_id\":\"" + accountUuid + "\""));
            assertTrue(payload.contains("\"occurred_on\":\""));
            assertTrue(payload.contains("\"note\":\"new note\""));
            assertTrue(payload.contains("\"spending_type\":\"wants\""));
            assertEquals(2, db.getRevisionById("tx", ref.getId()));
        } finally {
            cursor.close();
        }
    }

    @Test
    public void failedDbOperationDoesNotWriteOutbox() {
        try {
            repository.createAccount(null, 0, "Наличные", null, "#FFFFFF", 0);
            fail("Expected database error");
        } catch (RuntimeException expected) {
            // expected
        }

        Cursor cursor = db.getPendingOutbox(10);
        try {
            assertEquals(0, cursor.getCount());
        } finally {
            cursor.close();
        }
    }

    @Test
    public void bootstrapsExistingAccountBeforeTransaction() {
        long accountId = db.addAccount("Legacy", 500, "Наличные", null, "#FFFFFF");
        String accountUuid = db.getUuidById("account", accountId);
        assertTrue(accountUuid == null || accountUuid.isEmpty());

        repository.createTransaction(50, "expense", "Еда", null, accountId,
                System.currentTimeMillis(), "Необходимые");

        String generatedUuid = db.getUuidById("account", accountId);
        assertNotNull(generatedUuid);

        Cursor cursor = db.getPendingOutbox(10);
        try {
            assertEquals(3, cursor.getCount());
            assertTrue(cursor.moveToFirst());
            assertEquals("account", cursor.getString(cursor.getColumnIndexOrThrow("entity")));
            assertEquals("create", cursor.getString(cursor.getColumnIndexOrThrow("action")));
            assertTrue(cursor.moveToNext());
            assertEquals("balance_adjustment",
                    cursor.getString(cursor.getColumnIndexOrThrow("entity")));
            assertTrue(cursor.moveToNext());
            assertEquals("transaction", cursor.getString(cursor.getColumnIndexOrThrow("entity")));
            assertTrue(cursor.getString(cursor.getColumnIndexOrThrow("payload"))
                    .contains("\"account_id\":\"" + generatedUuid + "\""));
        } finally {
            cursor.close();
        }
    }

    @Test
    public void createBudgetWritesOutbox() {
        long accountId = readyAccount(0);
        repository.createBudget("Еда", 500, accountId, true, 80);

        Cursor cursor = db.getPendingOutbox(10);
        try {
            assertEquals(1, cursor.getCount());
            assertTrue(cursor.moveToFirst());
            assertEquals("budget", cursor.getString(cursor.getColumnIndexOrThrow("entity")));
            String payload = cursor.getString(cursor.getColumnIndexOrThrow("payload"));
            assertTrue(payload.contains("\"limit_minor\":50000"));
            assertTrue(payload.contains("\"warning_threshold_percent\":80"));
        } finally {
            cursor.close();
        }
    }

    @Test
    public void createGoalAndDepositWriteOutbox() {
        long accountId = readyAccount(1000);
        SyncRepository.SyncEntityRef goal = repository.createGoal(
                "Trip", 500, 0, 0, null, null, true, false, "medium", "active");
        repository.goalDeposit(goal.getId(), accountId, 100, "2026-11-24", "first");

        Cursor cursor = db.getPendingOutbox(10);
        try {
            assertEquals(2, cursor.getCount());
            assertTrue(cursor.moveToFirst());
            assertEquals("goal", cursor.getString(cursor.getColumnIndexOrThrow("entity")));
            assertTrue(cursor.moveToNext());
            assertEquals("goal_deposit", cursor.getString(cursor.getColumnIndexOrThrow("entity")));
            String payload = cursor.getString(cursor.getColumnIndexOrThrow("payload"));
            assertTrue(payload.contains("\"amount_minor\":10000"));
            assertTrue(payload.contains("\"goal_id\":\"" + goal.getUuid() + "\""));
            assertTrue(payload.contains("\"occurred_on\":\"2026-11-24\""));
        } finally {
            cursor.close();
        }
    }

    @Test
    public void createDebtAndRepaymentWriteOutbox() {
        long accountId = readyAccount(1000);
        SyncRepository.SyncEntityRef debt = repository.createDebt(
                "Alice", Debt.TYPE_I_OWE, 500, "loan");
        repository.createDebtRepayment(debt.getId(), accountId, 100, "2026-11-24", "partial");

        Cursor cursor = db.getPendingOutbox(10);
        try {
            assertEquals(2, cursor.getCount());
            assertTrue(cursor.moveToFirst());
            assertEquals("debt", cursor.getString(cursor.getColumnIndexOrThrow("entity")));
            assertTrue(cursor.moveToNext());
            assertEquals("debt_repayment", cursor.getString(cursor.getColumnIndexOrThrow("entity")));
            String payload = cursor.getString(cursor.getColumnIndexOrThrow("payload"));
            assertTrue(payload.contains("\"amount_minor\":10000"));
            assertTrue(payload.contains("\"debt_id\":\"" + debt.getUuid() + "\""));
        } finally {
            cursor.close();
        }
    }

    @Test
    public void createFavoriteWritesOutboxAndKeepsTransaction() {
        long accountId = readyAccount(1000);
        SyncRepository.SyncEntityRef tx = repository.createTransaction(
                10, "expense", "Еда", null, accountId,
                System.currentTimeMillis(), "Необходимые");
        clearOutbox();

        repository.createFavorite("Coffee", 3.5, "expense", "Еда", accountId, null, "Необходимые");

        Cursor txCursor = db.getTransactionById(tx.getId());
        try {
            assertTrue("favorite creation must not delete the transaction", txCursor.moveToFirst());
        } finally {
            txCursor.close();
        }

        Cursor cursor = db.getPendingOutbox(10);
        try {
            assertEquals(1, cursor.getCount());
            assertTrue(cursor.moveToFirst());
            assertEquals("favorite_tx", cursor.getString(cursor.getColumnIndexOrThrow("entity")));
            assertEquals("create", cursor.getString(cursor.getColumnIndexOrThrow("action")));
            assertTrue(cursor.getString(cursor.getColumnIndexOrThrow("payload"))
                    .contains("\"amount_minor\":350"));
        } finally {
            cursor.close();
        }
    }

    @Test
    public void createRecurringWritesOutbox() {
        long accountId = readyAccount(1000);
        repository.createRecurring(10, "expense", "Еда", null, accountId,
                "Ежемесячно", System.currentTimeMillis() + 86400000L, 0);

        Cursor cursor = db.getPendingOutbox(10);
        try {
            assertEquals(1, cursor.getCount());
            assertTrue(cursor.moveToFirst());
            assertEquals("recurring_tx", cursor.getString(cursor.getColumnIndexOrThrow("entity")));
            String payload = cursor.getString(cursor.getColumnIndexOrThrow("payload"));
            assertTrue(payload.contains("\"frequency\":\"monthly\""));
            assertTrue(payload.contains("\"amount_minor\":1000"));
        } finally {
            cursor.close();
        }
    }

    @Test
    public void transferUsesOutUuidAndPullDoesNotDuplicate() {
        long cash = readyAccount(1000);
        long bank = readyAccount(500);
        long txId = repository.createTransfer(100, cash, bank, "move",
                System.currentTimeMillis());
        String base = latestOutboxOperationId("transfer");
        String outUuid = SyncRepository.uuidV5(base + ":out");
        String inUuid = SyncRepository.uuidV5(base + ":in");
        assertEquals(outUuid, db.getUuidById("tx", txId));

        String date = LocalDate.now().toString();
        String cashUuid = db.getUuidById("account", cash);
        String bankUuid = db.getUuidById("account", bank);
        String pull = "{\"transactions\":[" +
                transactionJson(outUuid, "transfer", 10000, cashUuid, bankUuid, date, base) + "," +
                transactionJson(inUuid, "transfer", 10000, bankUuid, cashUuid, date, base) +
                "]}";
        SyncChangesDto changes = new Gson().fromJson(pull, SyncChangesDto.class);
        repository.applyChanges(changes);
        repository.applyChanges(changes);

        assertEquals(transferRows(), 1, countTxByType("transfer"));
        assertEquals(-1, db.getLocalIdByUuid("tx", inUuid));
    }

    @Test
    public void creditPaymentUsesServerUuid() {
        long cash = readyAccount(1000);
        long card = db.addAccount("Card", 100, "Кредитная карта", null, "#FFFFFF", 5000);
        db.setSyncIdentity("account", card, UUID.randomUUID().toString(), "device-test");

        long txId = repository.createCreditPayment(50, cash, card, "pay",
                System.currentTimeMillis());
        String base = latestOutboxOperationId("credit_payment");
        String expected = SyncRepository.uuidV5(base + ":credit_payment");
        assertEquals(expected, db.getUuidById("tx", txId));
        assertEquals(1, countTxByType("credit_payment"));
    }

    @Test
    public void goalAndDebtCompositeRowsUseServerUuids() {
        long account = readyAccount(1000);
        SyncRepository.SyncEntityRef goal = repository.createGoal(
                "Trip", 500, 0, 0, null, null, true, false, "medium", "active");
        repository.goalDeposit(goal.getId(), account, 10, "2026-11-24", "first");
        String goalBase = latestOutboxOperationId("goal_deposit");
        assertEquals(goalBase, latestTxUuidByType("goal_deposit"));

        SyncRepository.SyncEntityRef debt = repository.createDebt(
                "Alice", Debt.TYPE_I_OWE, 500, "loan");
        repository.createDebtRepayment(debt.getId(), account, 100, "2026-11-24", "partial");
        String debtBase = latestOutboxOperationId("debt_repayment");
        String debtTxUuid = SyncRepository.uuidV5(debtBase + ":debt_repayment");
        assertEquals(debtTxUuid, latestTxUuidByType("transfer"));
        assertEquals(debtBase, latestDebtRepaymentUuid());

        String serverRepaymentId = UUID.randomUUID().toString();
        String pull = "{\"debt_repayments\":[{" +
                "\"id\":\"" + serverRepaymentId + "\"," +
                "\"debt_id\":\"" + debt.getUuid() + "\"," +
                "\"account_id\":\"" + db.getUuidById("account", account) + "\"," +
                "\"amount_minor\":10000," +
                "\"occurred_on\":\"2026-11-24\"," +
                "\"note\":\"partial\"," +
                "\"operation_id\":\"" + debtBase + "\"," +
                "\"tx_id\":\"" + debtTxUuid + "\"," +
                "\"created_at\":\"2026-11-28T10:00:00Z\"," +
                "\"updated_at\":\"2026-11-28T10:00:00Z\",\"revision\":1}]}";
        SyncChangesDto changes = new Gson().fromJson(pull, SyncChangesDto.class);
        repository.applyChanges(changes);
        repository.applyChanges(changes);
        assertEquals(1, countDebtRepayments());
        assertEquals(debtBase, latestDebtRepaymentUuid());
    }

    private static String transactionJson(String id, String type, long amountMinor,
                                          String accountUuid, String targetUuid, String date,
                                          String opGroupId) {
        return "{\"id\":\"" + id + "\",\"type\":\"" + type + "\"," +
                "\"amount_minor\":" + amountMinor + "," +
                "\"account_id\":\"" + accountUuid + "\"," +
                "\"target_account_id\":\"" + targetUuid + "\"," +
                "\"op_group_id\":\"" + opGroupId + "\"," +
                "\"category\":\"transfer\",\"note\":null," +
                "\"occurred_on\":\"" + date + "\"," +
                "\"created_at\":\"2026-11-28T10:00:00Z\"," +
                "\"updated_at\":\"2026-11-28T10:00:00Z\",\"revision\":1}";
    }

    private String latestOutboxOperationId(String entity) {
        Cursor cursor = db.getPendingOutbox(100);
        try {
            while (cursor.moveToNext()) {
                if (entity.equals(cursor.getString(cursor.getColumnIndexOrThrow("entity")))) {
                    JsonObject payload = new Gson().fromJson(
                            cursor.getString(cursor.getColumnIndexOrThrow("payload")),
                            JsonObject.class);
                    return payload.get("operation_id").getAsString();
                }
            }
        } finally {
            cursor.close();
        }
        throw new AssertionError("No outbox operation for " + entity);
    }

    private String latestTxUuidByType(String type) {
        Cursor cursor = db.getReadableDatabase().rawQuery(
                "SELECT uuid FROM tx WHERE type=? ORDER BY id DESC LIMIT 1",
                new String[]{type});
        try {
            return cursor.moveToFirst() ? cursor.getString(0) : null;
        } finally {
            cursor.close();
        }
    }

    private String latestDebtRepaymentUuid() {
        Cursor cursor = db.getReadableDatabase().rawQuery(
                "SELECT uuid FROM debt_repayments ORDER BY id DESC LIMIT 1", null);
        try {
            return cursor.moveToFirst() ? cursor.getString(0) : null;
        } finally {
            cursor.close();
        }
    }

    private int countDebtRepayments() {
        Cursor cursor = db.getReadableDatabase().rawQuery(
                "SELECT COUNT(*) FROM debt_repayments", null);
        try {
            cursor.moveToFirst();
            return cursor.getInt(0);
        } finally {
            cursor.close();
        }
    }

    private int countTxByType(String type) {
        Cursor cursor = db.getReadableDatabase().rawQuery(
                "SELECT COUNT(*) FROM tx WHERE type=?", new String[]{type});
        try {
            cursor.moveToFirst();
            return cursor.getInt(0);
        } finally {
            cursor.close();
        }
    }

    private String transferRows() {
        StringBuilder result = new StringBuilder();
        Cursor cursor = db.getReadableDatabase().rawQuery(
                "SELECT id,uuid,amount,date,account_id,target_account_id FROM tx WHERE type='transfer'",
                null);
        try {
            while (cursor.moveToNext()) {
                result.append("[").append(cursor.getLong(0)).append(",")
                        .append(cursor.getString(1)).append(",")
                        .append(cursor.getDouble(2)).append(",")
                        .append(cursor.getLong(3)).append(",")
                        .append(cursor.getLong(4)).append(",")
                        .append(cursor.getLong(5)).append("]");
            }
        } finally {
            cursor.close();
        }
        return result.toString();
    }

    private long readyAccount(double balance) {
        long id = db.addAccount("Cash", balance, "Наличные", null, "#FFFFFF");
        db.setSyncIdentity("account", id, UUID.randomUUID().toString(), "device-test");
        return id;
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
