package com.andrew.fintrack.v4.sheets;

import org.junit.Test;

import static org.junit.Assert.assertEquals;

public class AmountParserTest {
    @Test
    public void parsesMinorUnits() {
        assertEquals(123456L, AmountParser.parseMinor("1 234,56"));
        assertEquals(10000L, AmountParser.parseMinor("100"));
        assertEquals(50L, AmountParser.parseMinor("0,5"));
        assertEquals(0L, AmountParser.parseMinor(""));
        assertEquals(0L, AmountParser.parseMinor(null));
        assertEquals(0L, AmountParser.parseMinor(","));
        assertEquals(0L, AmountParser.parseMinor("abc"));
        assertEquals(1200L, AmountParser.parseMinor("12,"));
        assertEquals(1234L, AmountParser.parseMinor("12,345"));
    }

    @Test
    public void formatsGroupsAndComma() {
        String nbsp = "\u00A0";
        assertEquals("1" + nbsp + "234,56", AmountParser.format("1234,56"));
        assertEquals("100", AmountParser.format("100"));
        assertEquals("1" + nbsp + "000" + nbsp + "000", AmountParser.format("1000000"));
        assertEquals("12,5", AmountParser.format("12,5"));
        assertEquals("12,", AmountParser.format("12,"));
        assertEquals("", AmountParser.format(""));
    }

    @Test
    public void appendsDigitsAndComma() {
        assertEquals("1", AmountParser.appendDigit("", '1'));
        assertEquals("0", AmountParser.appendDigit("", '0'));
        assertEquals("5", AmountParser.appendDigit("0", '5'));
        assertEquals("0", AmountParser.appendDigit("0", '0'));
        assertEquals("123", AmountParser.appendDigit("12", '3'));
        assertEquals("12,34", AmountParser.appendDigit("12,3", '4'));
        assertEquals("12,34", AmountParser.appendDigit("12,34", '5'));

        assertEquals("12,", AmountParser.appendComma("12"));
        assertEquals("12,3", AmountParser.appendComma("12,3"));
        assertEquals("", AmountParser.appendComma(""));
        assertEquals(",", AmountParser.appendComma(","));
    }

    @Test
    public void backspaceRemovesLastCharacter() {
        assertEquals("12", AmountParser.backspace("123"));
        assertEquals("12,", AmountParser.backspace("12,3"));
        assertEquals("1", AmountParser.backspace("12"));
        assertEquals("", AmountParser.backspace("1"));
        assertEquals("", AmountParser.backspace(""));
        assertEquals("", AmountParser.backspace(null));
    }
}
