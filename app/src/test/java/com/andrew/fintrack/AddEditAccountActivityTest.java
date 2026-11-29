package com.andrew.fintrack;

import static org.junit.Assert.assertTrue;

import android.content.Context;
import android.content.Intent;
import android.widget.EditText;

import com.andrew.fintrack.sync.SyncRepository;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class AddEditAccountActivityTest {
    private Context context;
    private DB db;
    private RecordingRepository repository;

    @Before
    public void setUp() {
        context = RuntimeEnvironment.getApplication();
        context.deleteDatabase(DB.DB_NAME);
        db = new DB(context);
        repository = new RecordingRepository(context, db);
        SyncRepository.setInstanceForTest(repository);
    }

    @After
    public void tearDown() {
        SyncRepository.setInstanceForTest(null);
        db.close();
        context.deleteDatabase(DB.DB_NAME);
    }

    @Test
    public void saveNewAccountUsesSyncRepository() throws Exception {
        AddEditAccountActivity activity = Robolectric.buildActivity(AddEditAccountActivity.class)
                .setup()
                .get();

        ((EditText) activity.findViewById(R.id.accountName)).setText("Wallet");
        ((EditText) activity.findViewById(R.id.accountBalance)).setText("100");
        activity.findViewById(R.id.btnSaveAccount).performClick();

        assertTrue(repository.latch.await(5, TimeUnit.SECONDS));
        assertTrue(repository.createdAccount);
    }

    @Test
    public void updateAccountUsesSyncRepository() throws Exception {
        repository.reset();
        long accountId = db.getDefaultAccountId();
        Intent intent = new Intent(context, AddEditAccountActivity.class)
                .putExtra(AddEditAccountActivity.EXTRA_ACCOUNT_ID, accountId);

        AddEditAccountActivity activity = Robolectric.buildActivity(AddEditAccountActivity.class, intent)
                .setup()
                .get();

        ((EditText) activity.findViewById(R.id.accountName)).setText("Renamed");
        activity.findViewById(R.id.btnSaveAccount).performClick();

        assertTrue(repository.latch.await(5, TimeUnit.SECONDS));
        assertTrue(repository.updatedAccount);
    }

    private static class RecordingRepository extends SyncRepository {
        CountDownLatch latch = new CountDownLatch(1);
        boolean createdAccount;
        boolean updatedAccount;

        RecordingRepository(Context context, DB db) {
            super(context, db, "device-test", false);
        }

        void reset() {
            latch = new CountDownLatch(1);
            createdAccount = false;
            updatedAccount = false;
        }

        @Override
        public SyncEntityRef createAccount(String name, String type, String description, String color,
                                           int sortOrder, double creditLimit, long initialBalanceMinor) {
            createdAccount = true;
            latch.countDown();
            return new SyncEntityRef(1, "00000000-0000-0000-0000-000000000001");
        }

        @Override
        public SyncEntityRef updateAccount(long id, String name, String description, String color,
                                           double creditLimit) {
            updatedAccount = true;
            latch.countDown();
            return new SyncEntityRef(id, "00000000-0000-0000-0000-000000000001");
        }
    }
}
