package com.andrew.fintrack.pc.util;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

public class FormatUtilTest {
    @Test
    public void formatsMoneyWithRussianSeparators() {
        assertEquals("1 234,56 ₽", FormatUtil.money(123456));
        assertEquals("0,00 ₽", FormatUtil.money(0));
        assertEquals("12,05 ₽", FormatUtil.money(1205));
        assertEquals("-0,05 ₽", FormatUtil.money(-5));
        assertEquals("-1 000 000,00 ₽", FormatUtil.money(-100000000));
    }

    @Test
    public void formatsIsoDate() {
        assertEquals("24.11.2026", FormatUtil.date("2026-11-24"));
        assertEquals("", FormatUtil.date(null));
        assertEquals("", FormatUtil.date(""));
        assertEquals("not-a-date", FormatUtil.date("not-a-date"));
    }

    @Test
    public void formatsTypeLabels() {
        assertEquals("Расход", FormatUtil.typeLabel("expense"));
        assertEquals("Доход", FormatUtil.typeLabel("income"));
        assertEquals("Перевод", FormatUtil.typeLabel("transfer"));
        assertEquals("Погашение кредитки", FormatUtil.typeLabel("credit_payment"));
        assertEquals("", FormatUtil.typeLabel(null));
    }

    @Test
    public void formatsCategoryLabels() {
        assertEquals("Перевод", FormatUtil.categoryLabel("transfer", "transfer"));
        assertEquals("Погашение кредитки", FormatUtil.categoryLabel("credit_payment", "credit_card"));
        assertEquals("Кредитная карта", FormatUtil.categoryLabel("expense", "credit_card"));
        assertEquals("Еда", FormatUtil.categoryLabel("expense", "Еда"));
        assertEquals("", FormatUtil.categoryLabel(null, null));
    }

    @Test
    public void parsesRublesIntoMinorUnits() {
        assertEquals(123456, FormatUtil.parseAmountMinor("1 234,56"));
        assertEquals(123456, FormatUtil.parseAmountMinor("1234.56"));
        assertEquals(1000, FormatUtil.parseAmountMinor("10"));
        assertEquals(5, FormatUtil.parseAmountMinor("0,05"));
        assertEquals(0, FormatUtil.parseAmountMinor(""));
        assertEquals(0, FormatUtil.parseAmountMinor(null));
        assertEquals(0, FormatUtil.parseAmountMinor("abc"));
    }
}
