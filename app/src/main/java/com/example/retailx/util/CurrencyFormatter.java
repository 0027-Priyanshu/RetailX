package com.example.retailx.util;

public final class CurrencyFormatter {

    private CurrencyFormatter() {
    }

    public static String formatPaise(int paise) {
        return IndiaLocaleFormatter.formatCurrencyPaise(paise);
    }

    public static String formatPaise(long paise) {
        return IndiaLocaleFormatter.formatCurrencyPaise(paise);
    }

    public static String formatGstBps(int gstBps) {
        if (gstBps % 100 == 0) {
            return (gstBps / 100) + "% GST";
        }
        return String.format(IndiaLocaleFormatter.INDIA_LOCALE, "%.2f%% GST", gstBps / 100.0);
    }
}
