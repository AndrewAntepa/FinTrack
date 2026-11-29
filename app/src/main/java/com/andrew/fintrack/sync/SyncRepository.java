package com.andrew.fintrack.sync;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.util.Log;

import com.andrew.fintrack.Account;
import com.andrew.fintrack.Budget;
import com.andrew.fintrack.DB;
import com.andrew.fintrack.Debt;
import com.andrew.fintrack.FavoriteTransaction;
import com.andrew.fintrack.Goal;
import com.andrew.fintrack.RecurringTransaction;
import com.andrew.fintrack.auth.AuthManager;
import com.andrew.fintrack.network.dto.SyncChangesDto;
import com.google.gson.Gson;
import com.google.gson.JsonNull;
import com.google.gson.JsonObject;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.UUID;

/**
 * Single entry point for local writes that must be pushed to the server.
 * Existing UI still talks to DB directly until step 9c-2.
 */
public class SyncRepository {
    private static volatile SyncRepository instance;

    private final Context context;
    private final DB db;
    private final String deviceId;
    private final boolean schedule;
    private final Gson gson = new Gson();

    public SyncRepository(Context context, DB db, String deviceId, boolean schedule) {
        this.context = context.getApplicationContext();
        this.db = db;
        this.deviceId = deviceId == null || deviceId.trim().isEmpty() ? "local" : deviceId;
        this.schedule = schedule;
    }

    /** Test hook: replaces the singleton without touching encrypted auth prefs. */
    public static void setInstanceForTest(SyncRepository repository) {
        instance = repository;
    }

    public static SyncRepository getInstance(Context context) {
        SyncRepository local = instance;
        if (local == null) {
            synchronized (SyncRepository.class) {
                local = instance;
                if (local == null) {
                    Context app = context.getApplicationContext();
                    local = new SyncRepository(
                            app,
                            new DB(app),
                            AuthManager.getInstance(app).getDeviceId(),
                            true
                    );
                    instance = local;
                }
            }
        }
        return local;
    }

    public static final class SyncEntityRef {
        private final long id;
        private final String uuid;

        public SyncEntityRef(long id, String uuid) {
            this.id = id;
            this.uuid = uuid;
        }

        public long getId() {
            return id;
        }

        public String getUuid() {
            return uuid;
        }
    }

    // ------------------------------------------------------------------
    // Transactions
    // ------------------------------------------------------------------

    public SyncEntityRef createTransaction(double amount, String type, String category, String note,
                                           long accountId, long dateTimestamp, String spendingType) {
        String uuid = UUID.randomUUID().toString();
        long id = inTransactionValue(() -> {
            long newId = db.addTransaction(amount, type, category, note, accountId, dateTimestamp, spendingType);
            if (newId <= 0) {
                throw new IllegalStateException("Unable to create transaction");
            }
            db.setSyncIdentity("tx", newId, uuid, deviceId);
            JsonObject data = new JsonObject();
            data.addProperty("id", uuid);
            data.addProperty("type", type);
            data.addProperty("amount_minor", toMinor(amount));
            data.addProperty("account_id", requireAccountUuid(accountId));
            data.addProperty("category", category);
            if (note != null && !note.trim().isEmpty()) {
                data.addProperty("note", note);
            }
            data.addProperty("occurred_on", formatDate(dateTimestamp));
            if (spendingType != null && !spendingType.trim().isEmpty()) {
                data.addProperty("spending_type", spendingToServer(spendingType));
            }
            enqueue("transaction", "create", data, null, newOperationId());
            return newId;
        });
        schedulePush();
        return new SyncEntityRef(id, uuid);
    }

    public SyncEntityRef updateTransaction(long txId, double amount, String type, String category,
                                           String note, long accountId, long targetAccountId,
                                           long dateTimestamp, String spendingType) {
        String normalizedType = type == null ? "" : type.trim().toLowerCase();
        boolean simple = "expense".equals(normalizedType) || "income".equals(normalizedType);
        if (simple) {
            if (amount <= 0) {
                throw new IllegalArgumentException("Amount must be positive");
            }
            if (category == null || category.trim().isEmpty()) {
                throw new IllegalArgumentException("Category is required");
            }
            if (accountId <= 0 || db.getAccount(accountId) == null) {
                throw new IllegalArgumentException("Account not found");
            }
        }

        String uuid = requireUuid("tx", txId);
        int baseRevision = db.getRevisionById("tx", txId);
        inTransaction(() -> {
            db.updateTransaction(txId, amount, type, category, note, accountId,
                    targetAccountId, dateTimestamp, spendingType);
            db.touchSyncRow("tx", txId, deviceId);
            JsonObject data = new JsonObject();
            data.addProperty("id", uuid);
            if (simple) {
                data.addProperty("type", normalizedType);
                data.addProperty("amount_minor", toMinor(amount));
                data.addProperty("category", category);
                data.addProperty("account_id", requireAccountUuid(accountId));
                data.addProperty("occurred_on", formatDate(dateTimestamp));
                data.addProperty("note", note == null ? "" : note);
                data.addProperty("spending_type", spendingToServer(spendingType));
            } else {
                // Composite operations (transfer/credit_payment) remain immutable on
                // the server; keep the legacy note-only outbox entry for them.
                if (note != null) {
                    data.addProperty("note", note);
                }
            }
            enqueue("transaction", "update", data, baseRevision, newOperationId());
        });
        schedulePush();
        return new SyncEntityRef(txId, uuid);
    }

    public void deleteTransaction(long txId) {
        String uuid = requireUuid("tx", txId);
        int baseRevision = db.getRevisionById("tx", txId);
        inTransaction(() -> {
            db.deleteTransaction(txId);
            JsonObject data = new JsonObject();
            data.addProperty("id", uuid);
            enqueue("transaction", "delete", data, baseRevision, newOperationId());
        });
        schedulePush();
    }

    /** MVP replacement for an edited financial transaction: delete + create. */
    public void voidTransaction(long transactionId) {
        deleteTransaction(transactionId);
    }

    // ------------------------------------------------------------------
    // Categories
    // ------------------------------------------------------------------

    public SyncEntityRef createCategory(String name, String type, String icon, String color,
                                        int sortOrder) {
        String uuid = UUID.randomUUID().toString();
        long id = inTransactionValue(() -> {
            long newId = db.addCategory(name, type, icon, color, sortOrder);
            if (newId <= 0) {
                throw new IllegalStateException("Unable to create category");
            }
            db.setSyncIdentity("categories", newId, uuid, deviceId);
            JsonObject data = new JsonObject();
            data.addProperty("id", uuid);
            data.addProperty("name", name);
            data.addProperty("type", type);
            if (icon != null && !icon.trim().isEmpty()) {
                data.addProperty("icon", icon);
            }
            if (color != null && !color.trim().isEmpty()) {
                data.addProperty("color", color);
            }
            data.addProperty("sort_order", sortOrder);
            enqueue("category", "create", data, null, newOperationId());
            return newId;
        });
        schedulePush();
        return new SyncEntityRef(id, uuid);
    }

    public SyncEntityRef updateCategory(long id, String name, String icon, String color,
                                        int sortOrder) {
        String uuid = requireUuid("categories", id);
        int baseRevision = db.getRevisionById("categories", id);
        inTransaction(() -> {
            db.updateCategory(id, name, icon, color, sortOrder);
            db.touchSyncRow("categories", id, deviceId);
            JsonObject data = new JsonObject();
            data.addProperty("id", uuid);
            data.addProperty("name", name);
            if (icon != null && !icon.trim().isEmpty()) {
                data.addProperty("icon", icon);
            }
            if (color != null && !color.trim().isEmpty()) {
                data.addProperty("color", color);
            }
            data.addProperty("sort_order", sortOrder);
            enqueue("category", "update", data, baseRevision, newOperationId());
        });
        schedulePush();
        return new SyncEntityRef(id, uuid);
    }

    public void deleteCategory(long id) {
        String uuid = requireUuid("categories", id);
        int baseRevision = db.getRevisionById("categories", id);
        inTransaction(() -> {
            db.deleteCategory(id);
            JsonObject data = new JsonObject();
            data.addProperty("id", uuid);
            enqueue("category", "delete", data, baseRevision, newOperationId());
        });
        schedulePush();
    }

    // ------------------------------------------------------------------
    // Accounts
    // ------------------------------------------------------------------

    public SyncEntityRef createAccount(String name, double initialBalance, String type,
                                       String description, String color, double creditLimit) {
        String uuid = UUID.randomUUID().toString();
        long id = inTransactionValue(() -> {
            long newId = db.addAccount(name, initialBalance, type, description, color, creditLimit);
            if (newId <= 0) {
                throw new IllegalStateException("Unable to create account");
            }
            db.setSyncIdentity("account", newId, uuid, deviceId);
            Account account = db.getAccount(newId);
            if (account == null) {
                throw new IllegalStateException("Unable to read created account");
            }
            JsonObject data = new JsonObject();
            data.addProperty("id", uuid);
            data.addProperty("name", account.getName());
            data.addProperty("type", accountTypeToServer(account.getType()));
            if (account.getDescription() != null) {
                data.addProperty("description", account.getDescription());
            }
            if (account.getColor() != null) {
                data.addProperty("color", account.getColor());
            }
            data.addProperty("sort_order", account.getSortOrder());
            data.addProperty("credit_limit_minor", toMinor(account.getCreditLimit()));
            enqueue("account", "create", data, null, newOperationId());
            if (initialBalance != 0) {
                String adjustmentOperationId = newOperationId();
                JsonObject adjustment = new JsonObject();
                adjustment.addProperty("account_id", uuid);
                adjustment.addProperty("amount_minor", toMinor(initialBalance));
                adjustment.addProperty("reason", "initial");
                adjustment.addProperty("operation_id", adjustmentOperationId);
                enqueue("balance_adjustment", "create", adjustment, null, adjustmentOperationId);
            }
            return newId;
        });
        schedulePush();
        return new SyncEntityRef(id, uuid);
    }

    /** Create overload used by the account editor (initial balance in minor units). */
    public SyncEntityRef createAccount(String name, String type, String description, String color,
                                       int sortOrder, double creditLimit, long initialBalanceMinor) {
        return createAccount(name, fromMinor(initialBalanceMinor), type, description, color, creditLimit);
    }

    public SyncEntityRef updateAccount(long id, String name, double newBalance, String type,
                                       String description, String color, double creditLimit) {
        String uuid = requireAccountUuid(id);
        int baseRevision = db.getRevisionById("account", id);
        inTransaction(() -> {
            db.updateAccount(id, name, newBalance, type, description, color, creditLimit);
            db.touchSyncRow("account", id, deviceId);
            JsonObject data = new JsonObject();
            data.addProperty("id", uuid);
            data.addProperty("name", name);
            if (description != null) {
                data.addProperty("description", description);
            }
            if (color != null) {
                data.addProperty("color", color);
            }
            Account account = db.getAccount(id);
            data.addProperty("sort_order", account == null ? 0 : account.getSortOrder());
            data.addProperty("credit_limit_minor", toMinor(creditLimit));
            enqueue("account", "update", data, baseRevision, newOperationId());
        });
        schedulePush();
        return new SyncEntityRef(id, uuid);
    }

    /** Update overload used by the account editor: balance and type stay local-only. */
    public SyncEntityRef updateAccount(long id, String name, String description, String color,
                                       double creditLimit) {
        Account account = db.getAccount(id);
        if (account == null) {
            throw new IllegalArgumentException("Account not found");
        }
        return updateAccount(id, name, account.getBalance(), account.getType(),
                description, color, creditLimit);
    }

    public void deleteAccount(long id) {
        String uuid = requireAccountUuid(id);
        int baseRevision = db.getRevisionById("account", id);
        inTransaction(() -> {
            if (!db.deleteAccount(id)) {
                throw new IllegalStateException("Unable to delete account");
            }
            JsonObject data = new JsonObject();
            data.addProperty("id", uuid);
            enqueue("account", "delete", data, baseRevision, newOperationId());
        });
        schedulePush();
    }

    // ------------------------------------------------------------------
    // Budgets
    // ------------------------------------------------------------------

    public SyncEntityRef createBudget(String category, double limitAmount, long accountId,
                                      boolean isEnabled, int alertThreshold) {
        String uuid = UUID.randomUUID().toString();
        long id = inTransactionValue(() -> {
            long newId = db.addBudget(category, limitAmount, accountId, isEnabled, alertThreshold);
            if (newId <= 0) {
                throw new IllegalStateException("Unable to create budget");
            }
            db.setSyncIdentity("budget", newId, uuid, deviceId);
            JsonObject data = budgetData(uuid, category, limitAmount, accountId, isEnabled, alertThreshold);
            enqueue("budget", "create", data, null, newOperationId());
            return newId;
        });
        schedulePush();
        return new SyncEntityRef(id, uuid);
    }

    public SyncEntityRef updateBudget(long id, String category, double limitAmount, long accountId,
                                      boolean isEnabled, int alertThreshold) {
        String uuid = requireUuid("budget", id);
        int baseRevision = db.getRevisionById("budget", id);
        inTransaction(() -> {
            db.updateBudget(id, category, limitAmount, accountId, isEnabled, alertThreshold);
            db.touchSyncRow("budget", id, deviceId);
            enqueue("budget", "update",
                    budgetData(uuid, category, limitAmount, accountId, isEnabled, alertThreshold),
                    baseRevision, newOperationId());
        });
        schedulePush();
        return new SyncEntityRef(id, uuid);
    }

    public void deleteBudget(long id) {
        String uuid = requireUuid("budget", id);
        int baseRevision = db.getRevisionById("budget", id);
        inTransaction(() -> {
            db.deleteBudget(id);
            JsonObject data = new JsonObject();
            data.addProperty("id", uuid);
            enqueue("budget", "delete", data, baseRevision, newOperationId());
        });
        schedulePush();
    }

    private JsonObject budgetData(String uuid, String category, double limitAmount, long accountId,
                                  boolean isEnabled, int alertThreshold) {
        JsonObject data = new JsonObject();
        data.addProperty("id", uuid);
        data.addProperty("category", category);
        data.addProperty("limit_minor", toMinor(limitAmount));
        if (accountId > 0) {
            data.addProperty("account_id", requireAccountUuid(accountId));
        } else {
            data.add("account_id", JsonNull.INSTANCE);
        }
        data.addProperty("is_active", isEnabled);
        data.addProperty("warning_threshold_percent", alertThreshold);
        return data;
    }

    // ------------------------------------------------------------------
    // Recurring templates
    // ------------------------------------------------------------------

    public SyncEntityRef createRecurringTransaction(double amount, String type, String category,
                                                    String note, long accountId, String frequency,
                                                    long startDate, long endDate) {
        String uuid = UUID.randomUUID().toString();
        long id = inTransactionValue(() -> {
            long newId = db.addRecurringTransaction(amount, type, category, note, accountId,
                    frequency, startDate, endDate);
            if (newId <= 0) {
                throw new IllegalStateException("Unable to create recurring transaction");
            }
            db.setSyncIdentity("recurring_tx", newId, uuid, deviceId);
            RecurringTransaction item = db.getRecurringTransaction(newId);
            if (item == null) {
                throw new IllegalStateException("Unable to read recurring transaction");
            }
            enqueue("recurring_tx", "create", recurringData(uuid, item), null, newOperationId());
            return newId;
        });
        schedulePush();
        return new SyncEntityRef(id, uuid);
    }

    public SyncEntityRef updateRecurringTransaction(long id, double amount, String type, String category,
                                                    String note, long accountId, String frequency,
                                                    long startDate, long endDate, long nextDate,
                                                    boolean isActive) {
        String uuid = requireUuid("recurring_tx", id);
        int baseRevision = db.getRevisionById("recurring_tx", id);
        inTransaction(() -> {
            db.updateRecurringTransaction(id, amount, type, category, note, accountId,
                    frequency, startDate, endDate, nextDate, isActive);
            db.touchSyncRow("recurring_tx", id, deviceId);
            RecurringTransaction item = db.getRecurringTransaction(id);
            if (item == null) {
                throw new IllegalStateException("Unable to read recurring transaction");
            }
            JsonObject data = recurringData(uuid, item);
            data.addProperty("is_active", isActive);
            enqueue("recurring_tx", "update", data, baseRevision, newOperationId());
        });
        schedulePush();
        return new SyncEntityRef(id, uuid);
    }

    public void deleteRecurringTransaction(long id) {
        String uuid = requireUuid("recurring_tx", id);
        int baseRevision = db.getRevisionById("recurring_tx", id);
        inTransaction(() -> {
            db.deleteRecurringTransaction(id);
            JsonObject data = new JsonObject();
            data.addProperty("id", uuid);
            enqueue("recurring_tx", "delete", data, baseRevision, newOperationId());
        });
        schedulePush();
    }

    /**
     * Offline fallback for recurring payments. The server scheduler is the primary
     * generator; this path is used only when the device is not paired or is offline.
     * Each generated transaction carries a deterministic UUIDv5 operation id
     * derived from (recurring uuid, occurred_on), identical to the server formula,
     * so the server will not create a duplicate once connectivity returns.
     */
    public int processDueRecurringFallback() {
        long now = System.currentTimeMillis();
        int generated = 0;
        for (RecurringTransaction item : db.getAllRecurringTransactions()) {
            if (!item.isActive() || item.getNextDate() <= 0 || item.getNextDate() > now) {
                continue;
            }
            long occurredOn = item.getNextDate();
            if (item.getEndDate() > 0 && occurredOn > item.getEndDate()) {
                updateRecurringFallback(item, item.getLastDate(), occurredOn, false);
                continue;
            }
            if (!db.hasRecurringOccurrence(item.getId(), occurredOn)) {
                createRecurringFallbackTransaction(item, occurredOn);
                generated++;
            }
            long newNextDate = DB.calculateNextDate(occurredOn, item.getFrequency());
            boolean isActive = !(item.getEndDate() > 0 && newNextDate > item.getEndDate());
            updateRecurringFallback(item, occurredOn, newNextDate, isActive);
        }
        if (generated > 0) {
            schedulePush();
        }
        return generated;
    }

    private void createRecurringFallbackTransaction(RecurringTransaction item, long occurredOn) {
        final String recurringUuid = requireUuid("recurring_tx", item.getId());
        final String operationId = recurringOperationId(recurringUuid, occurredOn);
        final String txUuid = UUID.randomUUID().toString();
        final String txNote = item.getNote() != null && !item.getNote().trim().isEmpty()
                ? item.getNote() + " (Авто)"
                : "Автоматический платёж";
        final String spendingType = db.predictSpendingType(item.getCategory(), txNote, true);
        inTransaction(() -> {
            long txId = db.addTransaction(item.getAmount(), item.getType(), item.getCategory(),
                    txNote, item.getAccountId(), occurredOn, spendingType);
            if (txId <= 0) {
                throw new IllegalStateException("Unable to create recurring transaction");
            }
            db.markTransactionRecurring(txId, item.getId());
            db.setSyncIdentity("tx", txId, txUuid, deviceId);

            JsonObject data = new JsonObject();
            data.addProperty("id", txUuid);
            data.addProperty("type", item.getType());
            data.addProperty("amount_minor", toMinor(item.getAmount()));
            data.addProperty("account_id", requireAccountUuid(item.getAccountId()));
            data.addProperty("category", item.getCategory());
            data.addProperty("note", txNote);
            data.addProperty("occurred_on", formatDate(occurredOn));
            data.addProperty("spending_type", spendingToServer(spendingType));
            data.addProperty("operation_id", operationId);
            enqueue("transaction", "create", data, null, operationId);
        });
        Log.d("SyncRepository", "recurring fallback generated recurring=" + item.getId()
                + " occurred_on=" + formatDate(occurredOn) + " operation_id=" + operationId);
    }

    private void updateRecurringFallback(RecurringTransaction item, long lastDate, long nextDate,
                                         boolean isActive) {
        final String recurringUuid = requireUuid("recurring_tx", item.getId());
        final int baseRevision = db.getRevisionById("recurring_tx", item.getId());
        inTransaction(() -> {
            db.updateRecurringSchedule(item.getId(), lastDate, nextDate, isActive);
            db.touchSyncRow("recurring_tx", item.getId(), deviceId);
            RecurringTransaction updated = db.getRecurringTransaction(item.getId());
            if (updated == null) {
                return;
            }
            JsonObject data = recurringData(recurringUuid, updated);
            data.addProperty("is_active", updated.isActive());
            enqueue("recurring_tx", "update", data, baseRevision, newOperationId());
        });
    }

    public SyncEntityRef createRecurring(double amount, String type, String cat, String note,
                                         long accountId, String frequency, long startDate, long endDate) {
        return createRecurringTransaction(amount, type, cat, note, accountId, frequency, startDate, endDate);
    }

    public SyncEntityRef updateRecurring(long id, double amount, String type, String cat, String note,
                                         long accountId, String frequency, long startDate, long endDate,
                                         long nextDate, boolean isActive) {
        return updateRecurringTransaction(id, amount, type, cat, note, accountId, frequency,
                startDate, endDate, nextDate, isActive);
    }

    public void deleteRecurring(long id) {
        deleteRecurringTransaction(id);
    }

    private JsonObject recurringData(String uuid, RecurringTransaction item) {
        JsonObject data = new JsonObject();
        data.addProperty("id", uuid);
        data.addProperty("type", item.getType());
        data.addProperty("amount_minor", toMinor(item.getAmount()));
        data.addProperty("category", item.getCategory());
        data.addProperty("account_id", requireAccountUuid(item.getAccountId()));
        data.addProperty("frequency", frequencyToServer(item.getFrequency()));
        data.addProperty("start_on", formatDate(item.getStartDate()));
        if (item.getEndDate() > 0) {
            data.addProperty("end_on", formatDate(item.getEndDate()));
        } else {
            data.add("end_on", JsonNull.INSTANCE);
        }
        if (item.getNote() != null && !item.getNote().trim().isEmpty()) {
            data.addProperty("note", item.getNote());
        } else {
            data.add("note", JsonNull.INSTANCE);
        }
        return data;
    }

    // ------------------------------------------------------------------
    // Favorite templates
    // ------------------------------------------------------------------

    public SyncEntityRef createFavoriteTransaction(String name, double amount, String type,
                                                   String category, long accountId, String note,
                                                   String spendingType) {
        String uuid = UUID.randomUUID().toString();
        long id = inTransactionValue(() -> {
            long newId = db.addFavoriteTransaction(name, amount, type, category, accountId, note, spendingType);
            if (newId <= 0) {
                throw new IllegalStateException("Unable to create favorite");
            }
            db.setSyncIdentity("favorite_tx", newId, uuid, deviceId);
            JsonObject data = favoriteData(uuid, name, amount, type, category, accountId, note, spendingType);
            enqueue("favorite_tx", "create", data, null, newOperationId());
            return newId;
        });
        schedulePush();
        return new SyncEntityRef(id, uuid);
    }

    public SyncEntityRef updateFavoriteTransaction(long id, String name, double amount, String type,
                                                   String category, long accountId, String note,
                                                   String spendingType) {
        String uuid = requireUuid("favorite_tx", id);
        int baseRevision = db.getRevisionById("favorite_tx", id);
        inTransaction(() -> {
            db.updateFavoriteTransaction(id, name, amount, type, category, accountId, note, spendingType);
            db.touchSyncRow("favorite_tx", id, deviceId);
            enqueue("favorite_tx", "update",
                    favoriteData(uuid, name, amount, type, category, accountId, note, spendingType),
                    baseRevision, newOperationId());
        });
        schedulePush();
        return new SyncEntityRef(id, uuid);
    }

    public void deleteFavoriteTransaction(long id) {
        String uuid = requireUuid("favorite_tx", id);
        int baseRevision = db.getRevisionById("favorite_tx", id);
        inTransaction(() -> {
            db.deleteFavoriteTransaction(id);
            JsonObject data = new JsonObject();
            data.addProperty("id", uuid);
            enqueue("favorite_tx", "delete", data, baseRevision, newOperationId());
        });
        schedulePush();
    }

    public SyncEntityRef createFavorite(String name, double amount, String type, String category,
                                        long accountId, String note, String spendingType) {
        return createFavoriteTransaction(name, amount, type, category, accountId, note, spendingType);
    }

    public SyncEntityRef updateFavorite(long id, String name, double amount, String type,
                                        String category, long accountId, String note, String spendingType) {
        return updateFavoriteTransaction(id, name, amount, type, category, accountId, note, spendingType);
    }

    public void deleteFavorite(long id) {
        deleteFavoriteTransaction(id);
    }

    private JsonObject favoriteData(String uuid, String name, double amount, String type,
                                    String category, long accountId, String note, String spendingType) {
        JsonObject data = new JsonObject();
        data.addProperty("id", uuid);
        data.addProperty("name", name);
        data.addProperty("type", type);
        data.addProperty("amount_minor", toMinor(amount));
        data.addProperty("category", category);
        data.addProperty("account_id", requireAccountUuid(accountId));
        if (note != null && !note.trim().isEmpty()) {
            data.addProperty("note", note);
        }
        if (spendingType != null && !spendingType.trim().isEmpty()) {
            data.addProperty("spending_type", spendingToServer(spendingType));
        }
        return data;
    }

    // ------------------------------------------------------------------
    // Goals
    // ------------------------------------------------------------------

    public SyncEntityRef createGoal(String name, double targetAmount, double savedAmount, long targetDate,
                                    String description, String icon, boolean isEnabled,
                                    boolean includeInTotal, String priority, String status) {
        String uuid = UUID.randomUUID().toString();
        long id = inTransactionValue(() -> {
            long newId = db.addGoal(name, targetAmount, savedAmount, targetDate, description, icon,
                    isEnabled, includeInTotal, priority, status);
            if (newId <= 0) {
                throw new IllegalStateException("Unable to create goal");
            }
            db.setSyncIdentity("goals", newId, uuid, deviceId);
            JsonObject data = new JsonObject();
            data.addProperty("id", uuid);
            data.addProperty("name", name);
            data.addProperty("target_amount_minor", toMinor(targetAmount));
            if (targetDate > 0) {
                data.addProperty("target_on", formatDate(targetDate));
            }
            if (description != null) {
                data.addProperty("description", description);
            }
            if (icon != null) {
                data.addProperty("icon", icon);
            }
            data.addProperty("priority", priority);
            data.addProperty("include_in_total", includeInTotal);
            enqueue("goal", "create", data, null, newOperationId());
            return newId;
        });
        schedulePush();
        return new SyncEntityRef(id, uuid);
    }

    public SyncEntityRef updateGoal(long id, String name, double targetAmount, double savedAmount,
                                    long targetDate, String description, String icon,
                                    boolean isEnabled, boolean includeInTotal, boolean isCompleted,
                                    String priority, String status) {
        String uuid = requireUuid("goals", id);
        int baseRevision = db.getRevisionById("goals", id);
        inTransaction(() -> {
            db.updateGoal(id, name, targetAmount, savedAmount, targetDate, description, icon,
                    isEnabled, includeInTotal, isCompleted, priority, status);
            db.touchSyncRow("goals", id, deviceId);
            JsonObject data = new JsonObject();
            data.addProperty("id", uuid);
            data.addProperty("name", name);
            data.addProperty("target_amount_minor", toMinor(targetAmount));
            if (targetDate > 0) {
                data.addProperty("target_on", formatDate(targetDate));
            } else {
                data.add("target_on", JsonNull.INSTANCE);
            }
            if (description != null) {
                data.addProperty("description", description);
            }
            if (icon != null) {
                data.addProperty("icon", icon);
            }
            data.addProperty("priority", priority);
            data.addProperty("include_in_total", includeInTotal);
            enqueue("goal", "update", data, baseRevision, newOperationId());
        });
        schedulePush();
        return new SyncEntityRef(id, uuid);
    }

    public void deleteGoal(long id) {
        String uuid = requireUuid("goals", id);
        int baseRevision = db.getRevisionById("goals", id);
        inTransaction(() -> {
            db.deleteGoal(id);
            JsonObject data = new JsonObject();
            data.addProperty("id", uuid);
            enqueue("goal", "delete", data, baseRevision, newOperationId());
        });
        schedulePush();
    }

    // ------------------------------------------------------------------
    // Debts
    // ------------------------------------------------------------------

    public SyncEntityRef createDebt(String personName, String type, double amount, String description) {
        String uuid = UUID.randomUUID().toString();
        long id = inTransactionValue(() -> {
            long newId = db.addDebt(personName, type, amount, description);
            if (newId <= 0) {
                throw new IllegalStateException("Unable to create debt");
            }
            db.setSyncIdentity("debts", newId, uuid, deviceId);
            JsonObject data = new JsonObject();
            data.addProperty("id", uuid);
            data.addProperty("counterparty", personName);
            data.addProperty("direction", debtToServer(type));
            data.addProperty("original_amount_minor", toMinor(amount));
            if (description != null && !description.trim().isEmpty()) {
                data.addProperty("description", description);
            }
            enqueue("debt", "create", data, null, newOperationId());
            return newId;
        });
        schedulePush();
        return new SyncEntityRef(id, uuid);
    }

    public SyncEntityRef updateDebt(long debtId, String personName, String description) {
        String uuid = requireUuid("debts", debtId);
        int baseRevision = db.getRevisionById("debts", debtId);
        inTransaction(() -> {
            db.updateDebt(debtId, personName, description);
            db.touchSyncRow("debts", debtId, deviceId);
            JsonObject data = new JsonObject();
            data.addProperty("id", uuid);
            if (personName != null && !personName.trim().isEmpty()) {
                data.addProperty("counterparty", personName);
            }
            if (description != null) {
                data.addProperty("description", description);
            }
            enqueue("debt", "update", data, baseRevision, newOperationId());
        });
        schedulePush();
        return new SyncEntityRef(debtId, uuid);
    }

    public void deleteDebt(long debtId) {
        String uuid = requireUuid("debts", debtId);
        int baseRevision = db.getRevisionById("debts", debtId);
        inTransaction(() -> {
            db.deleteDebt(debtId);
            JsonObject data = new JsonObject();
            data.addProperty("id", uuid);
            enqueue("debt", "delete", data, baseRevision, newOperationId());
        });
        schedulePush();
    }

    // ------------------------------------------------------------------
    // Classification rules
    // ------------------------------------------------------------------

    public SyncEntityRef createClassificationRule(String category, String spendingType) {
        String uuid = UUID.randomUUID().toString();
        inTransaction(() -> {
            db.learnUserClassificationRule(category, spendingType);
            db.setSyncIdentityByKey("user_classification_rules", "category", category, uuid, deviceId);
            JsonObject data = new JsonObject();
            data.addProperty("id", uuid);
            data.addProperty("pattern", category);
            data.addProperty("category", category);
            data.addProperty("spending_type", spendingToServer(spendingType));
            enqueue("classification_rule", "create", data, null, newOperationId());
        });
        schedulePush();
        return new SyncEntityRef(-1, uuid);
    }

    public SyncEntityRef updateClassificationRule(String category, String spendingType) {
        long rowId = db.getLocalIdByKey("user_classification_rules", "category", category);
        if (rowId < 0) {
            throw new IllegalStateException("Classification rule not found");
        }
        String uuid = db.getUuidById("user_classification_rules", rowId);
        int baseRevision = db.getRevisionById("user_classification_rules", rowId);
        inTransaction(() -> {
            ContentValues values = new ContentValues();
            values.put("category", category);
            values.put("spending_type", spendingType);
            values.put("revision", baseRevision + 1);
            values.put("updated_at", System.currentTimeMillis());
            db.upsertByUuid("user_classification_rules", uuid, values);
            JsonObject data = new JsonObject();
            data.addProperty("id", uuid);
            data.addProperty("pattern", category);
            data.addProperty("category", category);
            data.addProperty("spending_type", spendingToServer(spendingType));
            enqueue("classification_rule", "update", data, baseRevision, newOperationId());
        });
        schedulePush();
        return new SyncEntityRef(rowId, uuid);
    }

    public void deleteClassificationRule(String category) {
        long rowId = db.getLocalIdByKey("user_classification_rules", "category", category);
        if (rowId < 0) {
            return;
        }
        String uuid = db.getUuidById("user_classification_rules", rowId);
        int baseRevision = db.getRevisionById("user_classification_rules", rowId);
        inTransaction(() -> {
            db.deleteByUuid("user_classification_rules", uuid);
            JsonObject data = new JsonObject();
            data.addProperty("id", uuid);
            enqueue("classification_rule", "delete", data, baseRevision, newOperationId());
        });
        schedulePush();
    }

    // ------------------------------------------------------------------
    // Composite operations
    // ------------------------------------------------------------------

    public long createTransfer(double amount, long fromAccountId, long toAccountId,
                               String note, long dateTimestamp) {
        String operationId = newOperationId();
        String outUuid = uuidV5(operationId + ":out");
        long txId = inTransactionValue(() -> {
            long id = db.addTransfer(amount, fromAccountId, toAccountId, note, dateTimestamp);
            if (id <= 0) {
                throw new IllegalStateException("Transfer failed");
            }
            db.setSyncIdentity("tx", id, outUuid, deviceId);
            JsonObject data = new JsonObject();
            data.addProperty("from_account_id", requireAccountUuid(fromAccountId));
            data.addProperty("to_account_id", requireAccountUuid(toAccountId));
            data.addProperty("amount_minor", toMinor(amount));
            data.addProperty("occurred_on", formatDate(dateTimestamp));
            if (note != null && !note.trim().isEmpty()) {
                data.addProperty("note", note);
            }
            data.addProperty("operation_id", operationId);
            enqueue("transfer", "create", data, null, operationId);
            return id;
        });
        schedulePush();
        return txId;
    }

    public long createCreditPayment(double amount, long fromAccountId, long creditAccountId,
                                    String note, long dateTimestamp) {
        String operationId = newOperationId();
        String txUuid = uuidV5(operationId + ":credit_payment");
        long txId = inTransactionValue(() -> {
            long id = db.addCreditCardRepayment(fromAccountId, creditAccountId, amount, dateTimestamp, note);
            if (id <= 0) {
                throw new IllegalStateException("Credit payment failed");
            }
            db.setSyncIdentity("tx", id, txUuid, deviceId);
            JsonObject data = new JsonObject();
            data.addProperty("from_account_id", requireAccountUuid(fromAccountId));
            data.addProperty("credit_account_id", requireAccountUuid(creditAccountId));
            data.addProperty("amount_minor", toMinor(amount));
            data.addProperty("occurred_on", formatDate(dateTimestamp));
            if (note != null && !note.trim().isEmpty()) {
                data.addProperty("note", note);
            }
            data.addProperty("operation_id", operationId);
            enqueue("credit_payment", "create", data, null, operationId);
            return id;
        });
        schedulePush();
        return txId;
    }

    public boolean createDebtRepayment(long debtId, long accountId, double amount) {
        return createDebtRepayment(debtId, accountId, amount, System.currentTimeMillis(), null);
    }

    public boolean createDebtRepayment(long debtId, long accountId, double amount,
                                       long occurredOn, String note) {
        String operationId = newOperationId();
        String txUuid = uuidV5(operationId + ":debt_repayment");
        inTransaction(() -> {
            if (!db.repayDebt(debtId, accountId, amount, txUuid, operationId)) {
                throw new IllegalStateException("Debt repayment failed");
            }
            JsonObject data = new JsonObject();
            data.addProperty("debt_id", requireUuid("debts", debtId));
            data.addProperty("account_id", requireAccountUuid(accountId));
            data.addProperty("amount_minor", toMinor(amount));
            data.addProperty("occurred_on", formatDate(occurredOn));
            if (note != null && !note.trim().isEmpty()) {
                data.addProperty("note", note);
            }
            data.addProperty("operation_id", operationId);
            enqueue("debt_repayment", "create", data, null, operationId);
        });
        schedulePush();
        return true;
    }

    public boolean createDebtRepayment(long debtId, long accountId, double amount,
                                       String occurredOn, String note) {
        long date = System.currentTimeMillis();
        if (occurredOn != null && !occurredOn.trim().isEmpty()) {
            date = parseDate(occurredOn);
        }
        return createDebtRepayment(debtId, accountId, amount, date, note);
    }

    public boolean createGoalInitial(long goalId, long fromAccountId, double amount) {
        String operationId = newOperationId();
        inTransaction(() -> {
            Goal goal = db.getGoal(goalId);
            Account account = db.getAccount(fromAccountId);
            if (goal == null || account == null) {
                throw new IllegalArgumentException("Goal or account not found");
            }
            if (account.isCreditCard() || account.getBalance() + 0.001 < amount) {
                throw new IllegalStateException("insufficient_funds");
            }
            double newBalance = account.getBalance() - amount;
            db.updateAccount(account.getId(), account.getName(), newBalance, account.getType(),
                    account.getDescription(), account.getColor(), account.getCreditLimit());
            db.contributeToGoal(goalId, amount);
            JsonObject data = new JsonObject();
            data.addProperty("goal_id", requireUuid("goals", goalId));
            data.addProperty("from_account_id", requireAccountUuid(fromAccountId));
            data.addProperty("amount_minor", toMinor(amount));
            data.addProperty("occurred_on", formatDate(System.currentTimeMillis()));
            data.addProperty("operation_id", operationId);
            enqueue("goal_initial", "create", data, null, operationId);
        });
        schedulePush();
        return true;
    }

    public boolean goalDeposit(long accountId, long goalId, double amount) {
        return goalTransfer(accountId, goalId, amount, true, null, null);
    }

    public boolean goalWithdraw(long accountId, long goalId, double amount) {
        return goalTransfer(accountId, goalId, amount, false, null, null);
    }

    public boolean goalDeposit(long goalId, long accountId, double amount, String occurredOn, String note) {
        return goalTransfer(accountId, goalId, amount, true, occurredOn, note);
    }

    public boolean goalWithdraw(long goalId, long accountId, double amount, String occurredOn, String note) {
        return goalTransfer(accountId, goalId, amount, false, occurredOn, note);
    }

    private boolean goalTransfer(long accountId, long goalId, double amount, boolean isDeposit,
                                 String occurredOn, String note) {
        String operationId = newOperationId();
        inTransaction(() -> {
            if (!db.transferGoalMoney(accountId, goalId, amount, isDeposit, operationId)) {
                throw new IllegalStateException(isDeposit ? "insufficient_funds" : "insufficient_savings");
            }
            JsonObject data = new JsonObject();
            data.addProperty("goal_id", requireUuid("goals", goalId));
            data.addProperty("account_id", requireAccountUuid(accountId));
            data.addProperty("amount_minor", toMinor(amount));
            data.addProperty("occurred_on",
                    occurredOn != null && !occurredOn.trim().isEmpty()
                            ? occurredOn : formatDate(System.currentTimeMillis()));
            if (note != null && !note.trim().isEmpty()) {
                data.addProperty("note", note);
            }
            data.addProperty("operation_id", operationId);
            enqueue(isDeposit ? "goal_deposit" : "goal_withdraw", "create", data, null, operationId);
        });
        schedulePush();
        return true;
    }

    public boolean createBalanceAdjustment(long accountId, double amount, String reason) {
        String operationId = newOperationId();
        inTransaction(() -> {
            Account account = db.getAccount(accountId);
            if (account == null) {
                throw new IllegalArgumentException("Account not found");
            }
            db.updateAccount(account.getId(), account.getName(), account.getBalance() + amount,
                    account.getType(), account.getDescription(), account.getColor(), account.getCreditLimit());
            JsonObject data = new JsonObject();
            data.addProperty("account_id", requireAccountUuid(accountId));
            data.addProperty("amount_minor", toMinor(amount));
            data.addProperty("reason", reason);
            data.addProperty("operation_id", operationId);
            enqueue("balance_adjustment", "create", data, null, operationId);
        });
        schedulePush();
        return true;
    }

    // ------------------------------------------------------------------
    // Pull application
    // ------------------------------------------------------------------

    public void applyChanges(SyncChangesDto changes) {
        if (changes == null) {
            return;
        }
        for (JsonObject item : changes.getAccounts()) {
            applyEntity("account", item);
        }
        for (JsonObject item : changes.getTransactions()) {
            applyEntity("transaction", item);
        }
        for (JsonObject item : changes.getDebts()) {
            applyEntity("debt", item);
        }
        for (JsonObject item : changes.getDebtRepayments()) {
            applyEntity("debt_repayment", item);
        }
        for (JsonObject item : changes.getGoals()) {
            applyEntity("goal", item);
        }
        for (JsonObject item : changes.getBudgets()) {
            applyEntity("budget", item);
        }
        for (JsonObject item : changes.getRecurringTx()) {
            applyEntity("recurring_tx", item);
        }
        for (JsonObject item : changes.getFavoriteTx()) {
            applyEntity("favorite_tx", item);
        }
        for (JsonObject item : changes.getCategories()) {
            applyEntity("category", item);
        }
        for (JsonObject item : changes.getClassificationRules()) {
            applyEntity("classification_rule", item);
        }
        // balance_adjustments are reflected in account.balance and ignored locally.
    }

    public void applyServerEntity(String entity, JsonObject serverEntity) {
        if (serverEntity == null) {
            return;
        }
        if ("account".equals(entity) || "transaction".equals(entity) || "budget".equals(entity)
                || "recurring_tx".equals(entity) || "favorite_tx".equals(entity)
                || "goal".equals(entity) || "debt".equals(entity)
                || "category".equals(entity)
                || "classification_rule".equals(entity)) {
            applyEntity(entity, serverEntity);
        }
    }

    private void applyEntity(String entity, JsonObject item) {
        String uuid = getString(item, "id", null);
        if (uuid == null) {
            return;
        }
        if ("debt_repayment".equals(entity)) {
            // The server row id is synthetic; operation_id is the stable
            // composite key shared with the Android local row.
            String operationId = getString(item, "operation_id", null);
            if (operationId != null && !operationId.trim().isEmpty()) {
                uuid = operationId;
            }
        }
        if (isDeleted(item)) {
            db.deleteByUuid(tableForEntity(entity), uuid);
            return;
        }
        ContentValues values = new ContentValues();
        long updatedAt = parseIsoMillis(getString(item, "updated_at", null));
        int revision = getInt(item, "revision", 1);
        values.put("updated_at", updatedAt);
        values.put("revision", revision);
        values.put("deleted_at", (Long) null);
        values.put("device_id", "server");

        switch (entity) {
            case "account":
                values.put("name", getString(item, "name", ""));
                values.put("type", accountTypeFromServer(getString(item, "type", "other")));
                values.put("balance", fromMinor(getLong(item, "balance_minor", 0)));
                values.put("description", getString(item, "description", null));
                values.put("color", getString(item, "color", null));
                values.put("credit_limit", fromMinor(getLong(item, "credit_limit_minor", 0)));
                values.put("sort_order", getInt(item, "sort_order", 0));
                db.upsertByUuid("account", uuid, values);
                break;
            case "transaction":
                String txType = getString(item, "type", "expense");
                long txAccountId = localId("account", getString(item, "account_id", null));
                long txTargetId = resolveTxTarget(item);
                long txDate = parseDate(getString(item, "occurred_on", null));
                double txAmount = fromMinor(getLong(item, "amount_minor", 0));
                // Android keeps a transfer as one local row (source -> target).
                // The server stores two legs; apply only the ":out" leg and
                // skip the mirrored ":in" leg so a pull does not duplicate it.
                if ("transfer".equals(txType)) {
                    String opGroupId = getString(item, "op_group_id", null);
                    if (opGroupId != null && !opGroupId.trim().isEmpty()) {
                        String outId = uuidV5(opGroupId + ":out");
                        if (!outId.equalsIgnoreCase(uuid)) {
                            return;
                        }
                    } else if (db.hasMirroredTransferForDay(txAmount, txDate,
                            txAccountId, txTargetId, uuid)) {
                        return;
                    }
                }
                values.put("amount", txAmount);
                values.put("type", txType);
                values.put("category", getString(item, "category", "Другое"));
                values.put("note", getString(item, "note", null));
                values.put("date", txDate);
                values.put("account_id", txAccountId);
                values.put("target_account_id", txTargetId);
                values.put("recurring_id", localId("recurring_tx", getString(item, "recurring_id", null)));
                values.put("is_recurring", getBoolean(item, "is_recurring", false) ? 1 : 0);
                values.put("spending_type", spendingFromServer(getString(item, "spending_type", null)));
                String createdAt = getString(item, "created_at", null);
                values.put("created_at", createdAt != null && !createdAt.trim().isEmpty()
                        ? parseIsoMillis(createdAt)
                        : txDate);
                db.upsertByUuid("tx", uuid, values);
                break;
            case "debt":
                values.put("person_name", getString(item, "counterparty", "Контакт"));
                values.put("type", debtFromServer(getString(item, "direction", "i_owe")));
                values.put("original_amount", fromMinor(getLong(item, "original_amount_minor", 0)));
                values.put("remaining_amount", fromMinor(getLong(item, "remaining_amount_minor", 0)));
                values.put("description", getString(item, "description", ""));
                values.put("created_date", parseIsoMillis(getString(item, "created_at", null)));
                values.put("status", fromMinor(getLong(item, "remaining_amount_minor", 0)) <= 0 ? "repaid" : "active");
                db.upsertByUuid("debts", uuid, values);
                break;
            case "debt_repayment":
                values.put("debt_id", localId("debts", getString(item, "debt_id", null)));
                values.put("account_id", localId("account", getString(item, "account_id", null)));
                values.put("amount", fromMinor(getLong(item, "amount_minor", 0)));
                values.put("date", parseDate(getString(item, "occurred_on", null)));
                values.put("tx_id", localId("tx", getString(item, "tx_id", null)));
                db.upsertByUuid("debt_repayments", uuid, values);
                break;
            case "goal":
                values.put("name", getString(item, "name", ""));
                values.put("target_amount", fromMinor(getLong(item, "target_amount_minor", 0)));
                values.put("saved_amount", fromMinor(getLong(item, "saved_amount_minor", 0)));
                values.put("target_date", parseDate(getString(item, "target_on", null)));
                values.put("description", getString(item, "description", null));
                values.put("icon", getString(item, "icon", null));
                values.put("is_enabled", 1);
                values.put("include_in_total", getBoolean(item, "include_in_total", true) ? 1 : 0);
                values.put("is_completed", "completed".equalsIgnoreCase(getString(item, "status", "active")) ? 1 : 0);
                values.put("created_date", parseIsoMillis(getString(item, "created_at", null)));
                values.put("priority", getString(item, "priority", "medium"));
                values.put("status", getString(item, "status", "active"));
                db.upsertByUuid("goals", uuid, values);
                break;
            case "budget":
                values.put("category", getString(item, "category", ""));
                values.put("limit_amount", fromMinor(getLong(item, "limit_minor", 0)));
                values.put("account_id", localId("account", getString(item, "account_id", null)));
                values.put("is_enabled", getBoolean(item, "is_active", true) ? 1 : 0);
                values.put("alert_threshold", getInt(item, "warning_threshold_percent", 80));
                db.upsertByUuid("budget", uuid, values);
                break;
            case "recurring_tx":
                values.put("amount", fromMinor(getLong(item, "amount_minor", 0)));
                values.put("type", getString(item, "type", "expense"));
                values.put("category", getString(item, "category", ""));
                values.put("note", getString(item, "note", null));
                values.put("account_id", localId("account", getString(item, "account_id", null)));
                values.put("frequency", frequencyFromServer(getString(item, "frequency", "monthly")));
                values.put("start_date", parseDate(getString(item, "start_on", null)));
                values.put("end_date", parseDate(getString(item, "end_on", null)));
                values.put("next_date", parseDate(getString(item, "next_run_on", null)));
                values.put("last_date", parseDate(getString(item, "last_run_on", null)));
                values.put("is_active", getBoolean(item, "is_active", true) ? 1 : 0);
                db.upsertByUuid("recurring_tx", uuid, values);
                break;
            case "favorite_tx":
                values.put("name", getString(item, "name", ""));
                values.put("amount", fromMinor(getLong(item, "amount_minor", 0)));
                values.put("type", getString(item, "type", "expense"));
                values.put("category", getString(item, "category", ""));
                values.put("account_id", localId("account", getString(item, "account_id", null)));
                values.put("note", getString(item, "note", null));
                values.put("spending_type", spendingFromServer(getString(item, "spending_type", null)));
                db.upsertByUuid("favorite_tx", uuid, values);
                break;
            case "category":
                String categoryName = getString(item, "name", "");
                String categoryType = getString(item, "type", "expense");
                long serverCategoryRow = db.getLocalIdByUuid("categories", uuid);
                long existingCategory = db.findCategoryIdByNameAndType(categoryType, categoryName);
                if (existingCategory > 0 && existingCategory != serverCategoryRow) {
                    // A category with the same name exists under another UUID
                    // (e.g. created offline); the server copy wins.
                    db.deleteCategory(existingCategory);
                }
                values.put("name", categoryName);
                values.put("type", categoryType);
                values.put("icon", getString(item, "icon", null));
                values.put("color", getString(item, "color", null));
                values.put("sort_order", getInt(item, "sort_order", 0));
                db.upsertByUuid("categories", uuid, values);
                break;
            case "classification_rule":
                String category = getString(item, "category", "");
                values.put("category", category);
                values.put("spending_type", spendingFromServer(getString(item, "spending_type", "necessary")));
                long existingRow = db.getLocalIdByKey("user_classification_rules", "category", category);
                if (db.getLocalIdByUuid("user_classification_rules", uuid) < 0 && existingRow >= 0) {
                    String oldUuid = db.getUuidById("user_classification_rules", existingRow);
                    db.deleteByUuid("user_classification_rules", oldUuid);
                }
                db.upsertByUuid("user_classification_rules", uuid, values);
                break;
            default:
                break;
        }
    }

    private long resolveTxTarget(JsonObject item) {
        String targetUuid = getString(item, "target_account_id", null);
        long accountId = localId("account", targetUuid);
        if (accountId > 0) {
            return accountId;
        }
        String groupUuid = getString(item, "op_group_id", null);
        long goalId = localId("goals", groupUuid);
        if (goalId > 0) {
            return goalId;
        }
        return 0;
    }

    private long localId(String table, String uuid) {
        if (uuid == null || uuid.trim().isEmpty()) {
            return 0;
        }
        long id = db.getLocalIdByUuid(table, uuid);
        return id < 0 ? 0 : id;
    }

    private long inTransactionValue(TransactionAction action) {
        final long[] result = new long[1];
        db.withTransaction(() -> result[0] = action.run());
        return result[0];
    }

    private void inTransaction(Runnable action) {
        db.withTransaction(action);
    }

    private void enqueue(String entity, String action, JsonObject data, Integer baseRevision,
                         String operationId) {
        db.enqueueOutbox(entity, action, gson.toJson(data), baseRevision, operationId);
        Log.d("SyncRepository", "enqueued entity=" + entity + " action=" + action
                + " operation_id=" + operationId);
    }

    private void schedulePush() {
        if (schedule) {
            SyncScheduler.scheduleImmediate(context);
        }
    }

    private String requireUuid(String table, long localId) {
        String uuid = db.getUuidById(table, localId);
        if (uuid == null || uuid.trim().isEmpty()) {
            uuid = UUID.randomUUID().toString();
            db.setSyncIdentity(table, localId, uuid, deviceId);
            Log.d("SyncRepository", "generated uuid for " + table + " id=" + localId);
        }
        return uuid;
    }

    /**
     * Accounts must exist on the server before dependent transactions.
     * On the first sync, existing local accounts (migrated from the offline DB)
     * get a create + balance adjustment enqueued before the operation that uses them.
     */
    private String requireAccountUuid(long accountId) {
        String uuid = db.getUuidById("account", accountId);
        boolean missing = uuid == null || uuid.trim().isEmpty();
        if (missing) {
            uuid = UUID.randomUUID().toString();
        }
        if (!accountHasDeviceMarker(uuid)) {
            Account account = db.getAccount(accountId);
            if (account != null) {
                enqueueAccountCreate(uuid, account);
                db.setSyncIdentity("account", accountId, uuid, deviceId);
                Log.d("SyncRepository", "bootstrap account id=" + accountId + " uuid=" + uuid);
            }
        } else if (missing) {
            db.setSyncIdentity("account", accountId, uuid, deviceId);
        }
        return uuid;
    }

    private void enqueueAccountCreate(String uuid, Account account) {
        enqueue("account", "create", accountData(uuid, account), null, newOperationId());
        if (Math.abs(account.getBalance()) > 0.0001) {
            String adjustmentOperationId = newOperationId();
            JsonObject adjustment = new JsonObject();
            adjustment.addProperty("account_id", uuid);
            adjustment.addProperty("amount_minor", toMinor(account.getBalance()));
            adjustment.addProperty("reason", "initial");
            adjustment.addProperty("operation_id", adjustmentOperationId);
            enqueue("balance_adjustment", "create", adjustment, null, adjustmentOperationId);
        }
    }

    private JsonObject accountData(String uuid, Account account) {
        JsonObject data = new JsonObject();
        data.addProperty("id", uuid);
        data.addProperty("name", account.getName());
        data.addProperty("type", accountTypeToServer(account.getType()));
        if (account.getDescription() != null) {
            data.addProperty("description", account.getDescription());
        }
        if (account.getColor() != null) {
            data.addProperty("color", account.getColor());
        }
        data.addProperty("sort_order", account.getSortOrder());
        data.addProperty("credit_limit_minor", toMinor(account.getCreditLimit()));
        return data;
    }

    private boolean accountHasDeviceMarker(String uuid) {
        Cursor cursor = db.getRowByUuid("account", uuid);
        if (cursor == null) {
            return false;
        }
        try {
            if (cursor.moveToFirst()) {
                int index = cursor.getColumnIndex("device_id");
                if (index >= 0) {
                    String device = cursor.getString(index);
                    return device != null && !device.trim().isEmpty();
                }
            }
            return false;
        } finally {
            cursor.close();
        }
    }

    private static String newOperationId() {
        return UUID.randomUUID().toString();
    }

    private static long toMinor(double value) {
        return Math.round(value * 100.0);
    }

    private static double fromMinor(long value) {
        return value / 100.0;
    }

    private static String formatDate(long timestamp) {
        long value = timestamp > 0 ? timestamp : System.currentTimeMillis();
        return Instant.ofEpochMilli(value).atZone(ZoneId.systemDefault()).toLocalDate().toString();
    }

    /** RFC 4122 DNS namespace, same as the server recurring generator. */
    private static final byte[] UUID_NAMESPACE = new byte[]{
            (byte) 0x6b, (byte) 0xa7, (byte) 0xb8, (byte) 0x10,
            (byte) 0x9d, (byte) 0xad,
            (byte) 0x11, (byte) 0xd1,
            (byte) 0x80, (byte) 0xb4,
            (byte) 0x00, (byte) 0xc0, (byte) 0x4f, (byte) 0xd4, (byte) 0x30, (byte) 0xc8
    };

    /**
     * UUIDv5 over {@code name} in the same namespace used by the server for
     * composite transfer/debt/goal rows and recurring fallback.
     */
    public static String uuidV5(String name) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-1");
            digest.update(UUID_NAMESPACE);
            byte[] hash = digest.digest(name.getBytes(StandardCharsets.UTF_8));
            byte[] bytes = new byte[16];
            System.arraycopy(hash, 0, bytes, 0, 16);
            bytes[6] = (byte) ((bytes[6] & 0x0f) | 0x50);
            bytes[8] = (byte) ((bytes[8] & 0x3f) | 0x80);
            StringBuilder sb = new StringBuilder(36);
            for (int i = 0; i < 16; i++) {
                if (i == 4 || i == 6 || i == 8 || i == 10) {
                    sb.append('-');
                }
                sb.append(Character.forDigit((bytes[i] >> 4) & 0x0f, 16));
                sb.append(Character.forDigit(bytes[i] & 0x0f, 16));
            }
            return sb.toString();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-1 is not available", e);
        }
    }

    /**
     * UUIDv5 over (recurring uuid + ":" + yyyy-MM-dd), mirroring the server's
     * recurringOperationID so offline fallback and server generation collapse
     * into a single operation.
     */
    public static String recurringOperationId(String recurringUuid, long occurredOn) {
        String name = recurringUuid + ":" + Instant.ofEpochMilli(occurredOn)
                .atZone(ZoneId.systemDefault()).toLocalDate();
        return uuidV5(name);
    }

    private static long parseDate(String value) {
        if (value == null || value.trim().isEmpty() || "null".equals(value)) {
            return 0;
        }
        return LocalDate.parse(value).atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli();
    }

    private static long parseIsoMillis(String value) {
        if (value == null || value.trim().isEmpty() || "null".equals(value)) {
            return System.currentTimeMillis();
        }
        try {
            return Instant.parse(value).toEpochMilli();
        } catch (Exception ignored) {
            return System.currentTimeMillis();
        }
    }

    private static String tableForEntity(String entity) {
        switch (entity) {
            case "account":
                return "account";
            case "transaction":
                return "tx";
            case "debt":
                return "debts";
            case "debt_repayment":
                return "debt_repayments";
            case "goal":
                return "goals";
            case "budget":
                return "budget";
            case "recurring_tx":
                return "recurring_tx";
            case "favorite_tx":
                return "favorite_tx";
            case "category":
                return "categories";
            case "classification_rule":
                return "user_classification_rules";
            default:
                return entity;
        }
    }

    private static boolean isDeleted(JsonObject item) {
        return item.has("deleted_at") && !item.get("deleted_at").isJsonNull()
                && !item.get("deleted_at").getAsString().trim().isEmpty();
    }

    private static String getString(JsonObject item, String key, String fallback) {
        if (item == null || !item.has(key) || item.get(key).isJsonNull()) {
            return fallback;
        }
        try {
            return item.get(key).getAsString();
        } catch (Exception ignored) {
            return fallback;
        }
    }

    private static long getLong(JsonObject item, String key, long fallback) {
        if (item == null || !item.has(key) || item.get(key).isJsonNull()) {
            return fallback;
        }
        try {
            return item.get(key).getAsLong();
        } catch (Exception ignored) {
            return fallback;
        }
    }

    private static int getInt(JsonObject item, String key, int fallback) {
        return (int) getLong(item, key, fallback);
    }

    private static boolean getBoolean(JsonObject item, String key, boolean fallback) {
        if (item == null || !item.has(key) || item.get(key).isJsonNull()) {
            return fallback;
        }
        try {
            return item.get(key).getAsBoolean();
        } catch (Exception ignored) {
            return fallback;
        }
    }

    private static String accountTypeToServer(String value) {
        if ("Банковский счёт".equalsIgnoreCase(value)) return "bank";
        if ("Карта".equalsIgnoreCase(value)) return "card";
        if ("Кредитная карта".equalsIgnoreCase(value) || "CREDIT_CARD".equalsIgnoreCase(value)) return "credit_card";
        if ("Наличные".equalsIgnoreCase(value)) return "cash";
        if ("Сбережения".equalsIgnoreCase(value)) return "savings";
        return "other";
    }

    private static String accountTypeFromServer(String value) {
        if ("bank".equalsIgnoreCase(value)) return "Банковский счёт";
        if ("card".equalsIgnoreCase(value)) return "Карта";
        if ("credit_card".equalsIgnoreCase(value)) return "Кредитная карта";
        if ("cash".equalsIgnoreCase(value)) return "Наличные";
        if ("savings".equalsIgnoreCase(value)) return "Сбережения";
        return "Другое";
    }

    private static String spendingToServer(String value) {
        if ("Желания".equalsIgnoreCase(value)) return "wants";
        if ("Импульсивные".equalsIgnoreCase(value)) return "impulsive";
        if ("Регулярные".equalsIgnoreCase(value)) return "regular";
        if ("Необходимые".equalsIgnoreCase(value)) return "necessary";
        return value;
    }

    private static String spendingFromServer(String value) {
        if ("wants".equalsIgnoreCase(value)) return "Желания";
        if ("impulsive".equalsIgnoreCase(value)) return "Импульсивные";
        if ("regular".equalsIgnoreCase(value)) return "Регулярные";
        return "Необходимые";
    }

    private static String debtToServer(String value) {
        return Debt.TYPE_OWED_TO_ME.equalsIgnoreCase(value) ? "owed_to_me" : "i_owe";
    }

    private static String debtFromServer(String value) {
        return "owed_to_me".equalsIgnoreCase(value) ? Debt.TYPE_OWED_TO_ME : Debt.TYPE_I_OWE;
    }

    private static String frequencyToServer(String value) {
        if ("Ежедневно".equalsIgnoreCase(value)) return "daily";
        if ("Еженедельно".equalsIgnoreCase(value)) return "weekly";
        if ("Ежемесячно".equalsIgnoreCase(value)) return "monthly";
        if ("Ежегодно".equalsIgnoreCase(value)) return "yearly";
        return value == null ? "monthly" : value.toLowerCase();
    }

    private static String frequencyFromServer(String value) {
        if ("daily".equalsIgnoreCase(value)) return "Ежедневно";
        if ("weekly".equalsIgnoreCase(value)) return "Еженедельно";
        if ("monthly".equalsIgnoreCase(value)) return "Ежемесячно";
        if ("yearly".equalsIgnoreCase(value)) return "Ежегодно";
        return "Ежемесячно";
    }

    private interface TransactionAction {
        long run();
    }
}
