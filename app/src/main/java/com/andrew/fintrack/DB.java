package com.andrew.fintrack;

import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;
import android.os.Build;
import android.util.Log;

import androidx.core.app.NotificationCompat;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

public class DB extends SQLiteOpenHelper {
    public static final String DB_NAME = "fintrack.db";
    public static final int DB_VERSION = 15;

    private final Context appContext;

    public static final String SQL_EXPENSE_CONDITION =
            "((tx.type = 'expense' AND (tx.account_id IS NULL OR tx.account_id NOT IN (SELECT id FROM account WHERE type IN ('Кредитная карта', 'CREDIT_CARD')))) " +
            "OR tx.type = 'credit_payment' " +
            "OR (tx.type = 'transfer' AND tx.target_account_id IN (SELECT id FROM account WHERE type IN ('Кредитная карта', 'CREDIT_CARD'))))";

    public static final String[] EXPENSES = {
            "Еда", "Продукты", "Транспорт", "Такси", "Жильё",
            "Подписки", "Покупки", "Развлечения", "Здоровье", "Образование", "Кредитная карта", "Другое"
    };

    public static final String[] INCOMES = {
            "Зарплата", "Стипендия", "Подработка", "Подарок", "Возврат", "Другое"
    };

    public static final String[] ACCOUNT_TYPES = {
            "Банковский счёт", "Карта", "Кредитная карта", "Наличные", "Сбережения", "Другое"
    };

    public static final String[] FREQUENCIES = {
            "Ежемесячно", "Еженедельно", "Ежедневно", "Ежегодно"
    };

    public static final String[] SPENDING_TYPES = {
            "Необходимые", "Желания", "Импульсивные", "Регулярные"
    };

    public static boolean isExpenseForAnalytics(String type, Account account, Account targetAccount) {
        if ("credit_payment".equalsIgnoreCase(type)) {
            return true;
        }
        if ("transfer".equalsIgnoreCase(type)) {
            return targetAccount != null && targetAccount.isCreditCard();
        }
        if ("expense".equalsIgnoreCase(type)) {
            return account == null || !account.isCreditCard();
        }
        return false;
    }

    public static class BalancePoint {
        private final long dateTimestamp;
        private final String dateLabel;
        private final double balance;

        public BalancePoint(long dateTimestamp, String dateLabel, double balance) {
            this.dateTimestamp = dateTimestamp;
            this.dateLabel = dateLabel;
            this.balance = balance;
        }

        public long getDateTimestamp() {
            return dateTimestamp;
        }

        public String getDateLabel() {
            return dateLabel;
        }

        public double getBalance() {
            return balance;
        }
    }

    public DB(Context context) {
        super(context, DB_NAME, null, DB_VERSION);
        Context app = context.getApplicationContext();
        this.appContext = app != null ? app : context;
    }

    @Override
    public void onCreate(SQLiteDatabase db) {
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
                "created_at INTEGER NOT NULL DEFAULT 0, " +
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

        createCategoriesTable(db);

        // Insert default account
        ContentValues v = new ContentValues();
        v.put("name", "Основной счёт");
        v.put("balance", 0.0);
        v.put("type", "Банковский счёт");
        v.put("description", "Основной счёт по умолчанию");
        v.put("color", "#2563EB");
        v.put("credit_limit", 0.0);
        v.put("sort_order", 0);
        db.insert("account", null, v);

        migrateToV13Internal(db);
        seedDefaultCategories(db);
    }

    @Override
    public void onOpen(SQLiteDatabase db) {
        super.onOpen(db);
        repairDatabaseState(db);
    }

    public void repairDatabaseState(SQLiteDatabase db) {
        if (db == null || db.isReadOnly()) return;
        db.beginTransaction();
        try {
            ensureColumnsExist(db);

            // Fix any credit card balance (debt) < 0 -> clamp balance to 0
            db.execSQL("UPDATE account SET balance = 0 WHERE type IN ('Кредитная карта', 'CREDIT_CARD') AND balance < 0");

            // Fix any invalid tx records where account_id = target_account_id
            db.execSQL("UPDATE tx SET target_account_id = 0 WHERE account_id = target_account_id AND target_account_id > 0");

            // Fix any null or empty tx types
            db.execSQL("UPDATE tx SET type = 'expense' WHERE type IS NULL OR TRIM(type) = ''");

            db.setTransactionSuccessful();
        } catch (Exception ignored) {
        } finally {
            db.endTransaction();
        }
    }

    private void ensureColumnsExist(SQLiteDatabase db) {
        try {
            Cursor cAcc = db.rawQuery("PRAGMA table_info(account)", null);
            boolean hasCreditLimit = false;
            boolean hasSortOrder = false;
            while (cAcc.moveToNext()) {
                String col = cAcc.getString(1);
                if ("credit_limit".equalsIgnoreCase(col)) hasCreditLimit = true;
                if ("sort_order".equalsIgnoreCase(col)) hasSortOrder = true;
            }
            cAcc.close();

            if (!hasCreditLimit) {
                db.execSQL("ALTER TABLE account ADD COLUMN credit_limit REAL DEFAULT 0");
            }
            if (!hasSortOrder) {
                db.execSQL("ALTER TABLE account ADD COLUMN sort_order INTEGER DEFAULT 0");
            }

            Cursor cTx = db.rawQuery("PRAGMA table_info(tx)", null);
            boolean hasTargetAccountId = false;
            while (cTx.moveToNext()) {
                if ("target_account_id".equalsIgnoreCase(cTx.getString(1))) {
                    hasTargetAccountId = true;
                    break;
                }
            }
            cTx.close();

            if (!hasTargetAccountId) {
                db.execSQL("ALTER TABLE tx ADD COLUMN target_account_id INTEGER DEFAULT 0");
            }

            ensureTransactionCreatedAt(db);

            db.execSQL("CREATE TABLE IF NOT EXISTS debts (" +
                    "id INTEGER PRIMARY KEY AUTOINCREMENT, " +
                    "person_name TEXT NOT NULL, " +
                    "type TEXT NOT NULL, " +
                    "original_amount REAL NOT NULL, " +
                    "remaining_amount REAL NOT NULL, " +
                    "description TEXT, " +
                    "created_date INTEGER NOT NULL, " +
                    "status TEXT DEFAULT 'active')");

            db.execSQL("CREATE TABLE IF NOT EXISTS debt_repayments (" +
                    "id INTEGER PRIMARY KEY AUTOINCREMENT, " +
                    "debt_id INTEGER NOT NULL, " +
                    "amount REAL NOT NULL, " +
                    "date INTEGER NOT NULL, " +
                    "account_id INTEGER NOT NULL, " +
                    "tx_id INTEGER DEFAULT 0)");
        } catch (Exception ignored) {
        }
    }

    @Override
    public void onUpgrade(SQLiteDatabase db, int oldVersion, int newVersion) {
        if (oldVersion < 2) {
            db.execSQL("CREATE TABLE IF NOT EXISTS account (" +
                    "id INTEGER PRIMARY KEY AUTOINCREMENT, " +
                    "name TEXT NOT NULL, " +
                    "balance REAL NOT NULL DEFAULT 0, " +
                    "type TEXT NOT NULL, " +
                    "description TEXT, " +
                    "color TEXT)");

            Cursor c = db.rawQuery("PRAGMA table_info(tx)", null);
            boolean hasAccountId = false;
            while (c.moveToNext()) {
                if ("account_id".equalsIgnoreCase(c.getString(1))) {
                    hasAccountId = true;
                    break;
                }
            }
            c.close();

            if (!hasAccountId) {
                db.execSQL("ALTER TABLE tx ADD COLUMN account_id INTEGER");
            }

            Cursor accCursor = db.rawQuery("SELECT id FROM account LIMIT 1", null);
            long defaultAccountId;
            if (accCursor.moveToFirst()) {
                defaultAccountId = accCursor.getLong(0);
            } else {
                Cursor incCursor = db.rawQuery("SELECT COALESCE(SUM(amount), 0) FROM tx WHERE type='income'", null);
                incCursor.moveToFirst();
                double inc = incCursor.getDouble(0);
                incCursor.close();

                Cursor expCursor = db.rawQuery("SELECT COALESCE(SUM(amount), 0) FROM tx WHERE type='expense'", null);
                expCursor.moveToFirst();
                double exp = expCursor.getDouble(0);
                expCursor.close();

                ContentValues v = new ContentValues();
                v.put("name", "Основной счёт");
                v.put("balance", inc - exp);
                v.put("type", "Банковский счёт");
                v.put("description", "Основной счёт по умолчанию");
                v.put("color", "#2563EB");
                defaultAccountId = db.insert("account", null, v);
            }
            accCursor.close();

            db.execSQL("UPDATE tx SET account_id = " + defaultAccountId +
                    " WHERE account_id IS NULL OR account_id = 0");
        }

        if (oldVersion < 3) {
            db.execSQL("CREATE TABLE IF NOT EXISTS recurring_tx (" +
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

            Cursor c = db.rawQuery("PRAGMA table_info(tx)", null);
            boolean hasRecurringId = false;
            boolean hasIsRecurring = false;
            while (c.moveToNext()) {
                String colName = c.getString(1);
                if ("recurring_id".equalsIgnoreCase(colName)) hasRecurringId = true;
                if ("is_recurring".equalsIgnoreCase(colName)) hasIsRecurring = true;
            }
            c.close();

            if (!hasRecurringId) {
                db.execSQL("ALTER TABLE tx ADD COLUMN recurring_id INTEGER");
            }
            if (!hasIsRecurring) {
                db.execSQL("ALTER TABLE tx ADD COLUMN is_recurring INTEGER DEFAULT 0");
            }
        }

        if (oldVersion < 4) {
            db.execSQL("CREATE TABLE IF NOT EXISTS budget (" +
                    "id INTEGER PRIMARY KEY AUTOINCREMENT, " +
                    "category TEXT NOT NULL, " +
                    "limit_amount REAL NOT NULL, " +
                    "account_id INTEGER DEFAULT 0, " +
                    "is_enabled INTEGER NOT NULL DEFAULT 1, " +
                    "alert_threshold INTEGER DEFAULT 80)");
        }

        if (oldVersion < 5) {
            Cursor c = db.rawQuery("PRAGMA table_info(goal)", null);
            boolean hasTargetDate = false;
            while (c.moveToNext()) {
                if ("target_date".equalsIgnoreCase(c.getString(1))) {
                    hasTargetDate = true;
                    break;
                }
            }
            c.close();

            if (!hasTargetDate) {
                db.execSQL("ALTER TABLE goal ADD COLUMN target_date INTEGER DEFAULT 0");
            }
        }

        if (oldVersion < 6) {
            Cursor c = db.rawQuery("PRAGMA table_info(tx)", null);
            boolean hasSpendingType = false;
            while (c.moveToNext()) {
                if ("spending_type".equalsIgnoreCase(c.getString(1))) {
                    hasSpendingType = true;
                    break;
                }
            }
            c.close();

            if (!hasSpendingType) {
                db.execSQL("ALTER TABLE tx ADD COLUMN spending_type TEXT DEFAULT 'necessary'");
            }

            db.execSQL("CREATE TABLE IF NOT EXISTS user_classification_rules (" +
                    "category TEXT PRIMARY KEY, " +
                    "spending_type TEXT NOT NULL)");
        }

        if (oldVersion < 7) {
            db.execSQL("CREATE TABLE IF NOT EXISTS goals (" +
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
        }

        if (oldVersion < 8) {
            Cursor c = db.rawQuery("PRAGMA table_info(goals)", null);
            boolean hasPriority = false;
            boolean hasStatus = false;
            while (c.moveToNext()) {
                String col = c.getString(1);
                if ("priority".equalsIgnoreCase(col)) hasPriority = true;
                if ("status".equalsIgnoreCase(col)) hasStatus = true;
            }
            c.close();

            if (!hasPriority) {
                db.execSQL("ALTER TABLE goals ADD COLUMN priority TEXT DEFAULT 'medium'");
            }
            if (!hasStatus) {
                db.execSQL("ALTER TABLE goals ADD COLUMN status TEXT DEFAULT 'active'");
            }
        }

        if (oldVersion < 9) {
            db.execSQL("CREATE TABLE IF NOT EXISTS favorite_tx (" +
                    "id INTEGER PRIMARY KEY AUTOINCREMENT, " +
                    "name TEXT NOT NULL, " +
                    "amount REAL NOT NULL, " +
                    "type TEXT NOT NULL, " +
                    "category TEXT NOT NULL, " +
                    "account_id INTEGER NOT NULL, " +
                    "note TEXT, " +
                    "spending_type TEXT DEFAULT 'necessary')");
        }

        if (oldVersion < 10) {
            Cursor cAcc = db.rawQuery("PRAGMA table_info(account)", null);
            boolean hasCreditLimit = false;
            while (cAcc.moveToNext()) {
                if ("credit_limit".equalsIgnoreCase(cAcc.getString(1))) {
                    hasCreditLimit = true;
                    break;
                }
            }
            cAcc.close();

            if (!hasCreditLimit) {
                db.execSQL("ALTER TABLE account ADD COLUMN credit_limit REAL DEFAULT 0");
            }

            Cursor cTx = db.rawQuery("PRAGMA table_info(tx)", null);
            boolean hasTargetAccountId = false;
            while (cTx.moveToNext()) {
                if ("target_account_id".equalsIgnoreCase(cTx.getString(1))) {
                    hasTargetAccountId = true;
                    break;
                }
            }
            cTx.close();

            if (!hasTargetAccountId) {
                db.execSQL("ALTER TABLE tx ADD COLUMN target_account_id INTEGER DEFAULT 0");
            }
        }

        if (oldVersion < 11) {
            Cursor cAcc = db.rawQuery("PRAGMA table_info(account)", null);
            boolean hasSortOrder = false;
            while (cAcc.moveToNext()) {
                if ("sort_order".equalsIgnoreCase(cAcc.getString(1))) {
                    hasSortOrder = true;
                    break;
                }
            }
            cAcc.close();

            if (!hasSortOrder) {
                db.execSQL("ALTER TABLE account ADD COLUMN sort_order INTEGER DEFAULT 0");
            }
        }

        if (oldVersion < 12) {
            db.execSQL("CREATE TABLE IF NOT EXISTS debts (" +
                    "id INTEGER PRIMARY KEY AUTOINCREMENT, " +
                    "person_name TEXT NOT NULL, " +
                    "type TEXT NOT NULL, " +
                    "original_amount REAL NOT NULL, " +
                    "remaining_amount REAL NOT NULL, " +
                    "description TEXT, " +
                    "created_date INTEGER NOT NULL, " +
                    "status TEXT DEFAULT 'active')");

            db.execSQL("CREATE TABLE IF NOT EXISTS debt_repayments (" +
                    "id INTEGER PRIMARY KEY AUTOINCREMENT, " +
                    "debt_id INTEGER NOT NULL, " +
                    "amount REAL NOT NULL, " +
                    "date INTEGER NOT NULL, " +
                    "account_id INTEGER NOT NULL, " +
                    "tx_id INTEGER DEFAULT 0)");
        }

        if (oldVersion < 13) {
            db.beginTransaction();
            try {
                migrateToV13Internal(db);
                db.setTransactionSuccessful();
            } finally {
                db.endTransaction();
            }
        }

        if (oldVersion < 14) {
            ensureTransactionCreatedAt(db);
        }

        if (oldVersion < 15) {
            createCategoriesTable(db);
            seedDefaultCategories(db);
        }
    }

    /**
     * Adds the local transaction creation timestamp used as the ordering
     * tiebreaker (date DESC, created_at DESC). Existing rows fall back to the
     * operation date because the original creation time was never stored.
     */
    private void ensureTransactionCreatedAt(SQLiteDatabase db) {
        if (!tableExists(db, "tx") || tableColumns(db, "tx").contains("created_at")) {
            return;
        }
        db.execSQL("ALTER TABLE tx ADD COLUMN created_at INTEGER NOT NULL DEFAULT 0");
        db.execSQL("UPDATE tx SET created_at = date WHERE created_at = 0");
    }

    // --- SYNC SCHEMA / OUTBOX (DB v13) ---

    private static final String SYNC_ZERO_UUID = "00000000-0000-0000-0000-000000000000";

    private static final String[] SYNC_TABLES = {
            "account",
            "tx",
            "goal",
            "goals",
            "favorite_tx",
            "recurring_tx",
            "budget",
            "user_classification_rules",
            "debts",
            "debt_repayments",
            "categories"
    };

    /**
     * Adds sync columns/tables and backfills every existing row. Callers must
     * run this inside a transaction (onCreate/onUpgrade already are).
     */
    private void migrateToV13Internal(SQLiteDatabase db) {
        long now = System.currentTimeMillis();

        for (String table : SYNC_TABLES) {
            if (!tableExists(db, table)) {
                continue;
            }
            ensureSyncColumns(db, table);
            backfillSyncColumns(db, table, now);
        }

        db.execSQL("CREATE TABLE IF NOT EXISTS sync_outbox (" +
                "id INTEGER PRIMARY KEY AUTOINCREMENT, " +
                "operation_id TEXT NOT NULL UNIQUE, " +
                "entity TEXT NOT NULL, " +
                "action TEXT NOT NULL, " +
                "payload TEXT NOT NULL, " +
                "base_revision INTEGER, " +
                "client_updated_at INTEGER NOT NULL, " +
                "retry_count INTEGER NOT NULL DEFAULT 0, " +
                "last_error TEXT, " +
                "created_at INTEGER NOT NULL)");
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_sync_outbox_created_at ON sync_outbox(created_at)");
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_sync_outbox_retry_count ON sync_outbox(retry_count)");

        db.execSQL("CREATE TABLE IF NOT EXISTS sync_state (" +
                "id INTEGER PRIMARY KEY CHECK (id = 1), " +
                "last_pulled_at INTEGER NOT NULL DEFAULT 0, " +
                "last_pulled_id TEXT NOT NULL DEFAULT '" + SYNC_ZERO_UUID + "', " +
                "full_resync_required INTEGER NOT NULL DEFAULT 0, " +
                "updated_at INTEGER NOT NULL)");

        ContentValues state = new ContentValues();
        state.put("id", 1);
        state.put("last_pulled_at", 0L);
        state.put("last_pulled_id", SYNC_ZERO_UUID);
        state.put("full_resync_required", 0);
        state.put("updated_at", now);
        db.insertWithOnConflict("sync_state", null, state, SQLiteDatabase.CONFLICT_IGNORE);
    }

    private void ensureSyncColumns(SQLiteDatabase db, String table) {
        Set<String> columns = tableColumns(db, table);
        if (!columns.contains("uuid")) {
            db.execSQL("ALTER TABLE " + table + " ADD COLUMN uuid TEXT");
        }
        if (!columns.contains("updated_at")) {
            db.execSQL("ALTER TABLE " + table + " ADD COLUMN updated_at INTEGER NOT NULL DEFAULT 0");
        }
        if (!columns.contains("deleted_at")) {
            db.execSQL("ALTER TABLE " + table + " ADD COLUMN deleted_at INTEGER");
        }
        if (!columns.contains("revision")) {
            db.execSQL("ALTER TABLE " + table + " ADD COLUMN revision INTEGER NOT NULL DEFAULT 1");
        }
        if (!columns.contains("device_id")) {
            db.execSQL("ALTER TABLE " + table + " ADD COLUMN device_id TEXT");
        }
        db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS idx_" + table + "_uuid ON " + table + "(uuid)");
    }

    private void backfillSyncColumns(SQLiteDatabase db, String table, long now) {
        String keyColumn = rowKeyColumn(table);
        List<Long> ids = new ArrayList<>();
        List<String> uuids = new ArrayList<>();

        Cursor cursor = db.rawQuery("SELECT " + keyColumn + ", uuid FROM " + table, null);
        try {
            while (cursor.moveToNext()) {
                ids.add(cursor.getLong(0));
                uuids.add(cursor.getString(1));
            }
        } finally {
            cursor.close();
        }

        for (int i = 0; i < ids.size(); i++) {
            String uuid = uuids.get(i);
            if (uuid == null || uuid.trim().isEmpty()) {
                uuid = UUID.randomUUID().toString();
            }
            ContentValues values = new ContentValues();
            values.put("uuid", uuid);
            values.put("updated_at", now);
            values.put("revision", 1);
            db.update(table, values, keyColumn + " = ?", new String[]{String.valueOf(ids.get(i))});
        }
    }

    private static String rowKeyColumn(String table) {
        return "user_classification_rules".equals(table) ? "rowid" : "id";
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

    private static Set<String> tableColumns(SQLiteDatabase db, String table) {
        Set<String> columns = new HashSet<>();
        Cursor cursor = db.rawQuery("PRAGMA table_info(" + table + ")", null);
        try {
            while (cursor.moveToNext()) {
                columns.add(cursor.getString(1));
            }
        } finally {
            cursor.close();
        }
        return columns;
    }

    private static String requireSyncTable(String table) {
        for (String known : SYNC_TABLES) {
            if (known.equals(table)) {
                return table;
            }
        }
        throw new IllegalArgumentException("Unknown sync table: " + table);
    }

    /**
     * Returns the sync UUID for a row of a whitelisted table, or null.
     */
    public String getUuidById(String table, long id) {
        String safeTable = requireSyncTable(table);
        String keyColumn = rowKeyColumn(safeTable);
        Cursor cursor = getReadableDatabase().rawQuery(
                "SELECT uuid FROM " + safeTable + " WHERE " + keyColumn + " = ? LIMIT 1",
                new String[]{String.valueOf(id)});
        try {
            return cursor.moveToFirst() ? cursor.getString(0) : null;
        } finally {
            cursor.close();
        }
    }

    /**
     * Returns a cursor for the row with the given sync UUID. Caller closes it.
     */
    public Cursor getRowByUuid(String table, String uuid) {
        String safeTable = requireSyncTable(table);
        if (uuid == null || uuid.trim().isEmpty()) {
            return null;
        }
        return getReadableDatabase().rawQuery(
                "SELECT * FROM " + safeTable + " WHERE uuid = ? LIMIT 1",
                new String[]{uuid});
    }

    /**
     * Enqueues a sync operation. Call inside withTransaction() to make it
     * atomic with the actual data change.
     */
    public long enqueueOutbox(String entity, String action, String payloadJson,
                              Integer baseRevision, String operationId) {
        if (entity == null || entity.trim().isEmpty()) {
            throw new IllegalArgumentException("entity is required");
        }
        if (action == null || action.trim().isEmpty()) {
            throw new IllegalArgumentException("action is required");
        }
        String operation = operationId;
        if (operation == null || operation.trim().isEmpty()) {
            operation = UUID.randomUUID().toString();
        }
        long now = System.currentTimeMillis();

        ContentValues values = new ContentValues();
        values.put("operation_id", operation);
        values.put("entity", entity);
        values.put("action", action);
        values.put("payload", payloadJson == null ? "{}" : payloadJson);
        if (baseRevision == null) {
            values.putNull("base_revision");
        } else {
            values.put("base_revision", baseRevision);
        }
        values.put("client_updated_at", now);
        values.put("retry_count", 0);
        values.put("created_at", now);
        long rowId = getWritableDatabase().insertOrThrow("sync_outbox", null, values);
        Log.d("SyncOutbox", "enqueued id=" + rowId + " entity=" + entity + " action=" + action
                + " operation_id=" + operation + " payload=" + payloadJson);
        return rowId;
    }

    /**
     * Returns a batch of pending outbox rows ordered by creation. Caller closes it.
     */
    public Cursor getPendingOutbox(int limit) {
        int safeLimit = limit <= 0 ? 100 : limit;
        return getReadableDatabase().rawQuery(
                "SELECT id, operation_id, entity, action, payload, base_revision, " +
                        "client_updated_at, retry_count, last_error, created_at " +
                        "FROM sync_outbox ORDER BY created_at ASC, id ASC LIMIT ?",
                new String[]{String.valueOf(safeLimit)});
    }

    public void deleteOutbox(long id) {
        getWritableDatabase().delete("sync_outbox", "id = ?", new String[]{String.valueOf(id)});
    }

    /** Total number of pending outbox operations. */
    public int getOutboxCount() {
        Cursor cursor = getReadableDatabase().rawQuery(
                "SELECT COUNT(*) FROM sync_outbox", null);
        try {
            return cursor.moveToFirst() ? cursor.getInt(0) : 0;
        } finally {
            cursor.close();
        }
    }

    /**
     * Removes every pending outbox operation. Used by the sync status screen
     * after an explicit user confirmation; the schema is not changed.
     */
    public void clearOutbox() {
        getWritableDatabase().delete("sync_outbox", null, null);
    }

    public void updateOutboxRetry(long id, String error) {
        getWritableDatabase().execSQL(
                "UPDATE sync_outbox SET retry_count = retry_count + 1, last_error = ? WHERE id = ?",
                new Object[]{error, id});
    }

    /**
     * Returns the single sync_state row. Caller closes the cursor.
     */
    public Cursor getSyncState() {
        return getReadableDatabase().rawQuery("SELECT * FROM sync_state WHERE id = 1", null);
    }

    public void updateSyncState(long lastPulledAt, String lastPulledId, boolean fullResync) {
        String pulledId = lastPulledId;
        if (pulledId == null || pulledId.trim().isEmpty()) {
            pulledId = SYNC_ZERO_UUID;
        }
        ContentValues values = new ContentValues();
        values.put("last_pulled_at", lastPulledAt);
        values.put("last_pulled_id", pulledId);
        values.put("full_resync_required", fullResync ? 1 : 0);
        values.put("updated_at", System.currentTimeMillis());
        getWritableDatabase().update("sync_state", values, "id = 1", null);
    }

    public void setFullResyncRequired(boolean required) {
        ContentValues values = new ContentValues();
        values.put("full_resync_required", required ? 1 : 0);
        values.put("updated_at", System.currentTimeMillis());
        getWritableDatabase().update("sync_state", values, "id = 1", null);
    }

    /**
     * Runs an action atomically. If a transaction is already open, joins it.
     */
    public void withTransaction(Runnable action) {
        if (action == null) {
            return;
        }
        SQLiteDatabase db = getWritableDatabase();
        if (db.inTransaction()) {
            action.run();
            return;
        }
        db.beginTransaction();
        try {
            action.run();
            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }
    }

    /** Stamps sync metadata on a freshly inserted local row. */
    public void setSyncIdentity(String table, long id, String uuid, String deviceId) {
        setSyncIdentityByKey(table, rowKeyColumn(requireSyncTable(table)), id, uuid, deviceId);
    }

    /** Stamps sync metadata using an arbitrary unique key (e.g. category). */
    public void setSyncIdentityByKey(String table, String keyColumn, Object keyValue, String uuid, String deviceId) {
        String safeTable = requireSyncTable(table);
        ContentValues values = new ContentValues();
        values.put("uuid", uuid);
        values.put("updated_at", System.currentTimeMillis());
        values.put("revision", 1);
        values.put("device_id", deviceId);
        getWritableDatabase().update(safeTable, values, keyColumn + " = ?", new String[]{String.valueOf(keyValue)});
    }

    public int getRevisionById(String table, long id) {
        String safeTable = requireSyncTable(table);
        String keyColumn = rowKeyColumn(safeTable);
        Cursor cursor = getReadableDatabase().rawQuery(
                "SELECT revision FROM " + safeTable + " WHERE " + keyColumn + " = ? LIMIT 1",
                new String[]{String.valueOf(id)});
        try {
            return cursor.moveToFirst() ? cursor.getInt(0) : 0;
        } finally {
            cursor.close();
        }
    }

    public long getLocalIdByUuid(String table, String uuid) {
        String safeTable = requireSyncTable(table);
        if (uuid == null || uuid.trim().isEmpty()) {
            return -1;
        }
        String keyColumn = rowKeyColumn(safeTable);
        Cursor cursor = getReadableDatabase().rawQuery(
                "SELECT " + keyColumn + " FROM " + safeTable + " WHERE uuid = ? LIMIT 1",
                new String[]{uuid});
        try {
            return cursor.moveToFirst() ? cursor.getLong(0) : -1;
        } finally {
            cursor.close();
        }
    }

    public long getLocalIdByKey(String table, String keyColumn, String keyValue) {
        String safeTable = requireSyncTable(table);
        Cursor cursor = getReadableDatabase().rawQuery(
                "SELECT " + keyColumn + " FROM " + safeTable + " WHERE " + keyColumn + " = ? LIMIT 1",
                new String[]{keyValue});
        try {
            return cursor.moveToFirst() ? cursor.getLong(0) : -1;
        } finally {
            cursor.close();
        }
    }

    /** Increments revision/updated_at after a local edit. */
    public void touchSyncRow(String table, long id, String deviceId) {
        String safeTable = requireSyncTable(table);
        String keyColumn = rowKeyColumn(safeTable);
        getWritableDatabase().execSQL(
                "UPDATE " + safeTable + " SET revision = revision + 1, updated_at = ?, device_id = ? " +
                        "WHERE " + keyColumn + " = ?",
                new Object[]{System.currentTimeMillis(), deviceId, id});
    }

    /** Inserts or updates a row by its sync UUID. */
    public void upsertByUuid(String table, String uuid, ContentValues values) {
        String safeTable = requireSyncTable(table);
        if (uuid == null || uuid.trim().isEmpty()) {
            throw new IllegalArgumentException("uuid is required");
        }
        values.put("uuid", uuid);
        if (!values.containsKey("updated_at")) {
            values.put("updated_at", System.currentTimeMillis());
        }
        if (!values.containsKey("revision")) {
            values.put("revision", 1);
        }
        int updated = getWritableDatabase().update(safeTable, values, "uuid = ?", new String[]{uuid});
        if (updated == 0) {
            getWritableDatabase().insertOrThrow(safeTable, null, values);
        }
    }

    public void deleteByUuid(String table, String uuid) {
        String safeTable = requireSyncTable(table);
        if (uuid == null || uuid.trim().isEmpty()) {
            return;
        }
        getWritableDatabase().delete(safeTable, "uuid = ?", new String[]{uuid});
    }

    // --- CATEGORIES ---

    private void createCategoriesTable(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE IF NOT EXISTS categories (" +
                "id INTEGER PRIMARY KEY AUTOINCREMENT, " +
                "uuid TEXT, " +
                "name TEXT NOT NULL, " +
                "type TEXT NOT NULL, " +
                "icon TEXT, " +
                "color TEXT, " +
                "sort_order INTEGER DEFAULT 0, " +
                "updated_at INTEGER NOT NULL DEFAULT 0, " +
                "deleted_at INTEGER, " +
                "revision INTEGER NOT NULL DEFAULT 1, " +
                "device_id TEXT)");
        db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS idx_categories_uuid ON categories(uuid)");
        db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS idx_categories_type_name " +
                "ON categories(type, name COLLATE NOCASE) WHERE deleted_at IS NULL");
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_categories_type_order " +
                "ON categories(type, sort_order)");
    }

    /** Seeds base categories once (new DB or v14 -> v15 upgrade). */
    private void seedDefaultCategories(SQLiteDatabase db) {
        long now = System.currentTimeMillis();
        for (CategorySeed.Seed seed : CategorySeed.ALL) {
            ContentValues values = new ContentValues();
            values.put("uuid", seed.uuid);
            values.put("name", seed.name);
            values.put("type", seed.type);
            values.put("icon", seed.icon);
            values.put("color", seed.color);
            values.put("sort_order", seed.sortOrder);
            values.put("updated_at", now);
            values.put("revision", 1);
            db.insertWithOnConflict("categories", null, values, SQLiteDatabase.CONFLICT_IGNORE);
        }
    }

    public List<Category> getCategories(String type) {
        List<Category> result = new ArrayList<>();
        Cursor cursor = getReadableDatabase().rawQuery(
                "SELECT id, uuid, name, type, icon, color, sort_order, updated_at, revision " +
                        "FROM categories WHERE type = ? AND (deleted_at IS NULL OR deleted_at = 0) " +
                        "ORDER BY sort_order ASC, name COLLATE NOCASE ASC",
                new String[]{type});
        try {
            while (cursor.moveToNext()) {
                result.add(readCategory(cursor));
            }
        } finally {
            cursor.close();
        }
        return result;
    }

    public String[] getCategoryNames(String type) {
        List<Category> categories = getCategories(type);
        String[] names = new String[categories.size()];
        for (int i = 0; i < categories.size(); i++) {
            names[i] = categories.get(i).getName();
        }
        return names;
    }

    public Category getCategory(long id) {
        Cursor cursor = getReadableDatabase().rawQuery(
                "SELECT id, uuid, name, type, icon, color, sort_order, updated_at, revision " +
                        "FROM categories WHERE id = ? LIMIT 1",
                new String[]{String.valueOf(id)});
        try {
            return cursor.moveToFirst() ? readCategory(cursor) : null;
        } finally {
            cursor.close();
        }
    }

    private static Category readCategory(Cursor cursor) {
        Category category = new Category();
        category.setId(cursor.getLong(0));
        category.setUuid(cursor.getString(1));
        category.setName(cursor.getString(2));
        category.setType(cursor.getString(3));
        category.setIcon(cursor.getString(4));
        category.setColor(cursor.getString(5));
        category.setSortOrder(cursor.getInt(6));
        category.setUpdatedAt(cursor.getLong(7));
        category.setRevision(cursor.getInt(8));
        return category;
    }

    public long addCategory(String name, String type, String icon, String color, int sortOrder) {
        ContentValues values = new ContentValues();
        values.put("name", name);
        values.put("type", type);
        values.put("icon", icon);
        values.put("color", color);
        values.put("sort_order", sortOrder);
        values.put("updated_at", System.currentTimeMillis());
        values.put("revision", 1);
        return getWritableDatabase().insertOrThrow("categories", null, values);
    }

    public void updateCategory(long id, String name, String icon, String color, int sortOrder) {
        ContentValues values = new ContentValues();
        values.put("name", name);
        values.put("icon", icon);
        values.put("color", color);
        values.put("sort_order", sortOrder);
        getWritableDatabase().update("categories", values, "id = ?",
                new String[]{String.valueOf(id)});
    }

    public void deleteCategory(long id) {
        getWritableDatabase().delete("categories", "id = ?", new String[]{String.valueOf(id)});
    }

    public int getNextCategorySortOrder(String type) {
        Cursor cursor = getReadableDatabase().rawQuery(
                "SELECT COALESCE(MAX(sort_order), -1) + 1 FROM categories WHERE type = ?",
                new String[]{type});
        try {
            return cursor.moveToFirst() ? cursor.getInt(0) : 0;
        } finally {
            cursor.close();
        }
    }

    public boolean categoryNameExists(String type, String name, long excludeId) {
        Cursor cursor = getReadableDatabase().rawQuery(
                "SELECT 1 FROM categories WHERE type = ? AND name COLLATE NOCASE = ? " +
                        "AND (deleted_at IS NULL OR deleted_at = 0) AND id <> ? LIMIT 1",
                new String[]{type, name, String.valueOf(excludeId)});
        try {
            return cursor.moveToFirst();
        } finally {
            cursor.close();
        }
    }

    /** Finds a local category by type/name (case-insensitive), or -1. */
    public long findCategoryIdByNameAndType(String type, String name) {
        Cursor cursor = getReadableDatabase().rawQuery(
                "SELECT id FROM categories WHERE type = ? AND name COLLATE NOCASE = ? " +
                        "AND (deleted_at IS NULL OR deleted_at = 0) LIMIT 1",
                new String[]{type, name});
        try {
            return cursor.moveToFirst() ? cursor.getLong(0) : -1;
        } finally {
            cursor.close();
        }
    }

    // --- FAVORITE TRANSACTIONS TEMPLATES OPERATIONS ---

    public long addFavoriteTransaction(String name, double amount, String type, String category,
                                      long accountId, String note, String spendingType) {
        SQLiteDatabase db = getWritableDatabase();
        ContentValues v = new ContentValues();
        v.put("name", name);
        v.put("amount", amount);
        v.put("type", type);
        v.put("category", category);
        v.put("account_id", accountId);
        v.put("note", note);
        v.put("spending_type", spendingType != null ? spendingType : "Необходимые");
        return db.insert("favorite_tx", null, v);
    }

    public void updateFavoriteTransaction(long id, String name, double amount, String type, String category,
                                         long accountId, String note, String spendingType) {
        SQLiteDatabase db = getWritableDatabase();
        ContentValues v = new ContentValues();
        v.put("name", name);
        v.put("amount", amount);
        v.put("type", type);
        v.put("category", category);
        v.put("account_id", accountId);
        v.put("note", note);
        v.put("spending_type", spendingType != null ? spendingType : "Необходимые");
        db.update("favorite_tx", v, "id=?", new String[]{String.valueOf(id)});
    }

    public void deleteFavoriteTransaction(long id) {
        SQLiteDatabase db = getWritableDatabase();
        db.delete("favorite_tx", "id=?", new String[]{String.valueOf(id)});
    }

    public boolean isDuplicateFavorite(String name) {
        SQLiteDatabase db = getReadableDatabase();
        Cursor c = db.rawQuery("SELECT id FROM favorite_tx WHERE LOWER(name) = LOWER(?)", new String[]{name.trim()});
        boolean exists = c.moveToFirst();
        c.close();
        return exists;
    }

    public List<FavoriteTransaction> getAllFavoriteTransactions() {
        List<FavoriteTransaction> list = new ArrayList<>();
        SQLiteDatabase db = getReadableDatabase();
        Cursor c = db.rawQuery(
                "SELECT f.id, f.name, f.amount, f.type, f.category, f.account_id, " +
                        "COALESCE(a.name, 'Основной счёт') AS account_name, f.note, f.spending_type " +
                        "FROM favorite_tx f LEFT JOIN account a ON f.account_id = a.id " +
                        "ORDER BY f.id DESC", null);

        while (c.moveToNext()) {
            list.add(new FavoriteTransaction(
                    c.getLong(0),
                    c.getString(1),
                    c.getDouble(2),
                    c.getString(3),
                    c.getString(4),
                    c.getLong(5),
                    c.getString(6),
                    c.getString(7),
                    c.getString(8)
            ));
        }
        c.close();
        return list;
    }

    public FavoriteTransaction getFavoriteTransaction(long id) {
        SQLiteDatabase db = getReadableDatabase();
        Cursor c = db.rawQuery(
                "SELECT f.id, f.name, f.amount, f.type, f.category, f.account_id, " +
                        "COALESCE(a.name, 'Основной счёт') AS account_name, f.note, f.spending_type " +
                        "FROM favorite_tx f LEFT JOIN account a ON f.account_id = a.id " +
                        "WHERE f.id = ?", new String[]{String.valueOf(id)});

        FavoriteTransaction fav = null;
        if (c.moveToFirst()) {
            fav = new FavoriteTransaction(
                    c.getLong(0),
                    c.getString(1),
                    c.getDouble(2),
                    c.getString(3),
                    c.getString(4),
                    c.getLong(5),
                    c.getString(6),
                    c.getString(7),
                    c.getString(8)
            );
        }
        c.close();
        return fav;
    }

    // --- ACCOUNTS OPERATIONS ---

    public long addAccount(String name, double initialBalance, String type, String description, String color) {
        return addAccount(name, initialBalance, type, description, color, 0.0);
    }

    public long addAccount(String name, double initialBalance, String type, String description, String color, double creditLimit) {
        SQLiteDatabase db = getWritableDatabase();
        Cursor cMax = db.rawQuery("SELECT COALESCE(MAX(sort_order), 0) FROM account", null);
        int maxOrder = 0;
        if (cMax.moveToFirst()) {
            maxOrder = cMax.getInt(0);
        }
        cMax.close();

        ContentValues v = new ContentValues();
        v.put("name", name);
        v.put("balance", initialBalance);
        v.put("type", type);
        v.put("description", description);
        v.put("color", color);
        v.put("credit_limit", creditLimit);
        v.put("sort_order", maxOrder + 1);
        return db.insert("account", null, v);
    }

    public void updateAccount(long id, String name, double newBalance, String type, String description, String color) {
        updateAccount(id, name, newBalance, type, description, color, 0.0);
    }

    public void updateAccount(long id, String name, double newBalance, String type, String description, String color, double creditLimit) {
        SQLiteDatabase db = getWritableDatabase();
        ContentValues v = new ContentValues();
        v.put("name", name);
        v.put("balance", newBalance);
        v.put("type", type);
        v.put("description", description);
        v.put("color", color);
        v.put("credit_limit", creditLimit);
        db.update("account", v, "id=?", new String[]{String.valueOf(id)});
    }

    public void saveAccountOrder(List<Long> orderedAccountIds) {
        if (orderedAccountIds == null || orderedAccountIds.isEmpty()) return;
        SQLiteDatabase db = getWritableDatabase();
        db.beginTransaction();
        try {
            for (int i = 0; i < orderedAccountIds.size(); i++) {
                long accId = orderedAccountIds.get(i);
                ContentValues v = new ContentValues();
                v.put("sort_order", i);
                db.update("account", v, "id=?", new String[]{String.valueOf(accId)});
            }
            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }
    }

    public boolean deleteAccount(long id) {
        SQLiteDatabase db = getWritableDatabase();
        Account accToDelete = getAccount(id);
        if (accToDelete != null && accToDelete.isCreditCard() && accToDelete.getUsedCredit() > 0) {
            return false; // Prevent deletion if outstanding debt
        }

        List<Account> accounts = getAllAccounts();
        if (accounts.size() <= 1) {
            return false;
        }

        long fallbackAccountId = -1;
        for (Account acc : accounts) {
            if (acc.getId() != id) {
                fallbackAccountId = acc.getId();
                break;
            }
        }

        if (fallbackAccountId == -1) {
            return false;
        }

        db.beginTransaction();
        try {
            db.execSQL("UPDATE tx SET account_id=? WHERE account_id=?", new Object[]{fallbackAccountId, id});
            db.execSQL("UPDATE tx SET target_account_id=? WHERE target_account_id=?", new Object[]{fallbackAccountId, id});
            db.execSQL("UPDATE recurring_tx SET account_id=? WHERE account_id=?", new Object[]{fallbackAccountId, id});
            db.execSQL("UPDATE budget SET account_id=? WHERE account_id=?", new Object[]{fallbackAccountId, id});

            db.delete("account", "id=?", new String[]{String.valueOf(id)});
            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }

        List<Account> remaining = getAllAccounts();
        List<Long> remainingIds = new ArrayList<>();
        for (Account a : remaining) remainingIds.add(a.getId());
        saveAccountOrder(remainingIds);

        return true;
    }

    public List<Account> getAllAccounts() {
        List<Account> list = new ArrayList<>();
        SQLiteDatabase db = getReadableDatabase();
        Cursor c = db.rawQuery("SELECT id, name, balance, type, description, color, COALESCE(credit_limit, 0), COALESCE(sort_order, 0) FROM account ORDER BY sort_order ASC, id ASC", null);
        while (c.moveToNext()) {
            list.add(new Account(
                    c.getLong(0),
                    c.getString(1),
                    c.getDouble(2),
                    c.getString(3),
                    c.getString(4),
                    c.getString(5),
                    c.getDouble(6),
                    c.getInt(7)
            ));
        }
        c.close();
        return list;
    }

    public Account getAccount(long id) {
        SQLiteDatabase db = getReadableDatabase();
        Cursor c = db.rawQuery("SELECT id, name, balance, type, description, color, COALESCE(credit_limit, 0), COALESCE(sort_order, 0) FROM account WHERE id=?",
                new String[]{String.valueOf(id)});
        Account acc = null;
        if (c.moveToFirst()) {
            acc = new Account(
                    c.getLong(0),
                    c.getString(1),
                    c.getDouble(2),
                    c.getString(3),
                    c.getString(4),
                    c.getString(5),
                    c.getDouble(6),
                    c.getInt(7)
            );
        }
        c.close();
        return acc;
    }

    public long getDefaultAccountId() {
        SQLiteDatabase db = getReadableDatabase();
        Cursor c = db.rawQuery("SELECT id FROM account ORDER BY sort_order ASC, id ASC LIMIT 1", null);
        long id = -1;
        if (c.moveToFirst()) {
            id = c.getLong(0);
        }
        c.close();

        if (id == -1) {
            id = addAccount("Основной счёт", 0.0, "Банковский счёт", "Основной счёт по умолчанию", "#2563EB");
        }
        return id;
    }

    public double getTotalPositiveBalance() {
        SQLiteDatabase db = getReadableDatabase();
        Cursor c = db.rawQuery("SELECT COALESCE(SUM(balance), 0) FROM account WHERE balance > 0 AND type NOT IN ('Кредитная карта', 'CREDIT_CARD')", null);
        c.moveToFirst();
        double val = c.getDouble(0);
        c.close();
        return val;
    }

    public double getTotalNetWorth() {
        SQLiteDatabase db = getReadableDatabase();
        Cursor cPos = db.rawQuery("SELECT COALESCE(SUM(balance), 0) FROM account WHERE balance > 0 AND type NOT IN ('Кредитная карта', 'CREDIT_CARD')", null);
        cPos.moveToFirst();
        double pos = cPos.getDouble(0);
        cPos.close();

        Cursor cDebt = db.rawQuery("SELECT COALESCE(SUM(balance), 0) FROM account WHERE type IN ('Кредитная карта', 'CREDIT_CARD') AND balance > 0", null);
        cDebt.moveToFirst();
        double debt = cDebt.getDouble(0);
        cDebt.close();

        return pos - debt;
    }

    public double getTotalBalance() {
        return getTotalNetWorth();
    }

    // --- DEBTS OPERATIONS ---

    public long addDebt(String personName, String type, double amount, String description) {
        SQLiteDatabase db = getWritableDatabase();
        ContentValues v = new ContentValues();
        v.put("person_name", personName != null ? personName.trim() : "Контакт");
        v.put("type", type != null ? type : Debt.TYPE_OWED_TO_ME);
        v.put("original_amount", amount);
        v.put("remaining_amount", amount);
        v.put("description", description != null ? description.trim() : "");
        v.put("created_date", System.currentTimeMillis());
        v.put("status", "active");
        return db.insert("debts", null, v);
    }

    public void updateDebt(long debtId, String personName, String description) {
        SQLiteDatabase db = getWritableDatabase();
        ContentValues v = new ContentValues();
        if (personName != null && !personName.trim().isEmpty()) {
            v.put("person_name", personName.trim());
        }
        if (description != null) {
            v.put("description", description.trim());
        }
        db.update("debts", v, "id=?", new String[]{String.valueOf(debtId)});
    }

    public void deleteDebt(long debtId) {
        SQLiteDatabase db = getWritableDatabase();
        db.beginTransaction();
        try {
            Cursor c = db.rawQuery("SELECT id, amount, account_id, tx_id FROM debt_repayments WHERE debt_id=?",
                    new String[]{String.valueOf(debtId)});
            Debt debt = getDebt(debtId);
            if (debt != null) {
                while (c.moveToNext()) {
                    double amt = c.getDouble(1);
                    long accId = c.getLong(2);
                    long txId = c.getLong(3);

                    Account acc = getAccount(accId);
                    if (acc != null) {
                        if (debt.isIOwe()) {
                            if (acc.isCreditCard()) {
                                db.execSQL("UPDATE account SET balance = balance - ? WHERE id = ?", new Object[]{amt, accId});
                            } else {
                                db.execSQL("UPDATE account SET balance = balance + ? WHERE id = ?", new Object[]{amt, accId});
                            }
                        } else {
                            if (acc.isCreditCard()) {
                                db.execSQL("UPDATE account SET balance = balance + ? WHERE id = ?", new Object[]{amt, accId});
                            } else {
                                db.execSQL("UPDATE account SET balance = balance - ? WHERE id = ?", new Object[]{amt, accId});
                            }
                        }
                    }

                    if (txId > 0) {
                        db.delete("tx", "id=?", new String[]{String.valueOf(txId)});
                    }
                }
            }
            c.close();

            db.delete("debt_repayments", "debt_id=?", new String[]{String.valueOf(debtId)});
            db.delete("debts", "id=?", new String[]{String.valueOf(debtId)});
            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }
    }

    public List<Debt> getAllDebts() {
        List<Debt> list = new ArrayList<>();
        SQLiteDatabase db = getReadableDatabase();
        Cursor c = db.rawQuery(
                "SELECT id, person_name, type, original_amount, remaining_amount, description, created_date, status " +
                        "FROM debts ORDER BY status ASC, id DESC", null);
        while (c.moveToNext()) {
            list.add(new Debt(
                    c.getLong(0),
                    c.getString(1),
                    c.getString(2),
                    c.getDouble(3),
                    c.getDouble(4),
                    c.getString(5),
                    c.getLong(6),
                    c.getString(7)
            ));
        }
        c.close();
        return list;
    }

    public Debt getDebt(long id) {
        SQLiteDatabase db = getReadableDatabase();
        Cursor c = db.rawQuery(
                "SELECT id, person_name, type, original_amount, remaining_amount, description, created_date, status " +
                        "FROM debts WHERE id=?", new String[]{String.valueOf(id)});
        Debt debt = null;
        if (c.moveToFirst()) {
            debt = new Debt(
                    c.getLong(0),
                    c.getString(1),
                    c.getString(2),
                    c.getDouble(3),
                    c.getDouble(4),
                    c.getString(5),
                    c.getLong(6),
                    c.getString(7)
            );
        }
        c.close();
        return debt;
    }

    public double getTotalOwedToMe() {
        SQLiteDatabase db = getReadableDatabase();
        Cursor c = db.rawQuery(
                "SELECT COALESCE(SUM(remaining_amount), 0) FROM debts WHERE type = 'OWED_TO_ME' AND status = 'active'", null);
        c.moveToFirst();
        double val = c.getDouble(0);
        c.close();
        return val;
    }

    public double getTotalIOwe() {
        SQLiteDatabase db = getReadableDatabase();
        Cursor c = db.rawQuery(
                "SELECT COALESCE(SUM(remaining_amount), 0) FROM debts WHERE type = 'I_OWE' AND status = 'active'", null);
        c.moveToFirst();
        double val = c.getDouble(0);
        c.close();
        return val;
    }

    public boolean repayDebt(long debtId, long accountId, double amount) {
        return repayDebt(debtId, accountId, amount, null, null);
    }

    /**
     * Same as {@link #repayDebt(long, long, double)} but stamps the local tx and
     * repayment with deterministic server UUIDs when provided.
     */
    public boolean repayDebt(long debtId, long accountId, double amount,
                             String txUuid, String repaymentUuid) {
        if (amount <= 0 || debtId <= 0 || accountId <= 0) {
            return false;
        }

        Debt debt = getDebt(debtId);
        Account acc = getAccount(accountId);

        if (debt == null || acc == null) {
            return false;
        }

        if (amount > debt.getRemainingAmount() + 0.001) {
            return false;
        }

        if (debt.isIOwe()) {
            if (acc.isCreditCard()) {
                if (amount > acc.getAvailableCredit() + 0.001) return false;
            } else {
                if (amount > acc.getBalance() + 0.001) return false;
            }
        }

        SQLiteDatabase db = getWritableDatabase();
        db.beginTransaction();
        try {
            long now = System.currentTimeMillis();

            ContentValues txV = new ContentValues();
            txV.put("amount", amount);
            txV.put("type", "transfer");
            txV.put("category", "Долги");
            if (debt.isIOwe()) {
                txV.put("note", "Выплата долга: " + debt.getPersonName());
            } else {
                txV.put("note", "Возврат долга от " + debt.getPersonName());
            }
            txV.put("date", now);
            txV.put("account_id", accountId);
            txV.put("target_account_id", 0);
            txV.put("is_recurring", 0);
            txV.put("spending_type", "necessary");
            if (txUuid != null && !txUuid.trim().isEmpty()) {
                txV.put("uuid", txUuid);
                txV.put("updated_at", now);
                txV.put("revision", 1);
            }
            long txId = db.insert("tx", null, txV);

            ContentValues drV = new ContentValues();
            drV.put("debt_id", debtId);
            drV.put("amount", amount);
            drV.put("date", now);
            drV.put("account_id", accountId);
            drV.put("tx_id", txId);
            if (repaymentUuid != null && !repaymentUuid.trim().isEmpty()) {
                drV.put("uuid", repaymentUuid);
                drV.put("updated_at", now);
                drV.put("revision", 1);
            }
            db.insert("debt_repayments", null, drV);

            double newRemaining = Math.max(0, debt.getRemainingAmount() - amount);
            boolean fullyRepaid = newRemaining <= 0.001;

            ContentValues dV = new ContentValues();
            dV.put("remaining_amount", newRemaining);
            dV.put("status", fullyRepaid ? "repaid" : "active");
            db.update("debts", dV, "id=?", new String[]{String.valueOf(debtId)});

            if (debt.isIOwe()) {
                if (acc.isCreditCard()) {
                    db.execSQL("UPDATE account SET balance = balance + ? WHERE id = ?", new Object[]{amount, accountId});
                } else {
                    db.execSQL("UPDATE account SET balance = balance - ? WHERE id = ?", new Object[]{amount, accountId});
                }
            } else {
                if (acc.isCreditCard()) {
                    db.execSQL("UPDATE account SET balance = balance - ? WHERE id = ?", new Object[]{amount, accountId});
                } else {
                    db.execSQL("UPDATE account SET balance = balance + ? WHERE id = ?", new Object[]{amount, accountId});
                }
            }

            db.setTransactionSuccessful();
            return true;
        } catch (Exception e) {
            return false;
        } finally {
            db.endTransaction();
        }
    }

    public List<DebtRepayment> getRepaymentsForDebt(long debtId) {
        List<DebtRepayment> list = new ArrayList<>();
        SQLiteDatabase db = getReadableDatabase();
        Cursor c = db.rawQuery(
                "SELECT dr.id, dr.debt_id, dr.amount, dr.date, dr.account_id, " +
                        "COALESCE(a.name, 'Счёт') AS account_name, dr.tx_id " +
                        "FROM debt_repayments dr LEFT JOIN account a ON dr.account_id = a.id " +
                        "WHERE dr.debt_id=? ORDER BY dr.id DESC", new String[]{String.valueOf(debtId)});
        while (c.moveToNext()) {
            list.add(new DebtRepayment(
                    c.getLong(0),
                    c.getLong(1),
                    c.getDouble(2),
                    c.getLong(3),
                    c.getLong(4),
                    c.getString(5),
                    c.getLong(6)
            ));
        }
        c.close();
        return list;
    }

    // --- BUDGET OPERATIONS ---

    public long addBudget(String category, double limitAmount, long accountId, boolean isEnabled, int alertThreshold) {
        SQLiteDatabase db = getWritableDatabase();
        ContentValues v = new ContentValues();
        v.put("category", category);
        v.put("limit_amount", limitAmount);
        v.put("account_id", accountId);
        v.put("is_enabled", isEnabled ? 1 : 0);
        v.put("alert_threshold", alertThreshold);
        return db.insert("budget", null, v);
    }

    public void updateBudget(long id, String category, double limitAmount, long accountId, boolean isEnabled, int alertThreshold) {
        SQLiteDatabase db = getWritableDatabase();
        ContentValues v = new ContentValues();
        v.put("category", category);
        v.put("limit_amount", limitAmount);
        v.put("account_id", accountId);
        v.put("is_enabled", isEnabled ? 1 : 0);
        v.put("alert_threshold", alertThreshold);
        db.update("budget", v, "id=?", new String[]{String.valueOf(id)});
    }

    public void setBudgetEnabled(long id, boolean isEnabled) {
        SQLiteDatabase db = getWritableDatabase();
        ContentValues v = new ContentValues();
        v.put("is_enabled", isEnabled ? 1 : 0);
        db.update("budget", v, "id=?", new String[]{String.valueOf(id)});
    }

    public void deleteBudget(long id) {
        SQLiteDatabase db = getWritableDatabase();
        db.delete("budget", "id=?", new String[]{String.valueOf(id)});
    }

    public List<Budget> getAllBudgets() {
        List<Budget> list = new ArrayList<>();
        SQLiteDatabase db = getReadableDatabase();
        Cursor c = db.rawQuery(
                "SELECT b.id, b.category, b.limit_amount, b.account_id, " +
                        "COALESCE(a.name, 'Все счета') AS account_name, " +
                        "b.is_enabled, b.alert_threshold " +
                        "FROM budget b LEFT JOIN account a ON b.account_id = a.id " +
                        "ORDER BY b.id DESC", null);
        while (c.moveToNext()) {
            list.add(new Budget(
                    c.getLong(0),
                    c.getString(1),
                    c.getDouble(2),
                    c.getLong(3),
                    c.getLong(3) == 0 ? "Все счета" : c.getString(4),
                    c.getInt(5) == 1,
                    c.getInt(6)
            ));
        }
        c.close();
        return list;
    }

    public Budget getBudget(long id) {
        SQLiteDatabase db = getReadableDatabase();
        Cursor c = db.rawQuery(
                "SELECT b.id, b.category, b.limit_amount, b.account_id, " +
                        "COALESCE(a.name, 'Все счета') AS account_name, " +
                        "b.is_enabled, b.alert_threshold " +
                        "FROM budget b LEFT JOIN account a ON b.account_id = a.id " +
                        "WHERE b.id=?", new String[]{String.valueOf(id)});
        Budget b = null;
        if (c.moveToFirst()) {
            b = new Budget(
                    c.getLong(0),
                    c.getString(1),
                    c.getDouble(2),
                    c.getLong(3),
                    c.getLong(3) == 0 ? "Все счета" : c.getString(4),
                    c.getInt(5) == 1,
                    c.getInt(6)
            );
        }
        c.close();
        return b;
    }

    public double getMonthSpentForBudget(String category, long accountId) {
        Calendar z = Calendar.getInstance();
        z.set(Calendar.DAY_OF_MONTH, 1);
        z.set(Calendar.HOUR_OF_DAY, 0);
        z.set(Calendar.MINUTE, 0);
        z.set(Calendar.SECOND, 0);
        z.set(Calendar.MILLISECOND, 0);

        SQLiteDatabase db = getReadableDatabase();
        Cursor c;
        if (accountId > 0) {
            c = db.rawQuery(
                    "SELECT COALESCE(SUM(tx.amount),0) FROM tx WHERE " + SQL_EXPENSE_CONDITION + " AND tx.category=? AND tx.account_id=? AND tx.date>=?",
                    new String[]{category, String.valueOf(accountId), String.valueOf(z.getTimeInMillis())}
            );
        } else {
            c = db.rawQuery(
                    "SELECT COALESCE(SUM(tx.amount),0) FROM tx WHERE " + SQL_EXPENSE_CONDITION + " AND tx.category=? AND tx.date>=?",
                    new String[]{category, String.valueOf(z.getTimeInMillis())}
            );
        }
        c.moveToFirst();
        double spent = c.getDouble(0);
        c.close();
        return spent;
    }

    public void checkAndTriggerBudgetNotifications(Context context) {
        List<Budget> budgets = getAllBudgets();
        for (Budget b : budgets) {
            if (!b.isEnabled()) continue;
            double spent = getMonthSpentForBudget(b.getCategory(), b.getAccountId());
            if (b.getLimitAmount() <= 0) continue;

            int percent = (int) Math.round(spent / b.getLimitAmount() * 100);
            if (percent >= b.getAlertThreshold()) {
                sendBudgetNotification(context, (int) b.getId(), b.getCategory(), percent, spent, b.getLimitAmount());
            }
        }
    }

    @SuppressWarnings("MissingPermission")
    private void sendBudgetNotification(Context context, int notificationId, String category, int percent, double spent, double limit) {
        try {
            NotificationManager nm = (NotificationManager) context.getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm == null) return;

            String channelId = "fintrack_budgets_channel";
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                NotificationChannel channel = new NotificationChannel(
                        channelId, "Предупреждения о бюджетах", NotificationManager.IMPORTANCE_DEFAULT
                );
                nm.createNotificationChannel(channel);
            }

            String title;
            String message;
            if (percent >= 100) {
                title = "⚠️ Бюджет превышен: " + category;
                message = "Вы использовали " + percent + "% бюджета (" + money(spent) + " из " + money(limit) + ").";
            } else {
                title = "⚡ Достигнут лимит бюджета: " + category;
                message = "Вы использовали " + percent + "% бюджета (" + money(spent) + " из " + money(limit) + ").";
            }

            NotificationCompat.Builder builder = new NotificationCompat.Builder(context, channelId)
                    .setSmallIcon(R.drawable.ic_budget)
                    .setContentTitle(title)
                    .setContentText(message)
                    .setStyle(new NotificationCompat.BigTextStyle().bigText(message))
                    .setPriority(NotificationCompat.PRIORITY_DEFAULT)
                    .setAutoCancel(true);

            nm.notify(notificationId, builder.build());
        } catch (Exception ignored) {
        }
    }

    // --- CREDIT CARD REPAYMENT & STATS ---

    public long addCreditCardRepayment(long fromAccountId, long creditCardId, double amount, long dateTimestamp, String note) {
        return addTransfer(amount, fromAccountId, creditCardId, note != null && !note.trim().isEmpty() ? note : "Погашение задолженности по кредитной карте", dateTimestamp);
    }

    public long addTransfer(double amount, long sourceAccountId, long targetAccountId, String note, long dateTimestamp) {
        if (amount <= 0 || sourceAccountId <= 0 || targetAccountId <= 0 || sourceAccountId == targetAccountId) {
            return -1;
        }

        Account srcAcc = getAccount(sourceAccountId);
        Account tgtAcc = getAccount(targetAccountId);

        if (srcAcc == null || tgtAcc == null) {
            return -1;
        }

        // Section 11: Reject transfers FROM credit card to another account
        if (srcAcc.isCreditCard()) {
            return -1;
        }

        // Section 12: Source balance check
        if (amount > srcAcc.getAvailableCredit() + 0.001) {
            return -1;
        }

        // Section 12: If target is Credit Card, repayment amount <= current credit-card debt
        boolean isCreditCardRepayment = tgtAcc.isCreditCard();
        if (isCreditCardRepayment) {
            if (amount > tgtAcc.getUsedCredit() + 0.01) {
                return -1;
            }
        }

        String txType = isCreditCardRepayment ? "credit_payment" : "transfer";
        String category = isCreditCardRepayment ? "Кредитная карта" : "Перевод";

        SQLiteDatabase db = getWritableDatabase();
        db.beginTransaction();
        long txId;
        try {
            ContentValues v = new ContentValues();
            v.put("amount", amount);
            v.put("type", txType);
            v.put("category", category);
            v.put("note", note != null && !note.trim().isEmpty() ? note : (isCreditCardRepayment ? "Погашение задолженности по кредитной карте" : "Перевод средств"));
            v.put("date", dateTimestamp > 0 ? dateTimestamp : System.currentTimeMillis());
            v.put("account_id", sourceAccountId);
            v.put("target_account_id", targetAccountId);
            v.put("is_recurring", 0);
            v.put("spending_type", "necessary");
            txId = db.insert("tx", null, v);

            if (txId <= 0) {
                return -1;
            }

            // Source Account Effects (Normal bank account balance decreases)
            db.execSQL("UPDATE account SET balance = balance - ? WHERE id = ?", new Object[]{amount, sourceAccountId});

            // Target Account Effects
            if (isCreditCardRepayment) {
                // Credit card debt decreases
                db.execSQL("UPDATE account SET balance = balance - ? WHERE id = ?", new Object[]{amount, targetAccountId});
            } else {
                // Normal bank account balance INCREASES
                db.execSQL("UPDATE account SET balance = balance + ? WHERE id = ?", new Object[]{amount, targetAccountId});
            }

            db.setTransactionSuccessful();
        } catch (Exception e) {
            return -1;
        } finally {
            db.endTransaction();
        }
        return txId;
    }

    /**
     * True when the local single-row transfer already represents both server
     * legs for the same day/amount but mirrored account direction. Pull uses
     * this to skip the synthetic ":in" leg instead of inserting a duplicate.
     */
    public boolean hasMirroredTransferForDay(double amount, long dayTimestamp,
                                             long accountId, long targetAccountId,
                                             String excludeUuid) {
        if (accountId <= 0 || targetAccountId <= 0) {
            return false;
        }
        Calendar start = Calendar.getInstance();
        start.setTimeInMillis(dayTimestamp);
        start.set(Calendar.HOUR_OF_DAY, 0);
        start.set(Calendar.MINUTE, 0);
        start.set(Calendar.SECOND, 0);
        start.set(Calendar.MILLISECOND, 0);
        long startMs = start.getTimeInMillis();
        start.add(Calendar.DAY_OF_MONTH, 1);
        long endMs = start.getTimeInMillis();

        Cursor cursor = getReadableDatabase().rawQuery(
                "SELECT 1 FROM tx WHERE type='transfer' AND amount=? AND date>=? AND date<? " +
                        "AND account_id=? AND target_account_id=? " +
                        "AND (uuid IS NULL OR uuid<>?) LIMIT 1",
                new String[]{String.valueOf(amount), String.valueOf(startMs),
                        String.valueOf(endMs), String.valueOf(targetAccountId),
                        String.valueOf(accountId),
                        excludeUuid == null ? "" : excludeUuid});
        try {
            return cursor.moveToFirst();
        } finally {
            cursor.close();
        }
    }

    public CreditCardStats getCreditCardStats(long creditCardId, long startTimestamp, long endTimestamp) {
        Account card = getAccount(creditCardId);
        if (card == null) return null;

        SQLiteDatabase db = getReadableDatabase();

        // Purchases this month (type = 'expense' and account_id = creditCardId)
        Cursor cPurchases = db.rawQuery(
                "SELECT COALESCE(SUM(amount), 0) FROM tx WHERE type='expense' AND account_id=? AND date >= ? AND date <= ?",
                new String[]{String.valueOf(creditCardId), String.valueOf(startTimestamp), String.valueOf(endTimestamp)});
        cPurchases.moveToFirst();
        double purchasesThisMonth = cPurchases.getDouble(0);
        cPurchases.close();

        // Repayments / Transfers into card this month (type IN ('credit_payment', 'transfer') and target_account_id = creditCardId)
        Cursor cRepayments = db.rawQuery(
                "SELECT COALESCE(SUM(amount), 0) FROM tx WHERE type IN ('credit_payment', 'transfer') AND target_account_id=? AND date >= ? AND date <= ?",
                new String[]{String.valueOf(creditCardId), String.valueOf(startTimestamp), String.valueOf(endTimestamp)});
        cRepayments.moveToFirst();
        double repaymentsThisMonth = cRepayments.getDouble(0);
        cRepayments.close();

        double netDebtChange = purchasesThisMonth - repaymentsThisMonth;

        return new CreditCardStats(
                card.getUsedCredit(),
                card.getCreditLimit(),
                card.getAvailableCredit(),
                card.getCreditUtilization(),
                purchasesThisMonth,
                repaymentsThisMonth,
                netDebtChange
        );
    }

    // --- MULTIPLE SAVINGS GOALS OPERATIONS ---

    public long addGoal(String name, double targetAmount, double savedAmount, long targetDate,
                        String description, String icon, boolean isEnabled, boolean includeInTotal,
                        String priority, String status) {
        SQLiteDatabase db = getWritableDatabase();
        ContentValues v = new ContentValues();
        v.put("name", name);
        v.put("target_amount", targetAmount);
        v.put("saved_amount", savedAmount);
        v.put("target_date", targetDate);
        v.put("description", description);
        v.put("icon", icon);
        v.put("is_enabled", isEnabled ? 1 : 0);
        v.put("include_in_total", includeInTotal ? 1 : 0);
        v.put("is_completed", (savedAmount >= targetAmount || "completed".equalsIgnoreCase(status)) ? 1 : 0);
        v.put("created_date", System.currentTimeMillis());
        v.put("priority", priority != null ? priority : "medium");
        v.put("status", status != null ? status : (savedAmount >= targetAmount ? "completed" : "active"));
        long newId = db.insert("goals", null, v);

        saveGoal(name, targetAmount, savedAmount, targetDate);
        return newId;
    }

    public void updateGoal(long id, String name, double targetAmount, double savedAmount, long targetDate,
                           String description, String icon, boolean isEnabled, boolean includeInTotal,
                           boolean isCompleted, String priority, String status) {
        SQLiteDatabase db = getWritableDatabase();
        ContentValues v = new ContentValues();
        v.put("name", name);
        v.put("target_amount", targetAmount);
        v.put("saved_amount", savedAmount);
        v.put("target_date", targetDate);
        v.put("description", description);
        v.put("icon", icon);
        v.put("is_enabled", isEnabled ? 1 : 0);
        v.put("include_in_total", includeInTotal ? 1 : 0);

        boolean completed = isCompleted || savedAmount >= targetAmount || "completed".equalsIgnoreCase(status);
        v.put("is_completed", completed ? 1 : 0);
        v.put("priority", priority != null ? priority : "medium");
        v.put("status", status != null ? status : (completed ? "completed" : "active"));

        db.update("goals", v, "id=?", new String[]{String.valueOf(id)});

        saveGoal(name, targetAmount, savedAmount, targetDate);
    }

    public void setGoalStatus(long id, String newStatus) {
        SQLiteDatabase db = getWritableDatabase();
        ContentValues v = new ContentValues();
        v.put("status", newStatus);
        if ("completed".equalsIgnoreCase(newStatus)) {
            v.put("is_completed", 1);
        }
        db.update("goals", v, "id=?", new String[]{String.valueOf(id)});
    }

    public void contributeToGoal(long id, double deltaAmount) {
        SQLiteDatabase db = getWritableDatabase();
        Goal g = getGoal(id);
        if (g != null) {
            double newSaved = Math.max(0, g.getSavedAmount() + deltaAmount);
            boolean completed = newSaved >= g.getTargetAmount();

            ContentValues v = new ContentValues();
            v.put("saved_amount", newSaved);
            v.put("is_completed", completed ? 1 : 0);
            if (completed) {
                v.put("status", "completed");
            }
            db.update("goals", v, "id=?", new String[]{String.valueOf(id)});

            saveGoal(g.getName(), g.getTargetAmount(), newSaved, g.getTargetDate());
        }
    }

    public boolean transferGoalMoney(long accountId, long goalId, double amount, boolean isDeposit) {
        return transferGoalMoney(accountId, goalId, amount, isDeposit, null);
    }

    /**
     * Same as {@link #transferGoalMoney(long, long, double, boolean)} but stamps
     * the generated tx with the deterministic server UUID when provided.
     */
    public boolean transferGoalMoney(long accountId, long goalId, double amount, boolean isDeposit,
                                     String txUuid) {
        if (amount <= 0 || accountId <= 0 || goalId <= 0) {
            return false;
        }

        Account acc = getAccount(accountId);
        Goal goal = getGoal(goalId);

        if (acc == null || goal == null) {
            return false;
        }

        if (isDeposit) {
            if (acc.isCreditCard()) {
                if (amount > acc.getAvailableCredit() + 0.001) return false;
            } else {
                if (amount > acc.getBalance() + 0.001) return false;
            }
        } else {
            if (amount > goal.getSavedAmount() + 0.001) return false;
        }

        SQLiteDatabase db = getWritableDatabase();
        db.beginTransaction();
        try {
            if (isDeposit) {
                // Account -> Goal
                if (acc.isCreditCard()) {
                    db.execSQL("UPDATE account SET balance = balance + ? WHERE id = ?", new Object[]{amount, accountId});
                } else {
                    db.execSQL("UPDATE account SET balance = balance - ? WHERE id = ?", new Object[]{amount, accountId});
                }

                double newSaved = goal.getSavedAmount() + amount;
                boolean completed = newSaved >= goal.getTargetAmount();

                ContentValues v = new ContentValues();
                v.put("saved_amount", newSaved);
                v.put("is_completed", completed ? 1 : 0);
                if (completed) {
                    v.put("status", "completed");
                }
                db.update("goals", v, "id=?", new String[]{String.valueOf(goalId)});
                saveGoal(goal.getName(), goal.getTargetAmount(), newSaved, goal.getTargetDate());

                ContentValues txV = new ContentValues();
                txV.put("amount", amount);
                txV.put("type", "goal_deposit");
                txV.put("category", "Накопления");
                txV.put("note", "Пополнение цели «" + goal.getName() + "»");
                txV.put("date", System.currentTimeMillis());
                txV.put("account_id", accountId);
                txV.put("target_account_id", goalId);
                txV.put("is_recurring", 0);
                txV.put("spending_type", "necessary");
                if (txUuid != null && !txUuid.trim().isEmpty()) {
                    txV.put("uuid", txUuid);
                    txV.put("updated_at", System.currentTimeMillis());
                    txV.put("revision", 1);
                }
                db.insert("tx", null, txV);

            } else {
                // Goal -> Account
                double newSaved = Math.max(0, goal.getSavedAmount() - amount);
                boolean completed = newSaved >= goal.getTargetAmount();

                ContentValues v = new ContentValues();
                v.put("saved_amount", newSaved);
                v.put("is_completed", completed ? 1 : 0);
                if (!completed && "completed".equalsIgnoreCase(goal.getStatus())) {
                    v.put("status", "active");
                }
                db.update("goals", v, "id=?", new String[]{String.valueOf(goalId)});
                saveGoal(goal.getName(), goal.getTargetAmount(), newSaved, goal.getTargetDate());

                if (acc.isCreditCard()) {
                    db.execSQL("UPDATE account SET balance = balance - ? WHERE id = ?", new Object[]{amount, accountId});
                } else {
                    db.execSQL("UPDATE account SET balance = balance + ? WHERE id = ?", new Object[]{amount, accountId});
                }

                ContentValues txV = new ContentValues();
                txV.put("amount", amount);
                txV.put("type", "goal_withdraw");
                txV.put("category", "Накопления");
                txV.put("note", "Снятие из цели «" + goal.getName() + "»");
                txV.put("date", System.currentTimeMillis());
                txV.put("account_id", accountId);
                txV.put("target_account_id", goalId);
                txV.put("is_recurring", 0);
                txV.put("spending_type", "necessary");
                if (txUuid != null && !txUuid.trim().isEmpty()) {
                    txV.put("uuid", txUuid);
                    txV.put("updated_at", System.currentTimeMillis());
                    txV.put("revision", 1);
                }
                db.insert("tx", null, txV);
            }

            db.setTransactionSuccessful();
            return true;
        } catch (Exception e) {
            return false;
        } finally {
            db.endTransaction();
        }
    }

    public void deleteGoal(long id) {
        SQLiteDatabase db = getWritableDatabase();
        db.delete("goals", "id=?", new String[]{String.valueOf(id)});
    }

    public List<Goal> getAllGoals() {
        List<Goal> list = new ArrayList<>();
        SQLiteDatabase db = getReadableDatabase();
        Cursor c = db.rawQuery(
                "SELECT id, name, target_amount, saved_amount, target_date, description, icon, " +
                        "is_enabled, include_in_total, is_completed, created_date, priority, status " +
                        "FROM goals ORDER BY is_completed ASC, status ASC, id DESC", null);
        while (c.moveToNext()) {
            list.add(new Goal(
                    c.getLong(0),
                    c.getString(1),
                    c.getDouble(2),
                    c.getDouble(3),
                    c.getLong(4),
                    c.getString(5),
                    c.getString(6),
                    c.getInt(7) == 1,
                    c.getInt(8) == 1,
                    c.getInt(9) == 1,
                    c.getLong(10),
                    c.getString(11),
                    c.getString(12)
            ));
        }
        c.close();
        return list;
    }

    public Goal getGoal(long id) {
        SQLiteDatabase db = getReadableDatabase();
        Cursor c = db.rawQuery(
                "SELECT id, name, target_amount, saved_amount, target_date, description, icon, " +
                        "is_enabled, include_in_total, is_completed, created_date, priority, status FROM goals WHERE id=?",
                new String[]{String.valueOf(id)});
        Goal g = null;
        if (c.moveToFirst()) {
            g = new Goal(
                    c.getLong(0),
                    c.getString(1),
                    c.getDouble(2),
                    c.getDouble(3),
                    c.getLong(4),
                    c.getString(5),
                    c.getString(6),
                    c.getInt(7) == 1,
                    c.getInt(8) == 1,
                    c.getInt(9) == 1,
                    c.getLong(10),
                    c.getString(11),
                    c.getString(12)
            );
        }
        c.close();
        return g;
    }

    public double getTotalReservedGoalMoney() {
        SQLiteDatabase db = getReadableDatabase();
        Cursor c = db.rawQuery(
                "SELECT COALESCE(SUM(saved_amount), 0) FROM goals WHERE is_enabled = 1 AND include_in_total = 0 AND is_completed = 0 AND status != 'archived'", null);
        c.moveToFirst();
        double reserved = c.getDouble(0);
        c.close();
        return reserved;
    }

    public double getFreelyAvailableMoney() {
        double totalPos = getTotalPositiveBalance();
        double reservedGoal = getTotalReservedGoalMoney();
        return Math.max(0, totalPos - reservedGoal);
    }

    public Map<Long, Double> calculateSavingsDistribution(double availableMonthlySavings) {
        List<Goal> activeGoals = new ArrayList<>();
        List<Goal> all = getAllGoals();
        for (Goal g : all) {
            if (g.isEnabled() && "active".equalsIgnoreCase(g.getStatus()) && !g.isCompleted()) {
                activeGoals.add(g);
            }
        }

        Map<Long, Double> distribution = new HashMap<>();
        if (activeGoals.isEmpty() || availableMonthlySavings <= 0) {
            return distribution;
        }

        double totalWeight = 0;
        Map<Long, Double> goalWeights = new HashMap<>();

        for (Goal g : activeGoals) {
            double priorityWeight = 2.0;
            if ("high".equalsIgnoreCase(g.getPriority())) priorityWeight = 4.0;
            if ("low".equalsIgnoreCase(g.getPriority())) priorityWeight = 1.0;

            double deadlineWeight = 1.0;
            if (g.getTargetDate() > System.currentTimeMillis()) {
                long diffMillis = g.getTargetDate() - System.currentTimeMillis();
                double months = Math.max(1.0, diffMillis / (1000.0 * 60 * 60 * 24 * 30.4375));
                deadlineWeight = Math.max(1.0, 12.0 / months);
            }

            double combinedWeight = priorityWeight * deadlineWeight;
            goalWeights.put(g.getId(), combinedWeight);
            totalWeight += combinedWeight;
        }

        for (Goal g : activeGoals) {
            Double wObj = goalWeights.get(g.getId());
            double w = wObj != null ? wObj : 1.0;
            double allocated = availableMonthlySavings * (w / totalWeight);
            distribution.put(g.getId(), allocated);
        }

        return distribution;
    }

    // --- MONEY FLOW ANALYTICS ("КУДА УХОДЯТ ДЕНЬГИ?") ---

    public List<CategoryFlowItem> getCategoryFlowList(long startTimestamp, long endTimestamp, long accountId) {
        SQLiteDatabase db = getReadableDatabase();
        String accFilter = accountId > 0 ? " AND tx.account_id = " + accountId : "";

        Cursor cTot = db.rawQuery("SELECT COALESCE(SUM(tx.amount), 0) FROM tx WHERE " + SQL_EXPENSE_CONDITION + " AND tx.date >= ? AND tx.date <= ?" + accFilter,
                new String[]{String.valueOf(startTimestamp), String.valueOf(endTimestamp)});
        cTot.moveToFirst();
        double totalExpense = cTot.getDouble(0);
        cTot.close();

        Cursor c = db.rawQuery("SELECT tx.category, SUM(tx.amount) AS total, COUNT(tx.id) AS cnt FROM tx WHERE " + SQL_EXPENSE_CONDITION + " AND tx.date >= ? AND tx.date <= ?" + accFilter +
                        " GROUP BY tx.category ORDER BY total DESC",
                new String[]{String.valueOf(startTimestamp), String.valueOf(endTimestamp)});

        List<CategoryFlowItem> list = new ArrayList<>();
        while (c.moveToNext()) {
            String cat = c.getString(0);
            double amt = c.getDouble(1);
            int cnt = c.getInt(2);
            double pct = totalExpense > 0 ? (amt / totalExpense * 100.0) : 0;
            list.add(new CategoryFlowItem(cat, amt, cnt, pct));
        }
        c.close();
        return list;
    }

    // --- BALANCE OVER TIME HISTORY ---

    public BalanceHistoryResult getBalanceHistoryDetails(long startTimestamp, long endTimestamp, long accountId) {
        double currentBal;
        if (accountId > 0) {
            Account acc = getAccount(accountId);
            currentBal = acc != null ? acc.getBalance() : 0;
        } else {
            currentBal = getTotalPositiveBalance();
        }

        SQLiteDatabase db = getReadableDatabase();
        String accFilter = accountId > 0 ? " AND account_id = " + accountId : "";
        Cursor c = db.rawQuery(
                "SELECT amount, type, date FROM tx WHERE date >= ?" + accFilter + " ORDER BY date DESC",
                new String[]{String.valueOf(startTimestamp)}
        );

        List<double[]> txs = new ArrayList<>();
        while (c.moveToNext()) {
            double amt = c.getDouble(0);
            boolean isInc = "income".equalsIgnoreCase(c.getString(1));
            double dt = (double) c.getLong(2);
            txs.add(new double[]{amt, isInc ? 1.0 : 0.0, dt});
        }
        c.close();

        Calendar cal = Calendar.getInstance();
        cal.setTimeInMillis(endTimestamp);
        cal.set(Calendar.HOUR_OF_DAY, 23);
        cal.set(Calendar.MINUTE, 59);
        cal.set(Calendar.SECOND, 59);
        cal.set(Calendar.MILLISECOND, 999);

        List<BalancePoint> points = new ArrayList<>();
        double runningBalance = currentBal;
        int txIndex = 0;

        SimpleDateFormat sdf = new SimpleDateFormat("dd.MM.yyyy", Locale.getDefault());

        while (cal.getTimeInMillis() >= startTimestamp) {
            long dayEnd = cal.getTimeInMillis();

            cal.set(Calendar.HOUR_OF_DAY, 0);
            cal.set(Calendar.MINUTE, 0);
            cal.set(Calendar.SECOND, 0);
            cal.set(Calendar.MILLISECOND, 0);
            long dayStart = cal.getTimeInMillis();

            while (txIndex < txs.size() && txs.get(txIndex)[2] > dayEnd) {
                double amt = txs.get(txIndex)[0];
                boolean isInc = txs.get(txIndex)[1] == 1.0;
                if (isInc) {
                    runningBalance -= amt;
                } else {
                    runningBalance += amt;
                }
                txIndex++;
            }

            points.add(0, new BalancePoint(dayStart, sdf.format(new Date(dayStart)), runningBalance));

            cal.add(Calendar.DAY_OF_YEAR, -1);
        }

        double startBal = points.isEmpty() ? currentBal : points.get(0).getBalance();
        double endBal = points.isEmpty() ? currentBal : points.get(points.size() - 1).getBalance();

        double maxBal = points.isEmpty() ? currentBal : points.get(0).getBalance();
        double minBal = points.isEmpty() ? currentBal : points.get(0).getBalance();

        for (BalancePoint p : points) {
            if (p.getBalance() > maxBal) maxBal = p.getBalance();
            if (p.getBalance() < minBal) minBal = p.getBalance();
        }

        double change = endBal - startBal;

        return new BalanceHistoryResult(points, startBal, endBal, maxBal, minBal, change);
    }

    // --- SEARCH AND FILTERING TRANSACTIONS ---

    public Cursor searchAndFilterTransactions(
            String searchQuery,
            String txType,
            String category,
            long accountId,
            long startDateTimestamp,
            long endDateTimestamp,
            Double minAmount,
            Double maxAmount,
            String spendingType
    ) {
        SQLiteDatabase db = getReadableDatabase();
        StringBuilder sql = new StringBuilder(
                "SELECT tx.id, tx.amount, tx.type, tx.category, tx.note, tx.date, tx.account_id, " +
                        "COALESCE(account.name, 'Основной счёт') AS account_name, " +
                        "COALESCE(account.color, '#2563EB') AS account_color, " +
                        "COALESCE(tx.is_recurring, 0) AS is_recurring, " +
                        "COALESCE(tx.spending_type, 'Необходимые') AS spending_type, " +
                        "COALESCE(tx.target_account_id, 0) AS target_account_id, " +
                        "COALESCE(target_acc.name, '') AS target_account_name, " +
                        "COALESCE(account.type, '') AS account_type " +
                        "FROM tx LEFT JOIN account ON tx.account_id = account.id " +
                        "LEFT JOIN account target_acc ON tx.target_account_id = target_acc.id WHERE 1=1"
        );

        List<String> args = new ArrayList<>();

        if (searchQuery != null && !searchQuery.trim().isEmpty()) {
            sql.append(" AND (tx.note LIKE ? OR tx.category LIKE ? OR account.name LIKE ? OR target_acc.name LIKE ?)");
            String q = "%" + searchQuery.trim() + "%";
            args.add(q);
            args.add(q);
            args.add(q);
            args.add(q);
        }

        if (txType != null && !txType.equalsIgnoreCase("all") && !txType.trim().isEmpty()) {
            if ("transfer".equalsIgnoreCase(txType) || "перевод".equalsIgnoreCase(txType)) {
                sql.append(" AND tx.type IN ('transfer', 'credit_payment', 'goal_deposit', 'goal_withdraw')");
            } else {
                sql.append(" AND tx.type = ?");
                args.add(txType.toLowerCase());
            }
        }

        if (category != null && !category.equalsIgnoreCase("all") && !category.trim().isEmpty()) {
            sql.append(" AND tx.category = ?");
            args.add(category);
        }

        if (accountId > 0) {
            sql.append(" AND (tx.account_id = ? OR tx.target_account_id = ?)");
            args.add(String.valueOf(accountId));
            args.add(String.valueOf(accountId));
        }

        if (startDateTimestamp > 0) {
            sql.append(" AND tx.date >= ?");
            args.add(String.valueOf(startDateTimestamp));
        }

        if (endDateTimestamp > 0) {
            sql.append(" AND tx.date <= ?");
            args.add(String.valueOf(endDateTimestamp));
        }

        if (minAmount != null && minAmount >= 0) {
            sql.append(" AND tx.amount >= ?");
            args.add(String.valueOf(minAmount));
        }

        if (maxAmount != null && maxAmount > 0) {
            sql.append(" AND tx.amount <= ?");
            args.add(String.valueOf(maxAmount));
        }

        if (spendingType != null && !spendingType.equalsIgnoreCase("all") && !spendingType.trim().isEmpty()) {
            sql.append(" AND tx.spending_type = ?");
            args.add(spendingType);
        }

        sql.append(" ORDER BY tx.date DESC, tx.created_at DESC, tx.id DESC");

        return db.rawQuery(sql.toString(), args.toArray(new String[0]));
    }

    // --- COMPREHENSIVE ANALYTICS OPERATIONS ---

    public AnalyticsSummary getAnalyticsSummary(long startTimestamp, long endTimestamp, long accountId) {
        SQLiteDatabase db = getReadableDatabase();
        String accFilter = accountId > 0 ? " AND tx.account_id = " + accountId : "";

        Cursor cInc = db.rawQuery("SELECT COALESCE(SUM(tx.amount), 0) FROM tx WHERE tx.type='income' AND tx.date >= ? AND tx.date <= ?" + accFilter,
                new String[]{String.valueOf(startTimestamp), String.valueOf(endTimestamp)});
        cInc.moveToFirst();
        double totalInc = cInc.getDouble(0);
        cInc.close();

        Cursor cExp = db.rawQuery("SELECT COALESCE(SUM(tx.amount), 0) FROM tx WHERE " + SQL_EXPENSE_CONDITION + " AND tx.date >= ? AND tx.date <= ?" + accFilter,
                new String[]{String.valueOf(startTimestamp), String.valueOf(endTimestamp)});
        cExp.moveToFirst();
        double totalExp = cExp.getDouble(0);
        cExp.close();

        double netResult = totalInc - totalExp;

        long diffMillis = Math.max(1, endTimestamp - startTimestamp);
        double daysInRange = Math.max(1.0, Math.ceil(diffMillis / (1000.0 * 60 * 60 * 24)));
        double avgDaily = totalExp / daysInRange;

        Cursor cCat = db.rawQuery("SELECT tx.category, SUM(tx.amount) total FROM tx WHERE " + SQL_EXPENSE_CONDITION + " AND tx.date >= ? AND tx.date <= ?" + accFilter +
                        " GROUP BY tx.category ORDER BY total DESC LIMIT 1",
                new String[]{String.valueOf(startTimestamp), String.valueOf(endTimestamp)});
        String largestCatName = "—";
        double largestCatAmt = 0;
        if (cCat.moveToFirst()) {
            largestCatName = cCat.getString(0);
            largestCatAmt = cCat.getDouble(1);
        }
        cCat.close();

        Cursor cSingle = db.rawQuery("SELECT tx.category, tx.amount FROM tx WHERE " + SQL_EXPENSE_CONDITION + " AND tx.date >= ? AND tx.date <= ?" + accFilter +
                        " ORDER BY tx.amount DESC LIMIT 1",
                new String[]{String.valueOf(startTimestamp), String.valueOf(endTimestamp)});
        String largestExpCat = "—";
        double largestExpAmt = 0;
        if (cSingle.moveToFirst()) {
            largestExpCat = cSingle.getString(0);
            largestExpAmt = cSingle.getDouble(1);
        }
        cSingle.close();

        return new AnalyticsSummary(
                totalInc, totalExp, netResult, avgDaily,
                largestCatName, largestCatAmt, largestExpCat, largestExpAmt
        );
    }

    public Cursor getCategoryBreakdown(long startTimestamp, long endTimestamp, long accountId) {
        SQLiteDatabase db = getReadableDatabase();
        String accFilter = accountId > 0 ? " AND tx.account_id = " + accountId : "";
        return db.rawQuery(
                "SELECT tx.category, SUM(tx.amount) total FROM tx WHERE " + SQL_EXPENSE_CONDITION + " AND tx.date >= ? AND tx.date <= ?" + accFilter +
                        " GROUP BY tx.category ORDER BY total DESC",
                new String[]{String.valueOf(startTimestamp), String.valueOf(endTimestamp)}
        );
    }

    public Cursor getSpendingTypeTotals(long startTimestamp, long endTimestamp, long accountId) {
        SQLiteDatabase db = getReadableDatabase();
        String accFilter = accountId > 0 ? " AND tx.account_id = " + accountId : "";
        return db.rawQuery(
                "SELECT COALESCE(tx.spending_type, 'Необходимые') AS stype, SUM(tx.amount) total FROM tx WHERE " + SQL_EXPENSE_CONDITION + " AND tx.date >= ? AND tx.date <= ?" + accFilter +
                        " GROUP BY stype ORDER BY total DESC",
                new String[]{String.valueOf(startTimestamp), String.valueOf(endTimestamp)}
        );
    }

    // --- CALENDAR OPERATIONS ---

    public Set<Integer> getDaysWithTransactionsForMonth(int year, int month) {
        Set<Integer> days = new HashSet<>();
        Calendar cal = Calendar.getInstance();
        cal.set(Calendar.YEAR, year);
        cal.set(Calendar.MONTH, month);
        cal.set(Calendar.DAY_OF_MONTH, 1);
        cal.set(Calendar.HOUR_OF_DAY, 0);
        cal.set(Calendar.MINUTE, 0);
        cal.set(Calendar.SECOND, 0);
        cal.set(Calendar.MILLISECOND, 0);
        long start = cal.getTimeInMillis();

        cal.set(Calendar.DAY_OF_MONTH, cal.getActualMaximum(Calendar.DAY_OF_MONTH));
        cal.set(Calendar.HOUR_OF_DAY, 23);
        cal.set(Calendar.MINUTE, 59);
        cal.set(Calendar.SECOND, 59);
        cal.set(Calendar.MILLISECOND, 999);
        long end = cal.getTimeInMillis();

        SQLiteDatabase db = getReadableDatabase();
        Cursor c = db.rawQuery("SELECT DISTINCT date FROM tx WHERE date >= ? AND date <= ?",
                new String[]{String.valueOf(start), String.valueOf(end)});

        Calendar tempCal = Calendar.getInstance();
        while (c.moveToNext()) {
            tempCal.setTimeInMillis(c.getLong(0));
            days.add(tempCal.get(Calendar.DAY_OF_MONTH));
        }
        c.close();
        return days;
    }

    public Cursor getTransactionsForDay(long startOfDayTimestamp, long endOfDayTimestamp) {
        SQLiteDatabase db = getReadableDatabase();
        return db.rawQuery(
                "SELECT tx.id, tx.amount, tx.type, tx.category, tx.note, tx.date, tx.account_id, " +
                        "COALESCE(account.name, 'Основной счёт') AS account_name, " +
                        "COALESCE(account.color, '#2563EB') AS account_color, " +
                        "COALESCE(tx.is_recurring, 0) AS is_recurring, " +
                        "COALESCE(tx.spending_type, 'Необходимые') AS spending_type, " +
                        "COALESCE(tx.target_account_id, 0) AS target_account_id, " +
                        "COALESCE(target_acc.name, '') AS target_account_name, " +
                        "COALESCE(account.type, '') AS account_type " +
                        "FROM tx LEFT JOIN account ON tx.account_id = account.id " +
                        "LEFT JOIN account target_acc ON tx.target_account_id = target_acc.id " +
                        "WHERE tx.date >= ? AND tx.date <= ? " +
                        "ORDER BY tx.date DESC, tx.created_at DESC, tx.id DESC",
                new String[]{String.valueOf(startOfDayTimestamp), String.valueOf(endOfDayTimestamp)}
        );
    }

    // --- SMART SPENDING CLASSIFICATION ---

    public String predictSpendingType(String category, String note, boolean isRecurring) {
        if (isRecurring) {
            return "Регулярные";
        }

        SQLiteDatabase db = getReadableDatabase();
        Cursor c = db.rawQuery("SELECT spending_type FROM user_classification_rules WHERE category=?",
                new String[]{category});
        if (c.moveToFirst()) {
            String learned = c.getString(0);
            c.close();
            return learned;
        }
        c.close();

        if (note != null) {
            String lower = note.toLowerCase();
            if (lower.contains("импульс") || lower.contains("спонтан") || lower.contains("скидка") || lower.contains("распродаж")) {
                return "Импульсивные";
            }
        }

        if ("Продукты".equalsIgnoreCase(category) || "Жильё".equalsIgnoreCase(category) ||
                "Здоровье".equalsIgnoreCase(category) || "Образование".equalsIgnoreCase(category) ||
                "Транспорт".equalsIgnoreCase(category) || "Еда".equalsIgnoreCase(category)) {
            return "Необходимые";
        } else if ("Развлечения".equalsIgnoreCase(category) || "Такси".equalsIgnoreCase(category) ||
                "Покупки".equalsIgnoreCase(category) || "Подписки".equalsIgnoreCase(category)) {
            return "Желания";
        }

        return "Необходимые";
    }

    public void learnUserClassificationRule(String category, String spendingType) {
        SQLiteDatabase db = getWritableDatabase();
        ContentValues v = new ContentValues();
        v.put("category", category);
        v.put("spending_type", spendingType);
        db.insertWithOnConflict("user_classification_rules", null, v, SQLiteDatabase.CONFLICT_REPLACE);
    }

    public Cursor getSpendingTypeTotalsForMonth() {
        Calendar z = Calendar.getInstance();
        z.set(Calendar.DAY_OF_MONTH, 1);
        z.set(Calendar.HOUR_OF_DAY, 0);
        z.set(Calendar.MINUTE, 0);
        z.set(Calendar.SECOND, 0);
        z.set(Calendar.MILLISECOND, 0);

        SQLiteDatabase db = getReadableDatabase();
        return db.rawQuery(
                "SELECT COALESCE(tx.spending_type, 'Необходимые') AS stype, SUM(tx.amount) total " +
                        "FROM tx WHERE " + SQL_EXPENSE_CONDITION + " AND tx.date>=? GROUP BY stype ORDER BY total DESC",
                new String[]{String.valueOf(z.getTimeInMillis())}
        );
    }

    // --- SAVINGS RECOMMENDATION ---

    public SavingsRecommendation getSavingsRecommendation(double goalTarget, double goalSaved, long targetDateTimestamp) {
        double inc = monthSum("income");
        double exp = monthSum("expense");
        double recExp = getMonthlyRecurringExpenseTotal();

        double netDisposable = Math.max(0, inc - recExp);

        double recommendedMonthly;
        if (netDisposable > 0) {
            recommendedMonthly = netDisposable * 0.20;
        } else {
            double netCashFlow = Math.max(0, inc - exp);
            recommendedMonthly = netCashFlow * 0.20;
        }

        double recommendedWeekly = recommendedMonthly / 4.33;
        double remainingEveryday = Math.max(0, inc - recExp - recommendedMonthly);

        double neededToSave = Math.max(0, goalTarget - goalSaved);
        double requiredMonthly = 0;
        double requiredWeekly = 0;
        boolean isUnrealistic = false;

        if (neededToSave > 0 && targetDateTimestamp > System.currentTimeMillis()) {
            long diffMillis = targetDateTimestamp - System.currentTimeMillis();
            double monthsRemaining = Math.max(1.0, diffMillis / (1000.0 * 60 * 60 * 24 * 30.4375));
            double weeksRemaining = Math.max(1.0, diffMillis / (1000.0 * 60 * 60 * 24 * 7.0));

            requiredMonthly = neededToSave / monthsRemaining;
            requiredWeekly = neededToSave / weeksRemaining;

            if (recommendedMonthly > 0 && requiredMonthly > recommendedMonthly * 1.5) {
                isUnrealistic = true;
            } else if (netDisposable > 0 && requiredMonthly > netDisposable * 0.5) {
                isUnrealistic = true;
            }
        }

        StringBuilder explanation = new StringBuilder();
        explanation.append("🔍 Прозрачный расчёт сбережений:\n");
        explanation.append("• Доходы за месяц: ").append(money(inc)).append("\n");
        explanation.append("• Обязательные регулярные платежи: ").append(money(recExp)).append("\n");
        explanation.append("• Свободный остаток: ").append(money(netDisposable)).append("\n");
        explanation.append("• Рекомендуемая норма сбережений (20%): ").append(money(recommendedMonthly)).append(" / мес (").append(money(recommendedWeekly)).append(" / нед)\n");
        explanation.append("• Доступно на повседневные расходы: ").append(money(remainingEveryday));

        return new SavingsRecommendation(
                inc, exp, recExp, netDisposable,
                recommendedMonthly, recommendedWeekly, remainingEveryday,
                isUnrealistic, requiredMonthly, requiredWeekly, explanation.toString()
        );
    }

    // --- FINANCIAL FORECAST ---

    public FinancialForecast getFinancialForecast() {
        double currentMoney = getTotalPositiveBalance();
        double monthIncome = monthSum("income");
        double monthExpense = monthSum("expense");

        Calendar cal = Calendar.getInstance();
        int currentDay = cal.get(Calendar.DAY_OF_MONTH);
        int totalDaysInMonth = cal.getActualMaximum(Calendar.DAY_OF_MONTH);
        int daysElapsed = Math.max(1, currentDay);
        int daysRemaining = Math.max(0, totalDaysInMonth - currentDay);

        double averageDaily = monthExpense / daysElapsed;
        double paceSpending = averageDaily * daysRemaining;

        cal.set(Calendar.HOUR_OF_DAY, 23);
        cal.set(Calendar.MINUTE, 59);
        cal.set(Calendar.SECOND, 59);
        cal.set(Calendar.DAY_OF_MONTH, totalDaysInMonth);
        long endOfMonthTimestamp = cal.getTimeInMillis();
        long now = System.currentTimeMillis();

        SQLiteDatabase db = getReadableDatabase();
        Cursor c = db.rawQuery(
                "SELECT COALESCE(SUM(amount), 0) FROM recurring_tx WHERE is_active = 1 AND type = 'expense' AND next_date > ? AND next_date <= ?",
                new String[]{String.valueOf(now), String.valueOf(endOfMonthTimestamp)}
        );
        c.moveToFirst();
        double upcomingRecurring = c.getDouble(0);
        c.close();

        double totalEstimatedSpending = paceSpending + upcomingRecurring;
        double estimatedEndOfMonthBalance = currentMoney - totalEstimatedSpending;

        boolean isLimitedData = (daysElapsed < 3 || (monthExpense == 0 && monthIncome == 0));

        return new FinancialForecast(
                currentMoney, monthIncome, monthExpense,
                daysElapsed, daysRemaining, totalDaysInMonth,
                averageDaily, paceSpending, upcomingRecurring,
                totalEstimatedSpending, estimatedEndOfMonthBalance, isLimitedData
        );
    }

    // --- RECURRING TRANSACTIONS OPERATIONS ---

    public long addRecurringTransaction(double amount, String type, String cat, String note,
                                         long accountId, String frequency, long startDate, long endDate) {
        SQLiteDatabase db = getWritableDatabase();
        ContentValues v = new ContentValues();
        v.put("amount", amount);
        v.put("type", type);
        v.put("category", cat);
        v.put("note", note);
        v.put("account_id", accountId);
        v.put("frequency", frequency);
        v.put("start_date", startDate);
        v.put("end_date", endDate);
        v.put("next_date", startDate);
        v.put("last_date", 0);
        v.put("is_active", 1);
        long id = db.insert("recurring_tx", null, v);

        processDueRecurringTransactions();
        return id;
    }

    public void updateRecurringTransaction(long id, double amount, String type, String cat, String note,
                                            long accountId, String frequency, long startDate, long endDate,
                                            long nextDate, boolean isActive) {
        SQLiteDatabase db = getWritableDatabase();
        ContentValues v = new ContentValues();
        v.put("amount", amount);
        v.put("type", type);
        v.put("category", cat);
        v.put("note", note);
        v.put("account_id", accountId);
        v.put("frequency", frequency);
        v.put("start_date", startDate);
        v.put("end_date", endDate);
        v.put("next_date", nextDate);
        v.put("is_active", isActive ? 1 : 0);
        db.update("recurring_tx", v, "id=?", new String[]{String.valueOf(id)});

        processDueRecurringTransactions();
    }

    public void setRecurringActive(long id, boolean isActive) {
        SQLiteDatabase db = getWritableDatabase();
        ContentValues v = new ContentValues();
        v.put("is_active", isActive ? 1 : 0);
        db.update("recurring_tx", v, "id=?", new String[]{String.valueOf(id)});
        if (isActive) {
            processDueRecurringTransactions();
        }
    }

    public void deleteRecurringTransaction(long id) {
        SQLiteDatabase db = getWritableDatabase();
        db.delete("recurring_tx", "id=?", new String[]{String.valueOf(id)});
    }

    public List<RecurringTransaction> getAllRecurringTransactions() {
        List<RecurringTransaction> list = new ArrayList<>();
        SQLiteDatabase db = getReadableDatabase();
        Cursor c = db.rawQuery(
                "SELECT r.id, r.amount, r.type, r.category, r.note, r.account_id, " +
                        "COALESCE(a.name, 'Основной счёт') AS account_name, " +
                        "r.frequency, r.start_date, r.end_date, r.next_date, r.last_date, r.is_active " +
                        "FROM recurring_tx r LEFT JOIN account a ON r.account_id = a.id " +
                        "ORDER BY r.id DESC", null);
        while (c.moveToNext()) {
            list.add(new RecurringTransaction(
                    c.getLong(0),
                    c.getDouble(1),
                    c.getString(2),
                    c.getString(3),
                    c.getString(4),
                    c.getLong(5),
                    c.getString(6),
                    c.getString(7),
                    c.getLong(8),
                    c.getLong(9),
                    c.getLong(10),
                    c.getLong(11),
                    c.getInt(12) == 1
            ));
        }
        c.close();
        return list;
    }

    public RecurringTransaction getRecurringTransaction(long id) {
        SQLiteDatabase db = getReadableDatabase();
        Cursor c = db.rawQuery(
                "SELECT r.id, r.amount, r.type, r.category, r.note, r.account_id, " +
                        "COALESCE(a.name, 'Основной счёт') AS account_name, " +
                        "r.frequency, r.start_date, r.end_date, r.next_date, r.last_date, r.is_active " +
                        "FROM recurring_tx r LEFT JOIN account a ON r.account_id = a.id " +
                        "WHERE r.id=?", new String[]{String.valueOf(id)});
        RecurringTransaction rt = null;
        if (c.moveToFirst()) {
            rt = new RecurringTransaction(
                    c.getLong(0),
                    c.getDouble(1),
                    c.getString(2),
                    c.getString(3),
                    c.getString(4),
                    c.getLong(5),
                    c.getString(6),
                    c.getString(7),
                    c.getLong(8),
                    c.getLong(9),
                    c.getLong(10),
                    c.getLong(11),
                    c.getInt(12) == 1
            );
        }
        c.close();
        return rt;
    }

    public double getMonthlyRecurringExpenseTotal() {
        SQLiteDatabase db = getReadableDatabase();
        Cursor c = db.rawQuery(
                "SELECT amount, frequency FROM recurring_tx WHERE is_active = 1 AND type = 'expense'", null);
        double totalMonthly = 0;
        while (c.moveToNext()) {
            double amount = c.getDouble(0);
            String freq = c.getString(1);
            if ("Ежемесячно".equalsIgnoreCase(freq) || "monthly".equalsIgnoreCase(freq)) {
                totalMonthly += amount;
            } else if ("Еженедельно".equalsIgnoreCase(freq) || "weekly".equalsIgnoreCase(freq)) {
                totalMonthly += amount * 4.33;
            } else if ("Ежедневно".equalsIgnoreCase(freq) || "daily".equalsIgnoreCase(freq)) {
                totalMonthly += amount * 30;
            } else if ("Ежегодно".equalsIgnoreCase(freq) || "yearly".equalsIgnoreCase(freq)) {
                totalMonthly += amount / 12;
            }
        }
        c.close();
        return totalMonthly;
    }

    public void processDueRecurringTransactions() {
        if (isPairedWithServer()) {
            // The server scheduler is the source of truth; local generation would duplicate
            // operations. Offline fallback is handled by RecurringPaymentWorker through
            // SyncRepository.processDueRecurringFallback().
            Log.d("DB", "recurring: skip local generation (server is source of truth)");
            return;
        }

        SQLiteDatabase db = getWritableDatabase();
        long now = System.currentTimeMillis();

        Cursor c = db.rawQuery(
                "SELECT id, amount, type, category, note, account_id, frequency, start_date, end_date, next_date " +
                        "FROM recurring_tx WHERE is_active = 1 AND next_date <= ?",
                new String[]{String.valueOf(now)}
        );

        while (c.moveToNext()) {
            long recId = c.getLong(0);
            double amount = c.getDouble(1);
            String type = c.getString(2);
            String cat = c.getString(3);
            String note = c.getString(4);
            long accountId = c.getLong(5);
            String frequency = c.getString(6);
            long endDate = c.getLong(8);
            long nextDate = c.getLong(9);

            if (endDate > 0 && nextDate > endDate) {
                ContentValues disableVal = new ContentValues();
                disableVal.put("is_active", 0);
                db.update("recurring_tx", disableVal, "id=?", new String[]{String.valueOf(recId)});
                continue;
            }

            Cursor check = db.rawQuery("SELECT id FROM tx WHERE recurring_id = ? AND date = ?",
                    new String[]{String.valueOf(recId), String.valueOf(nextDate)});
            boolean alreadyGenerated = check.moveToFirst();
            check.close();

            if (!alreadyGenerated) {
                String txNote = (note != null && !note.trim().isEmpty()) ? note + " (Авто)" : "Автоматический платёж";
                String predictedSpendingType = predictSpendingType(cat, txNote, true);
                addTransactionInternal(db, amount, type, cat, txNote, accountId, nextDate, recId, 1, predictedSpendingType);
            }

            long newNextDate = calculateNextDate(nextDate, frequency);

            ContentValues updateVal = new ContentValues();
            updateVal.put("last_date", nextDate);
            updateVal.put("next_date", newNextDate);
            if (endDate > 0 && newNextDate > endDate) {
                updateVal.put("is_active", 0);
            }
            db.update("recurring_tx", updateVal, "id=?", new String[]{String.valueOf(recId)});
        }
        c.close();
    }

    public static long calculateNextDate(long currentDate, String frequency) {
        Calendar cal = Calendar.getInstance();
        cal.setTimeInMillis(currentDate);
        if ("Ежедневно".equalsIgnoreCase(frequency) || "daily".equalsIgnoreCase(frequency)) {
            cal.add(Calendar.DAY_OF_YEAR, 1);
        } else if ("Еженедельно".equalsIgnoreCase(frequency) || "weekly".equalsIgnoreCase(frequency)) {
            cal.add(Calendar.WEEK_OF_YEAR, 1);
        } else if ("Ежегодно".equalsIgnoreCase(frequency) || "yearly".equalsIgnoreCase(frequency)) {
            cal.add(Calendar.YEAR, 1);
        } else {
            cal.add(Calendar.MONTH, 1);
        }
        return cal.getTimeInMillis();
    }

    private boolean isPairedWithServer() {
        try {
            return com.andrew.fintrack.auth.AuthManager.getInstance(appContext).isPaired();
        } catch (Exception e) {
            return false;
        }
    }

    /** True when a transaction for this recurring template and date already exists. */
    public boolean hasRecurringOccurrence(long recurringId, long dateTimestamp) {
        Cursor c = getReadableDatabase().rawQuery(
                "SELECT 1 FROM tx WHERE recurring_id = ? AND date = ? LIMIT 1",
                new String[]{String.valueOf(recurringId), String.valueOf(dateTimestamp)});
        try {
            return c.moveToFirst();
        } finally {
            c.close();
        }
    }

    /**
     * Updates the recurring schedule without triggering local generation.
     * Used by the offline fallback that writes its own outbox operations.
     */    public void updateRecurringSchedule(long id, long lastDate, long nextDate, boolean isActive) {
        ContentValues v = new ContentValues();
        v.put("last_date", lastDate);
        v.put("next_date", nextDate);
        v.put("is_active", isActive ? 1 : 0);
        getWritableDatabase().update("recurring_tx", v, "id=?", new String[]{String.valueOf(id)});
    }

    /** Marks a locally generated transaction as belonging to a recurring template. */
    public void markTransactionRecurring(long txId, long recurringId) {
        ContentValues v = new ContentValues();
        v.put("recurring_id", recurringId);
        v.put("is_recurring", 1);
        getWritableDatabase().update("tx", v, "id=?", new String[]{String.valueOf(txId)});
    }

    private void addTransactionInternal(SQLiteDatabase db, double amount, String type, String cat, String note,
                                         long accountId, long dateTimestamp, long recurringId, int isRecurring, String spendingType) {
        db.beginTransaction();
        try {
            ContentValues v = new ContentValues();
            v.put("amount", amount);
            v.put("type", type);
            v.put("category", cat);
            v.put("note", note);
            v.put("date", dateTimestamp > 0 ? dateTimestamp : System.currentTimeMillis());
            v.put("created_at", System.currentTimeMillis());
            v.put("account_id", accountId);
            v.put("recurring_id", recurringId);
            v.put("is_recurring", isRecurring);
            v.put("spending_type", spendingType != null ? spendingType : "Необходимые");
            db.insert("tx", null, v);

            Account acc = getAccount(accountId);
            boolean isCredit = acc != null && acc.isCreditCard();

            if ("expense".equalsIgnoreCase(type)) {
                if (isCredit) {
                    db.execSQL("UPDATE account SET balance = balance + ? WHERE id = ?", new Object[]{amount, accountId});
                } else {
                    db.execSQL("UPDATE account SET balance = balance - ? WHERE id = ?", new Object[]{amount, accountId});
                }
            } else {
                if (isCredit) {
                    db.execSQL("UPDATE account SET balance = balance - ? WHERE id = ?", new Object[]{amount, accountId});
                } else {
                    db.execSQL("UPDATE account SET balance = balance + ? WHERE id = ?", new Object[]{amount, accountId});
                }
            }

            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }
    }

    // --- TRANSACTIONS OPERATIONS ---

    public long addTransaction(double amount, String type, String cat, String note, long accountId) {
        return addTransaction(amount, type, cat, note, accountId, System.currentTimeMillis(), "Необходимые");
    }

    public long addTransaction(double amount, String type, String cat, String note, long accountId, long dateTimestamp) {
        return addTransaction(amount, type, cat, note, accountId, dateTimestamp, "Необходимые");
    }

    public long addTransaction(double amount, String type, String cat, String note, long accountId, long dateTimestamp, String spendingType) {
        SQLiteDatabase db = getWritableDatabase();
        db.beginTransaction();
        long txId;
        try {
            ContentValues v = new ContentValues();
            v.put("amount", amount);
            v.put("type", type);
            v.put("category", cat);
            v.put("note", note);
            v.put("date", dateTimestamp > 0 ? dateTimestamp : System.currentTimeMillis());
            v.put("created_at", System.currentTimeMillis());
            v.put("account_id", accountId);
            v.put("is_recurring", 0);
            v.put("spending_type", spendingType != null ? spendingType : "Необходимые");
            txId = db.insert("tx", null, v);

            Account acc = getAccount(accountId);
            boolean isCredit = acc != null && acc.isCreditCard();

            if ("expense".equalsIgnoreCase(type)) {
                if (isCredit) {
                    db.execSQL("UPDATE account SET balance = balance + ? WHERE id = ?", new Object[]{amount, accountId});
                } else {
                    db.execSQL("UPDATE account SET balance = balance - ? WHERE id = ?", new Object[]{amount, accountId});
                }
            } else {
                if (isCredit) {
                    db.execSQL("UPDATE account SET balance = balance - ? WHERE id = ?", new Object[]{amount, accountId});
                } else {
                    db.execSQL("UPDATE account SET balance = balance + ? WHERE id = ?", new Object[]{amount, accountId});
                }
            }

            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }
        return txId;
    }

    public void updateTransaction(long txId, double newAmount, String newType, String newCat, String newNote, long newAccountId) {
        updateTransaction(txId, newAmount, newType, newCat, newNote, newAccountId, 0, 0, "Необходимые");
    }

    public void updateTransaction(long txId, double newAmount, String newType, String newCat, String newNote, long newAccountId, long newDateTimestamp) {
        updateTransaction(txId, newAmount, newType, newCat, newNote, newAccountId, 0, newDateTimestamp, "Необходимые");
    }

    public void updateTransaction(long txId, double newAmount, String newType, String newCat, String newNote, long newAccountId, long newTargetAccountId, long newDateTimestamp, String newSpendingType) {
        SQLiteDatabase db = getWritableDatabase();
        db.beginTransaction();
        try {
            Cursor c = db.rawQuery("SELECT amount, type, account_id, COALESCE(target_account_id, 0), COALESCE(note, '') FROM tx WHERE id = ?",
                    new String[]{String.valueOf(txId)});
            if (c.moveToFirst()) {
                double oldAmount = c.getDouble(0);
                String oldType = c.getString(1);
                long oldAccountId = c.getLong(2);
                long oldTargetAccountId = c.getLong(3);
                String oldNote = c.getString(4);

                boolean isOldGoalDeposit = "goal_deposit".equalsIgnoreCase(oldType) ||
                        ("transfer".equalsIgnoreCase(oldType) && oldTargetAccountId <= 0 && oldNote.startsWith("Пополнение цели"));
                boolean isOldGoalWithdraw = "goal_withdraw".equalsIgnoreCase(oldType) ||
                        ("transfer".equalsIgnoreCase(oldType) && oldTargetAccountId <= 0 && oldNote.startsWith("Снятие из цели"));

                // Reverse old transaction effects
                if (isOldGoalDeposit) {
                    Account oldSourceAcc = getAccount(oldAccountId);
                    if (oldSourceAcc != null) {
                        if (oldSourceAcc.isCreditCard()) {
                            db.execSQL("UPDATE account SET balance = balance - ? WHERE id = ?", new Object[]{oldAmount, oldAccountId});
                        } else {
                            db.execSQL("UPDATE account SET balance = balance + ? WHERE id = ?", new Object[]{oldAmount, oldAccountId});
                        }
                    }
                    long gId = oldTargetAccountId > 0 ? oldTargetAccountId : findGoalIdFromNote(db, oldNote);
                    if (gId > 0) {
                        Goal g = getGoal(gId);
                        if (g != null) {
                            double newSaved = Math.max(0, g.getSavedAmount() - oldAmount);
                            boolean completed = newSaved >= g.getTargetAmount();
                            ContentValues v = new ContentValues();
                            v.put("saved_amount", newSaved);
                            v.put("is_completed", completed ? 1 : 0);
                            db.update("goals", v, "id=?", new String[]{String.valueOf(gId)});
                            saveGoal(g.getName(), g.getTargetAmount(), newSaved, g.getTargetDate());
                        }
                    }
                } else if (isOldGoalWithdraw) {
                    long gId = oldTargetAccountId > 0 ? oldTargetAccountId : findGoalIdFromNote(db, oldNote);
                    if (gId > 0) {
                        Goal g = getGoal(gId);
                        if (g != null) {
                            double newSaved = g.getSavedAmount() + oldAmount;
                            boolean completed = newSaved >= g.getTargetAmount();
                            ContentValues v = new ContentValues();
                            v.put("saved_amount", newSaved);
                            v.put("is_completed", completed ? 1 : 0);
                            db.update("goals", v, "id=?", new String[]{String.valueOf(gId)});
                            saveGoal(g.getName(), g.getTargetAmount(), newSaved, g.getTargetDate());
                        }
                    }
                    Account oldSourceAcc = getAccount(oldAccountId);
                    if (oldSourceAcc != null) {
                        if (oldSourceAcc.isCreditCard()) {
                            db.execSQL("UPDATE account SET balance = balance + ? WHERE id = ?", new Object[]{oldAmount, oldAccountId});
                        } else {
                            db.execSQL("UPDATE account SET balance = balance - ? WHERE id = ?", new Object[]{oldAmount, oldAccountId});
                        }
                    }
                } else if ("transfer".equalsIgnoreCase(oldType) || "credit_payment".equalsIgnoreCase(oldType)) {
                    Account oldSourceAcc = getAccount(oldAccountId);
                    if (oldSourceAcc != null) {
                        if (oldSourceAcc.isCreditCard()) {
                            db.execSQL("UPDATE account SET balance = balance - ? WHERE id = ?", new Object[]{oldAmount, oldAccountId});
                        } else {
                            db.execSQL("UPDATE account SET balance = balance + ? WHERE id = ?", new Object[]{oldAmount, oldAccountId});
                        }
                    }
                    if (oldTargetAccountId > 0) {
                        Account oldTargetAcc = getAccount(oldTargetAccountId);
                        if (oldTargetAcc != null) {
                            if (oldTargetAcc.isCreditCard()) {
                                db.execSQL("UPDATE account SET balance = balance + ? WHERE id = ?", new Object[]{oldAmount, oldTargetAccountId});
                            } else {
                                db.execSQL("UPDATE account SET balance = balance - ? WHERE id = ?", new Object[]{oldAmount, oldTargetAccountId});
                            }
                        }
                    }
                } else {
                    Account oldAcc = getAccount(oldAccountId);
                    boolean isOldCredit = oldAcc != null && oldAcc.isCreditCard();
                    if ("expense".equalsIgnoreCase(oldType)) {
                        if (isOldCredit) {
                            db.execSQL("UPDATE account SET balance = balance - ? WHERE id = ?", new Object[]{oldAmount, oldAccountId});
                        } else {
                            db.execSQL("UPDATE account SET balance = balance + ? WHERE id = ?", new Object[]{oldAmount, oldAccountId});
                        }
                    } else {
                        if (isOldCredit) {
                            db.execSQL("UPDATE account SET balance = balance + ? WHERE id = ?", new Object[]{oldAmount, oldAccountId});
                        } else {
                            db.execSQL("UPDATE account SET balance = balance - ? WHERE id = ?", new Object[]{oldAmount, oldAccountId});
                        }
                    }
                }

                // Apply new transaction effects
                if ("goal_deposit".equalsIgnoreCase(newType)) {
                    Account newSourceAcc = getAccount(newAccountId);
                    if (newSourceAcc != null) {
                        if (newSourceAcc.isCreditCard()) {
                            db.execSQL("UPDATE account SET balance = balance + ? WHERE id = ?", new Object[]{newAmount, newAccountId});
                        } else {
                            db.execSQL("UPDATE account SET balance = balance - ? WHERE id = ?", new Object[]{newAmount, newAccountId});
                        }
                    }
                    if (newTargetAccountId > 0) {
                        Goal g = getGoal(newTargetAccountId);
                        if (g != null) {
                            double newSaved = g.getSavedAmount() + newAmount;
                            boolean completed = newSaved >= g.getTargetAmount();
                            ContentValues vG = new ContentValues();
                            vG.put("saved_amount", newSaved);
                            vG.put("is_completed", completed ? 1 : 0);
                            db.update("goals", vG, "id=?", new String[]{String.valueOf(newTargetAccountId)});
                            saveGoal(g.getName(), g.getTargetAmount(), newSaved, g.getTargetDate());
                        }
                    }
                } else if ("goal_withdraw".equalsIgnoreCase(newType)) {
                    if (newTargetAccountId > 0) {
                        Goal g = getGoal(newTargetAccountId);
                        if (g != null) {
                            double newSaved = Math.max(0, g.getSavedAmount() - newAmount);
                            boolean completed = newSaved >= g.getTargetAmount();
                            ContentValues vG = new ContentValues();
                            vG.put("saved_amount", newSaved);
                            vG.put("is_completed", completed ? 1 : 0);
                            db.update("goals", vG, "id=?", new String[]{String.valueOf(newTargetAccountId)});
                            saveGoal(g.getName(), g.getTargetAmount(), newSaved, g.getTargetDate());
                        }
                    }
                    Account newSourceAcc = getAccount(newAccountId);
                    if (newSourceAcc != null) {
                        if (newSourceAcc.isCreditCard()) {
                            db.execSQL("UPDATE account SET balance = balance - ? WHERE id = ?", new Object[]{newAmount, newAccountId});
                        } else {
                            db.execSQL("UPDATE account SET balance = balance + ? WHERE id = ?", new Object[]{newAmount, newAccountId});
                        }
                    }
                } else if ("transfer".equalsIgnoreCase(newType) || "credit_payment".equalsIgnoreCase(newType)) {
                    Account newSourceAcc = getAccount(newAccountId);
                    if (newSourceAcc != null) {
                        if (newSourceAcc.isCreditCard()) {
                            db.execSQL("UPDATE account SET balance = balance + ? WHERE id = ?", new Object[]{newAmount, newAccountId});
                        } else {
                            db.execSQL("UPDATE account SET balance = balance - ? WHERE id = ?", new Object[]{newAmount, newAccountId});
                        }
                    }
                    if (newTargetAccountId > 0) {
                        Account newTargetAcc = getAccount(newTargetAccountId);
                        if (newTargetAcc != null) {
                            if (newTargetAcc.isCreditCard()) {
                                db.execSQL("UPDATE account SET balance = balance - ? WHERE id = ?", new Object[]{newAmount, newTargetAccountId});
                            } else {
                                db.execSQL("UPDATE account SET balance = balance + ? WHERE id = ?", new Object[]{newAmount, newTargetAccountId});
                            }
                        }
                    }
                } else {
                    Account newAcc = getAccount(newAccountId);
                    boolean isNewCredit = newAcc != null && newAcc.isCreditCard();
                    if ("expense".equalsIgnoreCase(newType)) {
                        if (isNewCredit) {
                            db.execSQL("UPDATE account SET balance = balance + ? WHERE id = ?", new Object[]{newAmount, newAccountId});
                        } else {
                            db.execSQL("UPDATE account SET balance = balance - ? WHERE id = ?", new Object[]{newAmount, newAccountId});
                        }
                    } else {
                        if (isNewCredit) {
                            db.execSQL("UPDATE account SET balance = balance - ? WHERE id = ?", new Object[]{newAmount, newAccountId});
                        } else {
                            db.execSQL("UPDATE account SET balance = balance + ? WHERE id = ?", new Object[]{newAmount, newAccountId});
                        }
                    }
                }

                ContentValues v = new ContentValues();
                v.put("amount", newAmount);
                v.put("type", newType);
                v.put("category", newCat);
                v.put("note", newNote);
                v.put("account_id", newAccountId);
                v.put("target_account_id", newTargetAccountId);
                v.put("spending_type", newSpendingType != null ? newSpendingType : "Необходимые");
                if (newDateTimestamp > 0) {
                    v.put("date", newDateTimestamp);
                }
                db.update("tx", v, "id=?", new String[]{String.valueOf(txId)});
            }
            c.close();

            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }
    }

    public void deleteTransaction(long txId) {
        SQLiteDatabase db = getWritableDatabase();
        db.beginTransaction();
        try {
            Cursor cDR = db.rawQuery("SELECT id, debt_id, amount FROM debt_repayments WHERE tx_id = ?",
                    new String[]{String.valueOf(txId)});
            if (cDR.moveToFirst()) {
                long drId = cDR.getLong(0);
                long debtId = cDR.getLong(1);
                double drAmount = cDR.getDouble(2);
                cDR.close();

                Cursor cTx = db.rawQuery("SELECT account_id FROM tx WHERE id = ?", new String[]{String.valueOf(txId)});
                long accountId = 0;
                if (cTx.moveToFirst()) {
                    accountId = cTx.getLong(0);
                }
                cTx.close();

                Debt d = getDebt(debtId);
                if (d != null) {
                    double newRemaining = d.getRemainingAmount() + drAmount;
                    ContentValues vD = new ContentValues();
                    vD.put("remaining_amount", newRemaining);
                    vD.put("status", newRemaining > 0.001 ? "active" : "repaid");
                    db.update("debts", vD, "id=?", new String[]{String.valueOf(debtId)});

                    Account acc = getAccount(accountId);
                    if (acc != null) {
                        if (d.isIOwe()) {
                            if (acc.isCreditCard()) {
                                db.execSQL("UPDATE account SET balance = balance - ? WHERE id = ?", new Object[]{drAmount, accountId});
                            } else {
                                db.execSQL("UPDATE account SET balance = balance + ? WHERE id = ?", new Object[]{drAmount, accountId});
                            }
                        } else {
                            if (acc.isCreditCard()) {
                                db.execSQL("UPDATE account SET balance = balance + ? WHERE id = ?", new Object[]{drAmount, accountId});
                            } else {
                                db.execSQL("UPDATE account SET balance = balance - ? WHERE id = ?", new Object[]{drAmount, accountId});
                            }
                        }
                    }
                }

                db.delete("debt_repayments", "id=?", new String[]{String.valueOf(drId)});
                db.delete("tx", "id=?", new String[]{String.valueOf(txId)});
                db.setTransactionSuccessful();
                return;
            }
            cDR.close();

            Cursor c = db.rawQuery("SELECT amount, type, account_id, COALESCE(target_account_id, 0), COALESCE(note, '') FROM tx WHERE id = ?",
                    new String[]{String.valueOf(txId)});
            if (c.moveToFirst()) {
                double amount = c.getDouble(0);
                String type = c.getString(1);
                long accountId = c.getLong(2);
                long targetAccountId = c.getLong(3);
                String note = c.getString(4);

                boolean isGoalDeposit = "goal_deposit".equalsIgnoreCase(type) ||
                        ("transfer".equalsIgnoreCase(type) && note.startsWith("Пополнение цели"));
                boolean isGoalWithdraw = "goal_withdraw".equalsIgnoreCase(type) ||
                        ("transfer".equalsIgnoreCase(type) && note.startsWith("Снятие из цели"));

                if (isGoalDeposit) {
                    Account acc = getAccount(accountId);
                    if (acc != null) {
                        if (acc.isCreditCard()) {
                            db.execSQL("UPDATE account SET balance = balance - ? WHERE id = ?", new Object[]{amount, accountId});
                        } else {
                            db.execSQL("UPDATE account SET balance = balance + ? WHERE id = ?", new Object[]{amount, accountId});
                        }
                    }

                    long gId = targetAccountId > 0 ? targetAccountId : findGoalIdFromNote(db, note);
                    if (gId > 0) {
                        Goal g = getGoal(gId);
                        if (g != null) {
                            double newSaved = Math.max(0, g.getSavedAmount() - amount);
                            boolean completed = newSaved >= g.getTargetAmount();
                            ContentValues v = new ContentValues();
                            v.put("saved_amount", newSaved);
                            v.put("is_completed", completed ? 1 : 0);
                            if (!completed && "completed".equalsIgnoreCase(g.getStatus())) {
                                v.put("status", "active");
                            }
                            db.update("goals", v, "id=?", new String[]{String.valueOf(gId)});
                            saveGoal(g.getName(), g.getTargetAmount(), newSaved, g.getTargetDate());
                        }
                    }

                } else if (isGoalWithdraw) {
                    long gId = targetAccountId > 0 ? targetAccountId : findGoalIdFromNote(db, note);
                    if (gId > 0) {
                        Goal g = getGoal(gId);
                        if (g != null) {
                            double newSaved = g.getSavedAmount() + amount;
                            boolean completed = newSaved >= g.getTargetAmount();
                            ContentValues v = new ContentValues();
                            v.put("saved_amount", newSaved);
                            v.put("is_completed", completed ? 1 : 0);
                            if (completed) {
                                v.put("status", "completed");
                            }
                            db.update("goals", v, "id=?", new String[]{String.valueOf(gId)});
                            saveGoal(g.getName(), g.getTargetAmount(), newSaved, g.getTargetDate());
                        }
                    }

                    Account acc = getAccount(accountId);
                    if (acc != null) {
                        if (acc.isCreditCard()) {
                            db.execSQL("UPDATE account SET balance = balance + ? WHERE id = ?", new Object[]{amount, accountId});
                        } else {
                            db.execSQL("UPDATE account SET balance = balance - ? WHERE id = ?", new Object[]{amount, accountId});
                        }
                    }

                } else if ("transfer".equalsIgnoreCase(type) || "credit_payment".equalsIgnoreCase(type)) {
                    Account srcAcc = getAccount(accountId);
                    if (srcAcc != null) {
                        if (srcAcc.isCreditCard()) {
                            db.execSQL("UPDATE account SET balance = balance - ? WHERE id = ?", new Object[]{amount, accountId});
                        } else {
                            db.execSQL("UPDATE account SET balance = balance + ? WHERE id = ?", new Object[]{amount, accountId});
                        }
                    }
                    if (targetAccountId > 0) {
                        Account tgtAcc = getAccount(targetAccountId);
                        if (tgtAcc != null) {
                            if (tgtAcc.isCreditCard()) {
                                db.execSQL("UPDATE account SET balance = balance + ? WHERE id = ?", new Object[]{amount, targetAccountId});
                            } else {
                                db.execSQL("UPDATE account SET balance = balance - ? WHERE id = ?", new Object[]{amount, targetAccountId});
                            }
                        }
                    }
                } else {
                    Account acc = getAccount(accountId);
                    boolean isCredit = acc != null && acc.isCreditCard();
                    if ("expense".equalsIgnoreCase(type)) {
                        if (isCredit) {
                            db.execSQL("UPDATE account SET balance = balance - ? WHERE id = ?", new Object[]{amount, accountId});
                        } else {
                            db.execSQL("UPDATE account SET balance = balance + ? WHERE id = ?", new Object[]{amount, accountId});
                        }
                    } else {
                        if (isCredit) {
                            db.execSQL("UPDATE account SET balance = balance + ? WHERE id = ?", new Object[]{amount, accountId});
                        } else {
                            db.execSQL("UPDATE account SET balance = balance - ? WHERE id = ?", new Object[]{amount, accountId});
                        }
                    }
                }

                db.delete("tx", "id=?", new String[]{String.valueOf(txId)});
            }
            c.close();

            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }
    }

    private long findGoalIdFromNote(SQLiteDatabase db, String note) {
        if (note == null || note.isEmpty()) return 0;
        int start = note.indexOf("«");
        int end = note.indexOf("»");
        if (start >= 0 && end > start) {
            String goalName = note.substring(start + 1, end).trim();
            Cursor cG = db.rawQuery("SELECT id FROM goals WHERE name = ? LIMIT 1", new String[]{goalName});
            long id = 0;
            if (cG.moveToFirst()) {
                id = cG.getLong(0);
            }
            cG.close();
            return id;
        }
        return 0;
    }

    public Cursor getTransactionById(long id) {
        SQLiteDatabase db = getReadableDatabase();
        return db.rawQuery(
                "SELECT tx.id, tx.amount, tx.type, tx.category, tx.note, tx.date, tx.account_id, " +
                        "COALESCE(account.name, 'Основной счёт') AS account_name, tx.is_recurring, " +
                        "COALESCE(tx.spending_type, 'Необходимые') AS spending_type, " +
                        "COALESCE(tx.target_account_id, 0) AS target_account_id, " +
                        "COALESCE(target_acc.name, '') AS target_account_name, " +
                        "COALESCE(account.type, '') AS account_type " +
                        "FROM tx LEFT JOIN account ON tx.account_id = account.id " +
                        "LEFT JOIN account target_acc ON tx.target_account_id = target_acc.id " +
                        "WHERE tx.id = ?",
                new String[]{String.valueOf(id)}
        );
    }

    public Cursor recent() {
        SQLiteDatabase db = getReadableDatabase();
        return db.rawQuery(
                "SELECT tx.id, tx.amount, tx.type, tx.category, tx.note, tx.date, tx.account_id, " +
                        "COALESCE(account.name, 'Основной счёт') AS account_name, " +
                        "COALESCE(account.color, '#2563EB') AS account_color, " +
                        "COALESCE(tx.is_recurring, 0) AS is_recurring, " +
                        "COALESCE(tx.spending_type, 'Необходимые') AS spending_type, " +
                        "COALESCE(tx.target_account_id, 0) AS target_account_id, " +
                        "COALESCE(target_acc.name, '') AS target_account_name, " +
                        "COALESCE(account.type, '') AS account_type " +
                        "FROM tx LEFT JOIN account ON tx.account_id = account.id " +
                        "LEFT JOIN account target_acc ON tx.target_account_id = target_acc.id " +
                        "ORDER BY tx.date DESC, tx.created_at DESC, tx.id DESC LIMIT 20",
                null
        );
    }

    public double sum(String type) {
        SQLiteDatabase db = getReadableDatabase();
        Cursor c;
        if ("expense".equalsIgnoreCase(type)) {
            c = db.rawQuery("SELECT COALESCE(SUM(tx.amount),0) FROM tx WHERE " + SQL_EXPENSE_CONDITION, null);
        } else {
            c = db.rawQuery("SELECT COALESCE(SUM(amount),0) FROM tx WHERE type=?", new String[]{type});
        }
        c.moveToFirst();
        double x = c.getDouble(0);
        c.close();
        return x;
    }

    public double monthSum(String type) {
        Calendar z = Calendar.getInstance();
        z.set(Calendar.DAY_OF_MONTH, 1);
        z.set(Calendar.HOUR_OF_DAY, 0);
        z.set(Calendar.MINUTE, 0);
        z.set(Calendar.SECOND, 0);
        z.set(Calendar.MILLISECOND, 0);
        SQLiteDatabase db = getReadableDatabase();
        Cursor c;
        if ("expense".equalsIgnoreCase(type)) {
            c = db.rawQuery("SELECT COALESCE(SUM(tx.amount),0) FROM tx WHERE " + SQL_EXPENSE_CONDITION + " AND tx.date>=?",
                    new String[]{String.valueOf(z.getTimeInMillis())});
        } else {
            c = db.rawQuery("SELECT COALESCE(SUM(amount),0) FROM tx WHERE type=? AND date>=?",
                    new String[]{type, String.valueOf(z.getTimeInMillis())});
        }
        c.moveToFirst();
        double x = c.getDouble(0);
        c.close();
        return x;
    }

    public Cursor byCategory() {
        Calendar z = Calendar.getInstance();
        z.set(Calendar.DAY_OF_MONTH, 1);
        z.set(Calendar.HOUR_OF_DAY, 0);
        z.set(Calendar.MINUTE, 0);
        z.set(Calendar.SECOND, 0);
        z.set(Calendar.MILLISECOND, 0);
        SQLiteDatabase db = getReadableDatabase();
        return db.rawQuery(
                "SELECT tx.category, SUM(tx.amount) total FROM tx WHERE " + SQL_EXPENSE_CONDITION + " AND tx.date>=? GROUP BY tx.category ORDER BY total DESC",
                new String[]{String.valueOf(z.getTimeInMillis())}
        );
    }

    public void saveGoal(String name, double target, double saved) {
        saveGoal(name, target, saved, 0);
    }

    public void saveGoal(String name, double target, double saved, long targetDate) {
        SQLiteDatabase db = getWritableDatabase();
        ContentValues v = new ContentValues();
        v.put("id", 1);
        v.put("name", name);
        v.put("target", target);
        v.put("saved", saved);
        if (targetDate > 0) {
            v.put("target_date", targetDate);
        }
        db.insertWithOnConflict("goal", null, v, SQLiteDatabase.CONFLICT_REPLACE);
    }

    public Cursor goal() {
        SQLiteDatabase db = getReadableDatabase();
        return db.rawQuery("SELECT name, target, saved, COALESCE(target_date, 0) FROM goal WHERE id=1", null);
    }

    public static String money(double x) {
        return String.format(Locale.US, "%,.2f ₽", x).replace(',', ' ');
    }

    public static String date(long t) {
        return new SimpleDateFormat("dd.MM.yyyy", Locale.getDefault()).format(new Date(t));
    }
}
