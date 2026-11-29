package com.andrew.fintrack.v4.util;

import org.junit.Test;

import static org.junit.Assert.assertEquals;

public class FormatUtilTest {
    private static final String NBSP = "\u00A0";

    @Test
    public void formatsWholeRublesWithoutKopecks() {
        assertEquals("39" + NBSP + "310" + NBSP + "₽",
                FormatUtil.moneyMinor(3_931_000L));
        assertEquals("0" + NBSP + "₽", FormatUtil.moneyMinor(0));
        assertEquals("1" + NBSP + "₽", FormatUtil.moneyMinor(100));
    }

    @Test
    public void formatsKopecksWithComma() {
        assertEquals("39" + NBSP + "310,50" + NBSP + "₽",
                FormatUtil.moneyMinor(3_931_050L));
        assertEquals("0,05" + NBSP + "₽", FormatUtil.moneyMinor(5));
    }

    @Test
    public void formatsNegativeAndDoubleInput() {
        assertEquals("−39" + NBSP + "310" + NBSP + "₽",
                FormatUtil.moneyMinor(-3_931_000L));
        assertEquals("39" + NBSP + "310,50" + NBSP + "₽",
                FormatUtil.money(39_310.50));
    }
}
