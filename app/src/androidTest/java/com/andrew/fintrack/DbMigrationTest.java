package com.andrew.fintrack;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;

import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.io.File;

@RunWith(AndroidJUnit4.class)
public class DbMigrationTest {
    private Context context;

    @Before
    public void setUp() {
        context = ApplicationProvider.getApplicationContext();
        context.deleteDatabase(DB.DB_NAME);
    }

    @After
    public void tearDown() {
        context.deleteDatabase(DB.DB_NAME);
    }

    @Test
    public void migratesV12ToV13AndKeepsData() {
        createV12Database();

        DB helper = new DB(context);
        SQLiteDatabase db = helper.getWritableDatabase();
        String accountUuid;
        try {
            assertEquals(13, db.getVersion());

            assertEquals(1, count(db, "account"));
            assertEquals(2, count(db, "tx"));
            assertEquals(1, count(db, "goal"));
            assertEquals(1, count(db, "goals"));
            assertEquals(1, count(db, "favorite_tx"));
            assertEquals(1, count(db, "recurring_tx"));
            assertEquals(1, count(db, "budget"));
            assertEquals(1, count(db, "user_classification_rules"));
            assertEquals(1, count(db, "debts"));
            assertEquals(1, count(db, "debt_repayments"));

            for (String table : syncTables()) {
                assertTrue("missing uuid index for " + table, indexExists(db, "idx_" + table + "_uuid"));
                assertEquals("unbackfilled rows in " + table, 0, invalidSyncRows(db, table));
                assertTrue("table missing: " + table, tableExists(db, table));
            }

            assertEquals(1, count(db, "sync_state"));
            assertEquals(0, count(db, "sync_outbox"));
            Cursor state = db.rawQuery(
                    "SELECT id, last_pulled_at, last_pulled_id, full_resync_required FROM sync_state",
                    null);
            try {
                assertTrue(state.moveToFirst());
                assertEquals(1, state.getInt(0));
                assertEquals(0L, state.getLong(1));
                assertEquals("00000000-0000-0000-0000-000000000000", state.getString(2));
                assertEquals(0, state.getInt(3));
            } finally {
                state.close();
            }

            accountUuid = helper.getUuidById("account", 1);
            assertNotNull(accountUuid);
            assertEquals(36, accountUuid.length());
            assertNotNull(helper.getUuidById("user_classification_rules", 1));

            Cursor row = helper.getRowByUuid("account", accountUuid);
            try {
                assertNotNull(row);
                assertTrue(row.moveToFirst());
                assertEquals("Cash", row.getString(row.getColumnIndexOrThrow("name")));
            } finally {
                if (row != null) {
                    row.close();
                }
            }
        } finally {
            db.close();
            helper.close();
        }

        // Reopening must not run the migration again or regenerate UUIDs.
        DB reopened = new DB(context);
        SQLiteDatabase db2 = reopened.getWritableDatabase();
        try {
            assertEquals(13, db2.getVersion());
            assertEquals(1, count(db2, "sync_state"));
            assertEquals(accountUuid, reopened.getUuidById("account", 1));
        } finally {
            db2.close();
            reopened.close();
        }
    }

    private void createV12Database() {
        File path = context.getDatabasePath(DB.DB_NAME);
        File parent = path.getParentFile();
        if (parent != null) {
            parent.mkdirs();
        }

        SQLiteDatabase db = SQLiteDatabase.openOrCreateDatabase(path, null);
        try {
            db.beginTransaction();
            try {
                db.execSQL("CREATE TABLE account (" +
                        "id INTEGER PRIMARY KEY AUTOINCREMENT, " +
                        "name TEXT NOT NULL, " +
                        "balance REAL NOT NULL DEFAULT 0, " +
                        "type TEXT NOT NULL, " +
                        "description TEXT, " +
                        "color TEXT, " +
                        "credit_limit REAL DEFAULT 0, " +
                        "sort_order INTEGER DEFAULT 0)");
                db.execSQL("CREATE TABLE tx (" +
                        "id INTEGER PRIMARY KEY AUTOINCREMENT, " +
                        "amount REAL NOT NULL, " +
                        "type TEXT NOT NULL, " +
                        "category TEXT NOT NULL, " +
                        "note TEXT, " +
                        "date INTEGER NOT NULL, " +
                        "account_id INTEGER, " +
                        "target_account_id INTEGER DEFAULT 0, " +
                        "recurring_id INTEGER, " +
                        "is_recurring INTEGER DEFAULT 0, " +
                        "spending_type TEXT DEFAULT 'necessary')");
                db.execSQL("CREATE TABLE goal (" +
                        "id INTEGER PRIMARY KEY CHECK(id=1), " +
                        "name TEXT, " +
                        "target REAL, " +
                        "saved REAL, " +
                        "target_date INTEGER DEFAULT 0)");
                db.execSQL("CREATE TABLE goals (" +
                        "id INTEGER PRIMARY KEY AUTOINCREMENT, " +
                        "name TEXT NOT NULL, " +
                        "target_amount REAL NOT NULL, " +
                        "saved_amount REAL NOT NULL DEFAULT 0, " +
                        "target_date INTEGER DEFAULT 0, " +
                        "description TEXT, " +
                        "icon TEXT, " +
                        "is_enabled INTEGER DEFAULT 1, " +
                        "include_in_total INTEGER DEFAULT 0, " +
                        "is_completed INTEGER DEFAULT 0, " +
                        "created_date INTEGER DEFAULT 0, " +
                        "priority TEXT DEFAULT 'medium', " +
                        "status TEXT DEFAULT 'active')");
                db.execSQL("CREATE TABLE favorite_tx (" +
                        "id INTEGER PRIMARY KEY AUTOINCREMENT, " +
                        "name TEXT NOT NULL, " +
                        "amount REAL NOT NULL, " +
                        "type TEXT NOT NULL, " +
                        "category TEXT NOT NULL, " +
                        "account_id INTEGER NOT NULL, " +
                        "note TEXT, " +
                        "spending_type TEXT DEFAULT 'necessary')");
                db.execSQL("CREATE TABLE recurring_tx (" +
                        "id INTEGER PRIMARY KEY AUTOINCREMENT, " +
                        "amount REAL NOT NULL, " +
                        "type TEXT NOT NULL, " +
                        "category TEXT NOT NULL, " +
                        "note TEXT, " +
                        "account_id INTEGER NOT NULL, " +
                        "frequency TEXT NOT NULL, " +
                        "start_date INTEGER NOT NULL, " +
                        "end_date INTEGER DEFAULT 0, " +
                        "next_date INTEGER NOT NULL, " +
                        "last_date INTEGER DEFAULT 0, " +
                        "is_active INTEGER NOT NULL DEFAULT 1)");
                db.execSQL("CREATE TABLE budget (" +
                        "id INTEGER PRIMARY KEY AUTOINCREMENT, " +
                        "category TEXT NOT NULL, " +
                        "limit_amount REAL NOT NULL, " +
                        "account_id INTEGER DEFAULT 0, " +
                        "is_enabled INTEGER NOT NULL DEFAULT 1, " +
                        "alert_threshold INTEGER DEFAULT 80)");
                db.execSQL("CREATE TABLE user_classification_rules (" +
                        "category TEXT PRIMARY KEY, " +
                        "spending_type TEXT NOT NULL)");
                db.execSQL("CREATE TABLE debts (" +
                        "id INTEGER PRIMARY KEY AUTOINCREMENT, " +
                        "person_name TEXT NOT NULL, " +
                        "type TEXT NOT NULL, " +
                        "original_amount REAL NOT NULL, " +
                        "remaining_amount REAL NOT NULL, " +
                        "description TEXT, " +
                        "created_date INTEGER NOT NULL, " +
                        "status TEXT DEFAULT 'active')");
                db.execSQL("CREATE TABLE debt_repayments (" +
                        "id INTEGER PRIMARY KEY AUTOINCREMENT, " +
                        "debt_id INTEGER NOT NULL, " +
                        "amount REAL NOT NULL, " +
                        "date INTEGER NOT NULL, " +
                        "account_id INTEGER NOT NULL, " +
                        "tx_id INTEGER DEFAULT 0)");

                db.execSQL("INSERT INTO account (id, name, balance, type, description, color, credit_limit, sort_order) " +
                        "VALUES (1, 'Cash', 1000, 'Наличные', NULL, '#2563EB', 0, 0)");
                db.execSQL("INSERT INTO tx (id, amount, type, category, note, date, account_id, target_account_id, " +
                        "recurring_id, is_recurring, spending_type) " +
                        "VALUES (1, 500, 'expense', 'Еда', NULL, 1000, 1, 0, NULL, 0, 'necessary')");
                db.execSQL("INSERT INTO tx (id, amount, type, category, note, date, account_id, target_account_id, " +
                        "recurring_id, is_recurring, spending_type) " +
                        "VALUES (2, 2000, 'income', 'Зарплата', NULL, 2000, 1, 0, NULL, 0, 'necessary')");
                db.execSQL("INSERT INTO goal (id, name, target, saved, target_date) " +
                        "VALUES (1, 'Legacy', 1000, 100, 0)");
                db.execSQL("INSERT INTO goals (id, name, target_amount, saved_amount, target_date, description, " +
                        "icon, is_enabled, include_in_total, is_completed, created_date, priority, status) " +
                        "VALUES (1, 'Trip', 5000, 1000, 0, NULL, NULL, 1, 0, 0, 1000, 'medium', 'active')");
                db.execSQL("INSERT INTO favorite_tx (id, name, amount, type, category, account_id, note, spending_type) " +
                        "VALUES (1, 'Coffee', 300, 'expense', 'Еда', 1, NULL, 'necessary')");
                db.execSQL("INSERT INTO recurring_tx (id, amount, type, category, note, account_id, frequency, " +
                        "start_date, end_date, next_date, last_date, is_active) " +
                        "VALUES (1, 1000, 'expense', 'Жильё', NULL, 1, 'Ежемесячно', 1000, 0, 2000, 0, 1)");
                db.execSQL("INSERT INTO budget (id, category, limit_amount, account_id, is_enabled, alert_threshold) " +
                        "VALUES (1, 'Еда', 5000, 0, 1, 80)");
                db.execSQL("INSERT INTO user_classification_rules (category, spending_type) " +
                        "VALUES ('Еда', 'necessary')");
                db.execSQL("INSERT INTO debts (id, person_name, type, original_amount, remaining_amount, " +
                        "description, created_date, status) " +
                        "VALUES (1, 'Alice', 'I_OWE', 1000, 1000, NULL, 1000, 'active')");
                db.execSQL("INSERT INTO debt_repayments (id, debt_id, amount, date, account_id, tx_id) " +
                        "VALUES (1, 1, 100, 1000, 1, 1)");

                db.setTransactionSuccessful();
            } finally {
                db.endTransaction();
            }
            db.setVersion(12);
        } finally {
            db.close();
        }
    }

    private static String[] syncTables() {
        return new String[]{
                "account", "tx", "goal", "goals", "favorite_tx", "recurring_tx",
                "budget", "user_classification_rules", "debts", "debt_repayments"
        };
    }

    private static int count(SQLiteDatabase db, String table) {
        Cursor cursor = db.rawQuery("SELECT COUNT(*) FROM " + table, null);
        try {
            return cursor.moveToFirst() ? cursor.getInt(0) : 0;
        } finally {
            cursor.close();
        }
    }

    private static int invalidSyncRows(SQLiteDatabase db, String table) {
        Cursor cursor = db.rawQuery(
                "SELECT COUNT(*) FROM " + table +
                        " WHERE uuid IS NULL OR TRIM(uuid) = '' OR LENGTH(TRIM(uuid)) <> 36" +
                        " OR updated_at <= 0 OR revision <> 1",
                null);
        try {
            return cursor.moveToFirst() ? cursor.getInt(0) : 0;
        } finally {
            cursor.close();
        }
    }

    private static boolean tableExists(SQLiteDatabase db, String table) {
        Cursor cursor = db.rawQuery(
                "SELECT name FROM sqlite_master WHERE type = 'table' AND name = ?",
                new String[]{table});
        try {
            return cursor.moveToFirst();
        } finally {
            cursor.close();
        }
    }

    private static boolean indexExists(SQLiteDatabase db, String index) {
        Cursor cursor = db.rawQuery(
                "SELECT name FROM sqlite_master WHERE type = 'index' AND name = ?",
                new String[]{index});
        try {
            return cursor.moveToFirst();
        } finally {
            cursor.close();
        }
    }
}
