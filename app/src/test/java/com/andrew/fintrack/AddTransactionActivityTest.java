package com.andrew.fintrack;

import static org.junit.Assert.assertTrue;

import android.content.Context;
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
public class AddTransactionActivityTest {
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
    public void saveNewTransactionUsesSyncRepository() throws Exception {
        AddTransactionActivity activity = Robolectric.buildActivity(AddTransactionActivity.class)
                .setup()
                .get();

        ((EditText) activity.findViewById(R.id.etAmount)).setText("15.50");
        activity.findViewById(R.id.btnSave).performClick();

        assertTrue(repository.latch.await(5, TimeUnit.SECONDS));
        assertTrue(repository.createdTransaction);
    }

    private static class RecordingRepository extends SyncRepository {
        final CountDownLatch latch = new CountDownLatch(1);
        boolean createdTransaction;

        RecordingRepository(Context context, DB db) {
            super(context, db, "device-test", false);
        }

        @Override
        public SyncEntityRef createTransaction(double amount, String type, String category, String note,
                                               long accountId, long dateTimestamp, String spendingType) {
            createdTransaction = true;
            latch.countDown();
            return new SyncEntityRef(1, "00000000-0000-0000-0000-000000000001");
        }
    }
}
