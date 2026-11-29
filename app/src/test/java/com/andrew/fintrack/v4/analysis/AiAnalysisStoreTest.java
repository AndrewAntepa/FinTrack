package com.andrew.fintrack.v4.analysis;

import android.content.Context;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35)
public class AiAnalysisStoreTest {
    private Context context;

    @Before
    public void setUp() {
        context = RuntimeEnvironment.getApplication();
        context.getSharedPreferences(AiAnalysisStore.PREFS_NAME, Context.MODE_PRIVATE)
                .edit().clear().commit();
    }

    @Test
    public void savesAndOverwritesAnalysisAndTimestamp() {
        assertNull(AiAnalysisStore.getAnalysis(context));
        assertEquals(0L, AiAnalysisStore.getSavedAt(context));

        AiAnalysisStore.save(context, "Первый анализ", 1000L);
        assertEquals("Первый анализ", AiAnalysisStore.getAnalysis(context));
        assertEquals(1000L, AiAnalysisStore.getSavedAt(context));

        AiAnalysisStore.save(context, "Второй анализ", 2000L);
        assertEquals("Второй анализ", AiAnalysisStore.getAnalysis(context));
        assertEquals(2000L, AiAnalysisStore.getSavedAt(context));
    }
}
