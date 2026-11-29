package com.andrew.fintrack.v4.theme;

import android.content.Context;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import static org.junit.Assert.assertEquals;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35)
public class ThemeManagerTest {
    private Context context;
    private ThemeManager manager;

    @Before
    public void setUp() {
        context = RuntimeEnvironment.getApplication();
        context.getSharedPreferences("fintrack_theme_prefs", Context.MODE_PRIVATE)
                .edit().clear().commit();
        manager = ThemeManager.getInstance(context);
    }

    @Test
    public void defaultsToOliveAndPersistsSelection() {
        assertEquals(ThemeManager.SCHEME_OLIVE, manager.getScheme());

        manager.setScheme(ThemeManager.SCHEME_BLUE);
        assertEquals(ThemeManager.SCHEME_BLUE, manager.getScheme());

        manager.setScheme(ThemeManager.SCHEME_PURPLE);
        assertEquals(ThemeManager.SCHEME_PURPLE, manager.getScheme());

        manager.setScheme(ThemeManager.SCHEME_SYSTEM);
        assertEquals(ThemeManager.SCHEME_SYSTEM, manager.getScheme());

        manager.setScheme("unsupported");
        assertEquals(ThemeManager.SCHEME_OLIVE, manager.getScheme());
    }
}
