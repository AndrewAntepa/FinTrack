package com.andrew.fintrack.v4.fragments;

import android.text.Spanned;
import android.text.style.StyleSpan;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35)
public class AiAnalysisFragmentFormatTest {
    @Test
    public void convertsBulletsAndBoldAndRemovesMarkers() {
        CharSequence result = AiAnalysisFragment.formatAnalysisText(
                "* **Итог:** доходы 1000 ₽\n"
                        + "- Топ-3 категории\n"
                        + "# Заголовок с **жирным** текстом и *одиночной");

        assertEquals("• Итог: доходы 1000 ₽\n"
                + "• Топ-3 категории\n"
                + " Заголовок с жирным текстом и одиночной", result.toString());

        Spanned spanned = (Spanned) result;
        StyleSpan[] spans = spanned.getSpans(0, spanned.length(), StyleSpan.class);
        assertTrue(spans.length >= 2);
        int boldStart = result.toString().indexOf("жирным");
        boolean coversBold = false;
        for (StyleSpan span : spans) {
            if (span.getStyle() == android.graphics.Typeface.BOLD
                    && spanned.getSpanStart(span) <= boldStart
                    && spanned.getSpanEnd(span) >= boldStart + "жирным".length()) {
                coversBold = true;
            }
        }
        assertTrue(coversBold);
    }

    @Test
    public void handlesNullAndUnmatchedMarkers() {
        assertEquals("", AiAnalysisFragment.formatAnalysisText(null).toString());
        assertEquals("без звёзд", AiAnalysisFragment.formatAnalysisText("**без звёзд").toString());
        assertFalse(AiAnalysisFragment.formatAnalysisText("**текст**").toString().contains("*"));
    }
}
