package com.andrew.fintrack;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import android.content.SharedPreferences;
import android.widget.EditText;

import com.andrew.fintrack.network.ApiClient;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class ServerSettingsActivityTest {
    private Context context;

    @Before
    public void setUp() {
        context = RuntimeEnvironment.getApplication();
        SharedPreferences prefs = context.getSharedPreferences(ApiClient.PREFS_NAME, Context.MODE_PRIVATE);
        prefs.edit().clear().apply();
        ApiClient.reset();
    }

    @Test
    public void normalizesServerUrls() {
        assertEquals("http://100.64.0.1:18080/api/v1/",
                ServerSettingsActivity.normalizeServerUrl("http://100.64.0.1:18080"));
        assertEquals("http://100.64.0.1:18080/api/v1/",
                ServerSettingsActivity.normalizeServerUrl(" http://100.64.0.1:18080/ "));
        assertEquals("https://example.com/api/v1/",
                ServerSettingsActivity.normalizeServerUrl("https://example.com/api/v1"));
        assertEquals("https://example.com/api/v1/",
                ServerSettingsActivity.normalizeServerUrl("https://example.com/api/v1/"));
    }

    @Test
    public void rejectsInvalidServerUrls() {
        assertNull(ServerSettingsActivity.normalizeServerUrl(null));
        assertNull(ServerSettingsActivity.normalizeServerUrl(""));
        assertNull(ServerSettingsActivity.normalizeServerUrl("ftp://100.64.0.1:18080"));
        assertNull(ServerSettingsActivity.normalizeServerUrl("100.64.0.1:18080"));
        assertFalse(ServerSettingsActivity.isValidServerUrl("not a url"));
    }

    @Test
    public void savesAndReadsBaseUrl() {
        assertEquals(ApiClient.DEFAULT_BASE_URL, ApiClient.resolveBaseUrl(context));

        ApiClient.saveBaseUrl(context, "http://100.64.0.1:18080");

        assertEquals("http://100.64.0.1:18080/api/v1/", ApiClient.resolveBaseUrl(context));
        assertTrue(ServerSettingsActivity.isValidServerUrl(ApiClient.resolveBaseUrl(context)));
    }

    @Test
    public void activityShowsCurrentUrl() {
        ApiClient.saveBaseUrl(context, "http://100.64.0.1:18080");

        ServerSettingsActivity activity = Robolectric.buildActivity(ServerSettingsActivity.class)
                .setup()
                .get();

        EditText input = activity.findViewById(R.id.serverUrlEdit);
        assertEquals("http://100.64.0.1:18080/api/v1/", input.getText().toString());
    }
}
