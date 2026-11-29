package com.andrew.fintrack;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;

import org.json.JSONArray;
import org.json.JSONObject;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;
import java.util.Locale;

public class BackupManager {
    public static final int BACKUP_VERSION = 1;

    public static String createJsonBackup(Context context, DB db) throws Exception {
        JSONObject root = new JSONObject();
        root.put("app", "FinTrack");
        root.put("version", BACKUP_VERSION);
        root.put("created_at", System.currentTimeMillis());

        // 1. Accounts
        JSONArray accountsArray = new JSONArray();
        List<Account> accounts = db.getAllAccounts();
        for (Account a : accounts) {
            JSONObject obj = new JSONObject();
            obj.put("id", a.getId());
            obj.put("name", a.getName());
            obj.put("balance", a.getBalance());
            obj.put("type", a.getType());
            obj.put("description", a.getDescription());
            obj.put("color", a.getColor());
            accountsArray.put(obj);
        }
        root.put("accounts", accountsArray);

        // 2. Transactions
        JSONArray txArray = new JSONArray();
        Cursor cTx = db.getReadableDatabase().rawQuery(
                "SELECT id, amount, type, category, note, date, account_id, recurring_id, is_recurring, spending_type, created_at FROM tx", null);
        while (cTx.moveToNext()) {
            JSONObject obj = new JSONObject();
            obj.put("id", cTx.getLong(0));
            obj.put("amount", cTx.getDouble(1));
            obj.put("type", cTx.getString(2));
            obj.put("category", cTx.getString(3));
            obj.put("note", cTx.getString(4));
            obj.put("date", cTx.getLong(5));
            obj.put("account_id", cTx.getLong(6));
            obj.put("recurring_id", cTx.getLong(7));
            obj.put("is_recurring", cTx.getInt(8));
            obj.put("spending_type", cTx.getString(9));
            obj.put("created_at", cTx.getLong(10));
            txArray.put(obj);
        }
        cTx.close();
        root.put("transactions", txArray);

        // 3. Goals
        JSONArray goalArray = new JSONArray();
        Cursor cG = db.goal();
        if (cG.moveToFirst()) {
            JSONObject obj = new JSONObject();
            obj.put("name", cG.getString(0));
            obj.put("target", cG.getDouble(1));
            obj.put("saved", cG.getDouble(2));
            obj.put("target_date", cG.getLong(3));
            goalArray.put(obj);
        }
        cG.close();
        root.put("goals", goalArray);

        // 4. Recurring Transactions
        JSONArray recArray = new JSONArray();
        List<RecurringTransaction> recs = db.getAllRecurringTransactions();
        for (RecurringTransaction r : recs) {
            JSONObject obj = new JSONObject();
            obj.put("id", r.getId());
            obj.put("amount", r.getAmount());
            obj.put("type", r.getType());
            obj.put("category", r.getCategory());
            obj.put("note", r.getNote());
            obj.put("account_id", r.getAccountId());
            obj.put("frequency", r.getFrequency());
            obj.put("start_date", r.getStartDate());
            obj.put("end_date", r.getEndDate());
            obj.put("next_date", r.getNextDate());
            obj.put("last_date", r.getLastDate());
            obj.put("is_active", r.isActive() ? 1 : 0);
            recArray.put(obj);
        }
        root.put("recurring_transactions", recArray);

        // 5. Budgets
        JSONArray bArray = new JSONArray();
        List<Budget> budgets = db.getAllBudgets();
        for (Budget b : budgets) {
            JSONObject obj = new JSONObject();
            obj.put("id", b.getId());
            obj.put("category", b.getCategory());
            obj.put("limit_amount", b.getLimitAmount());
            obj.put("account_id", b.getAccountId());
            obj.put("is_enabled", b.isEnabled() ? 1 : 0);
            obj.put("alert_threshold", b.getAlertThreshold());
            bArray.put(obj);
        }
        root.put("budgets", bArray);

        // 6. Classification Rules
        JSONArray rulesArray = new JSONArray();
        Cursor cRules = db.getReadableDatabase().rawQuery("SELECT category, spending_type FROM user_classification_rules", null);
        while (cRules.moveToNext()) {
            JSONObject obj = new JSONObject();
            obj.put("category", cRules.getString(0));
            obj.put("spending_type", cRules.getString(1));
            rulesArray.put(obj);
        }
        cRules.close();
        root.put("user_classification_rules", rulesArray);

        // 7. Dashboard preferences
        List<String> order = DashboardWidgetManager.getWidgetOrder(context);
        JSONArray prefsOrder = new JSONArray();
        for (String w : order) prefsOrder.put(w);
        root.put("dashboard_widget_order", prefsOrder);

        return root.toString(2);
    }

    public static String createTransactionsCsv(DB db) {
        StringBuilder sb = new StringBuilder();
        sb.append("ID,Дата,Тип,Сумма,Категория,Счёт,Заметка,Регулярный,Классификация\n");

        Cursor c = db.getReadableDatabase().rawQuery(
                "SELECT tx.id, tx.date, tx.type, tx.amount, tx.category, " +
                        "COALESCE(account.name, 'Основной счёт') AS account_name, tx.note, " +
                        "tx.is_recurring, tx.spending_type " +
                        "FROM tx LEFT JOIN account ON tx.account_id = account.id ORDER BY tx.date DESC", null);

        SimpleDateFormat sdf = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault());

        while (c.moveToNext()) {
            sb.append(c.getLong(0)).append(",");
            sb.append("\"").append(sdf.format(new Date(c.getLong(1)))).append("\",");
            sb.append("\"").append(c.getString(2)).append("\",");
            sb.append(c.getDouble(3)).append(",");
            sb.append("\"").append(c.getString(4).replace("\"", "\"\"")).append("\",");
            sb.append("\"").append(c.getString(5).replace("\"", "\"\"")).append("\",");
            sb.append("\"").append(c.getString(6) == null ? "" : c.getString(6).replace("\"", "\"\"")).append("\",");
            sb.append(c.getInt(7) == 1 ? "Да" : "Нет").append(",");
            sb.append("\"").append(c.getString(8)).append("\"\n");
        }
        c.close();
        return sb.toString();
    }

    public static void restoreJsonBackup(Context context, DB db, String jsonString, boolean replaceExisting) throws Exception {
        JSONObject root = new JSONObject(jsonString);

        if (!root.has("app") || !"FinTrack".equalsIgnoreCase(root.getString("app"))) {
            throw new IllegalArgumentException("Неверный формат файла или резервная копия создана в другом приложении.");
        }

        int version = root.optInt("version", 1);
        if (version > BACKUP_VERSION) {
            throw new IllegalArgumentException("Файл резервной копии создан в более новой версии приложения.");
        }

        SQLiteDatabase sdb = db.getWritableDatabase();
        sdb.beginTransaction();
        try {
            if (replaceExisting) {
                sdb.execSQL("DELETE FROM tx");
                sdb.execSQL("DELETE FROM account");
                sdb.execSQL("DELETE FROM goal");
                sdb.execSQL("DELETE FROM recurring_tx");
                sdb.execSQL("DELETE FROM budget");
                sdb.execSQL("DELETE FROM user_classification_rules");
            }

            // 1. Accounts
            if (root.has("accounts")) {
                JSONArray arr = root.getJSONArray("accounts");
                for (int i = 0; i < arr.length(); i++) {
                    JSONObject obj = arr.getJSONObject(i);
                    ContentValues v = new ContentValues();
                    v.put("id", obj.getLong("id"));
                    v.put("name", obj.getString("name"));
                    v.put("balance", obj.getDouble("balance"));
                    v.put("type", obj.getString("type"));
                    v.put("description", obj.optString("description", ""));
                    v.put("color", obj.optString("color", "#2563EB"));
                    sdb.insertWithOnConflict("account", null, v, SQLiteDatabase.CONFLICT_REPLACE);
                }
            }

            // 2. Transactions
            if (root.has("transactions")) {
                JSONArray arr = root.getJSONArray("transactions");
                for (int i = 0; i < arr.length(); i++) {
                    JSONObject obj = arr.getJSONObject(i);
                    ContentValues v = new ContentValues();
                    v.put("id", obj.getLong("id"));
                    v.put("amount", obj.getDouble("amount"));
                    v.put("type", obj.getString("type"));
                    v.put("category", obj.getString("category"));
                    v.put("note", obj.optString("note", ""));
                    v.put("date", obj.getLong("date"));
                    v.put("account_id", obj.getLong("account_id"));
                    v.put("recurring_id", obj.optLong("recurring_id", 0));
                    v.put("is_recurring", obj.optInt("is_recurring", 0));
                    v.put("spending_type", obj.optString("spending_type", "Необходимые"));
                    v.put("created_at", obj.optLong("created_at", obj.getLong("date")));
                    sdb.insertWithOnConflict("tx", null, v, SQLiteDatabase.CONFLICT_REPLACE);
                }
            }

            // 3. Goals
            if (root.has("goals")) {
                JSONArray arr = root.getJSONArray("goals");
                if (arr.length() > 0) {
                    JSONObject obj = arr.getJSONObject(0);
                    ContentValues v = new ContentValues();
                    v.put("id", 1);
                    v.put("name", obj.optString("name", "Цель"));
                    v.put("target", obj.optDouble("target", 0));
                    v.put("saved", obj.optDouble("saved", 0));
                    v.put("target_date", obj.optLong("target_date", 0));
                    sdb.insertWithOnConflict("goal", null, v, SQLiteDatabase.CONFLICT_REPLACE);
                }
            }

            // 4. Recurring Transactions
            if (root.has("recurring_transactions")) {
                JSONArray arr = root.getJSONArray("recurring_transactions");
                for (int i = 0; i < arr.length(); i++) {
                    JSONObject obj = arr.getJSONObject(i);
                    ContentValues v = new ContentValues();
                    v.put("id", obj.getLong("id"));
                    v.put("amount", obj.getDouble("amount"));
                    v.put("type", obj.getString("type"));
                    v.put("category", obj.getString("category"));
                    v.put("note", obj.optString("note", ""));
                    v.put("account_id", obj.getLong("account_id"));
                    v.put("frequency", obj.getString("frequency"));
                    v.put("start_date", obj.getLong("start_date"));
                    v.put("end_date", obj.optLong("end_date", 0));
                    v.put("next_date", obj.getLong("next_date"));
                    v.put("last_date", obj.optLong("last_date", 0));
                    v.put("is_active", obj.optInt("is_active", 1));
                    sdb.insertWithOnConflict("recurring_tx", null, v, SQLiteDatabase.CONFLICT_REPLACE);
                }
            }

            // 5. Budgets
            if (root.has("budgets")) {
                JSONArray arr = root.getJSONArray("budgets");
                for (int i = 0; i < arr.length(); i++) {
                    JSONObject obj = arr.getJSONObject(i);
                    ContentValues v = new ContentValues();
                    v.put("id", obj.getLong("id"));
                    v.put("category", obj.getString("category"));
                    v.put("limit_amount", obj.getDouble("limit_amount"));
                    v.put("account_id", obj.optLong("account_id", 0));
                    v.put("is_enabled", obj.optInt("is_enabled", 1));
                    v.put("alert_threshold", obj.optInt("alert_threshold", 80));
                    sdb.insertWithOnConflict("budget", null, v, SQLiteDatabase.CONFLICT_REPLACE);
                }
            }

            // 6. Classification Rules
            if (root.has("user_classification_rules")) {
                JSONArray arr = root.getJSONArray("user_classification_rules");
                for (int i = 0; i < arr.length(); i++) {
                    JSONObject obj = arr.getJSONObject(i);
                    ContentValues v = new ContentValues();
                    v.put("category", obj.getString("category"));
                    v.put("spending_type", obj.getString("spending_type"));
                    sdb.insertWithOnConflict("user_classification_rules", null, v, SQLiteDatabase.CONFLICT_REPLACE);
                }
            }

            // Recalculate account balances
            List<Account> allAccounts = db.getAllAccounts();
            for (Account acc : allAccounts) {
                Cursor cInc = sdb.rawQuery("SELECT COALESCE(SUM(amount),0) FROM tx WHERE type='income' AND account_id=?",
                        new String[]{String.valueOf(acc.getId())});
                cInc.moveToFirst();
                double inc = cInc.getDouble(0);
                cInc.close();

                Cursor cExp = sdb.rawQuery("SELECT COALESCE(SUM(amount),0) FROM tx WHERE type='expense' AND account_id=?",
                        new String[]{String.valueOf(acc.getId())});
                cExp.moveToFirst();
                double exp = cExp.getDouble(0);
                cExp.close();

                ContentValues balVal = new ContentValues();
                balVal.put("balance", inc - exp);
                sdb.update("account", balVal, "id=?", new String[]{String.valueOf(acc.getId())});
            }

            sdb.setTransactionSuccessful();
        } finally {
            sdb.endTransaction();
        }

        db.processDueRecurringTransactions();
    }
}
