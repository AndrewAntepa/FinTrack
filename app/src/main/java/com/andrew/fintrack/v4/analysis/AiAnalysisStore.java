package com.andrew.fintrack.v4.analysis;

import android.content.Context;
import android.content.SharedPreferences;

/** Persists the last successful AI analysis for the "ИИ-анализ" tab. */
public final class AiAnalysisStore {
    static final String PREFS_NAME = "fintrack_ai_analysis_prefs";
    private static final String KEY_ANALYSIS = "ai_last_analysis";
    private static final String KEY_ANALYSIS_AT = "ai_last_analysis_at";

    private AiAnalysisStore() {
    }

    public static String getAnalysis(Context context) {
        return prefs(context).getString(KEY_ANALYSIS, null);
    }

    public static long getSavedAt(Context context) {
        return prefs(context).getLong(KEY_ANALYSIS_AT, 0L);
    }

    public static void save(Context context, String analysis, long savedAt) {
        prefs(context).edit()
                .putString(KEY_ANALYSIS, analysis)
                .putLong(KEY_ANALYSIS_AT, savedAt)
                .apply();
    }

    private static SharedPreferences prefs(Context context) {
        return context.getApplicationContext()
                .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
    }
}
