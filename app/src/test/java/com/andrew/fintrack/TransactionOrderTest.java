package com.andrew.fintrack;

import static org.junit.Assert.assertEquals;

import android.content.Context;
import android.database.Cursor;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import java.util.ArrayList;
import java.util.List;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class TransactionOrderTest {
    private static final long DAY = 24L * 60L * 60L * 1000L;

    private Context context;
    private DB db;
    private long accountId;

    @Before
    public void setUp() {
        context = RuntimeEnvironment.getApplication();
        context.deleteDatabase(DB.DB_NAME);
        db = new DB(context);
        accountId = db.addAccount("Cash", 100_000, "Наличные", null, "#FFFFFF");
    }

    @After
    public void tearDown() {
        db.close();
        context.deleteDatabase(DB.DB_NAME);
    }

    @Test
    public void recentReturnsNewestOperationDateFirst() {
        long base = 1_900_000_000_000L;
        long oldest = insert(10, base);
        long middle = insert(20, base + DAY);
        long newest = insert(30, base + 2 * DAY);

        Cursor cursor = db.recent();
        try {
            assertEquals(List.of(newest, middle, oldest), ids(cursor));
        } finally {
            cursor.close();
        }
    }

    @Test
    public void searchReturnsNewestOperationDateFirst() {
        long base = 1_900_000_000_000L;
        long oldest = insert(10, base);
        long middle = insert(20, base + DAY);
        long newest = insert(30, base + 2 * DAY);

        Cursor cursor = db.searchAndFilterTransactions(
                null, "all", null, 0, 0, 0, null, null, "all");
        try {
            assertEquals(List.of(newest, middle, oldest), ids(cursor));
        } finally {
            cursor.close();
        }
    }

    @Test
    public void sameDayUsesCreatedAtDescending() {
        long date = 1_900_000_000_000L;
        long oldestCreated = insert(10, date);
        long newestCreated = insert(20, date);
        long middleCreated = insert(30, date);
        setCreatedAt(oldestCreated, 1_000L);
        setCreatedAt(middleCreated, 2_000L);
        setCreatedAt(newestCreated, 3_000L);

        Cursor cursor = db.recent();
        try {
            assertEquals(List.of(newestCreated, middleCreated, oldestCreated), ids(cursor));
        } finally {
            cursor.close();
        }
    }

    @Test
    public void calendarDayUsesCreatedAtDescending() {
        long start = 1_900_000_000_000L;
        long dayTime = start + 8 * 60 * 60 * 1000L;
        long first = insert(10, dayTime);
        long second = insert(20, dayTime);
        setCreatedAt(first, 1_000L);
        setCreatedAt(second, 2_000L);

        Cursor cursor = db.getTransactionsForDay(start, start + DAY - 1);
        try {
            assertEquals(List.of(second, first), ids(cursor));
        } finally {
            cursor.close();
        }
    }

    private long insert(double amount, long date) {
        return db.addTransaction(amount, "expense", "Еда", null, accountId, date, "Необходимые");
    }

    private void setCreatedAt(long txId, long createdAt) {
        db.getWritableDatabase().execSQL(
                "UPDATE tx SET created_at = ? WHERE id = ?",
                new Object[]{createdAt, txId});
    }

    private static List<Long> ids(Cursor cursor) {
        List<Long> result = new ArrayList<>();
        int idColumn = cursor.getColumnIndexOrThrow("id");
        while (cursor.moveToNext()) {
            result.add(cursor.getLong(idColumn));
        }
        return result;
    }
}
