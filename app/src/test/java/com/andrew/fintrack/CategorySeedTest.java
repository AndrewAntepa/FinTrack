package com.andrew.fintrack;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;

import android.content.Context;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import java.util.List;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class CategorySeedTest {
    private Context context;

    @Before
    public void setUp() {
        context = RuntimeEnvironment.getApplication();
        context.deleteDatabase(DB.DB_NAME);
    }

    @After
    public void tearDown() {
        context.deleteDatabase(DB.DB_NAME);
    }

    @Test
    public void seedsBaseCategoriesOnceAndDoesNotRestoreDeleted() {
        DB db = new DB(context);
        List<Category> expenses = db.getCategories("expense");
        List<Category> incomes = db.getCategories("income");
        assertEquals(12, expenses.size());
        assertEquals(6, incomes.size());
        assertNotNull(expenses.get(0).getUuid());
        assertFalse(expenses.get(0).getUuid().isEmpty());

        Category first = expenses.get(0);
        db.deleteCategory(first.getId());
        assertEquals(11, db.getCategories("expense").size());
        db.close();

        DB reopened = new DB(context);
        assertEquals(11, reopened.getCategories("expense").size());
        assertFalse(reopened.categoryNameExists("expense", first.getName(), -1));
        reopened.close();
    }
}
