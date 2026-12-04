package com.example.retailx;

import com.example.retailx.util.CurrencyFormatter;
import com.example.retailx.util.IndiaLocaleFormatter;

import org.junit.Test;

import static org.junit.Assert.assertEquals;

public class IndiaLocaleFormatterTest {

    @Test
    public void formatsInrCurrencyWithIndianGrouping() {
        assertEquals("₹0.00", CurrencyFormatter.formatPaise(0));
        assertEquals("₹54.00", CurrencyFormatter.formatPaise(5400));
        assertEquals("₹1,25,000.00", CurrencyFormatter.formatPaise(12500000L));
        assertEquals("₹1,00,00,000.00", CurrencyFormatter.formatPaise(1000000000L));
        assertEquals("-₹1,250.50", CurrencyFormatter.formatPaise(-125050L));
    }

    @Test
    public void formatsNumbersWithIndianGrouping() {
        assertEquals("0", IndiaLocaleFormatter.formatNumber(0));
        assertEquals("999", IndiaLocaleFormatter.formatNumber(999));
        assertEquals("1,25,000", IndiaLocaleFormatter.formatNumber(125000));
        assertEquals("1,00,00,000", IndiaLocaleFormatter.formatNumber(10000000));
        assertEquals("-1,25,000", IndiaLocaleFormatter.formatNumber(-125000));
    }

    @Test
    public void formatsIsoLocalDateToIndianDdMmYyyy() {
        assertEquals("30/04/2027", IndiaLocaleFormatter.formatIsoDate("2027-04-30"));
        assertEquals("01/01/2026", IndiaLocaleFormatter.formatIsoDate("2026-01-01"));
        assertEquals("-", IndiaLocaleFormatter.formatIsoDate(null));
        assertEquals("-", IndiaLocaleFormatter.formatIsoDate("   "));
        assertEquals("not-a-date", IndiaLocaleFormatter.formatIsoDate("not-a-date"));
    }

    @Test
    public void formatsIsoTimestampInAsiaKolkataIst() {
        assertEquals(
                "04/12/2026, 08:00:15 PM IST",
                IndiaLocaleFormatter.formatIsoTimestampIst("2026-12-04T14:30:15Z")
        );
        assertEquals(
                "04/12/2026, 08:00:15 PM IST",
                IndiaLocaleFormatter.formatIsoTimestampIst("2026-12-04T14:30:15.123456Z")
        );
        assertEquals(
                "05/12/2026, 01:15:00 AM IST",
                IndiaLocaleFormatter.formatIsoTimestampIst("2026-12-04T19:45:00Z")
        );
        assertEquals(
                "04/12/2026, 08:00:15 PM IST",
                IndiaLocaleFormatter.formatIsoTimestampIst("2026-12-04T20:00:15+05:30")
        );
        assertEquals("-", IndiaLocaleFormatter.formatIsoTimestampIst(null));
    }
}
