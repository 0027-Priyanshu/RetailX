package com.example.retailx.util;

import java.text.DecimalFormatSymbols;
import java.text.NumberFormat;
import java.text.ParseException;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.TimeZone;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Formats numbers, INR currency values, dates (DD/MM/YYYY), and timestamps (Asia/Kolkata IST)
 * using the Indian locale ({@code en-IN}) while remaining compatible with Android API 24+.
 */
public final class IndiaLocaleFormatter {

    public static final Locale INDIA_LOCALE = Locale.forLanguageTag("en-IN");
    public static final TimeZone IST_TIME_ZONE = TimeZone.getTimeZone("Asia/Kolkata");

    private static final boolean NATIVE_INDIAN_GROUPING =
            "1,25,000".equals(NumberFormat.getNumberInstance(INDIA_LOCALE).format(125000L));

    private static final Pattern ISO_TIMESTAMP_PATTERN = Pattern.compile(
            "^(\\d{4}-\\d{2}-\\d{2}T\\d{2}:\\d{2}:\\d{2})(?:\\.(\\d+))?(Z|[+-]\\d{2}:?\\d{2})$"
    );

    private IndiaLocaleFormatter() {
    }

    public static String formatNumber(long value) {
        if (NATIVE_INDIAN_GROUPING) {
            NumberFormat nf = NumberFormat.getNumberInstance(INDIA_LOCALE);
            nf.setGroupingUsed(true);
            nf.setMaximumFractionDigits(0);
            return nf.format(value);
        }
        return formatIndianIntegerFallback(value);
    }

    public static String formatCurrencyPaise(long paise) {
        boolean negative = paise < 0;
        long absPaise = paise == Long.MIN_VALUE ? Long.MAX_VALUE : Math.abs(paise);
        long whole = absPaise / 100L;
        long fraction = absPaise % 100L;
        String groupedWhole = formatNumber(whole);
        DecimalFormatSymbols symbols = DecimalFormatSymbols.getInstance(INDIA_LOCALE);
        char decimalSeparator = symbols.getDecimalSeparator();
        String sign = negative ? "-" : "";
        return sign + "₹" + groupedWhole + decimalSeparator
                + String.format(INDIA_LOCALE, "%02d", fraction);
    }

    /**
     * Converts an ISO-8601 local date ({@code YYYY-MM-DD}) to {@code DD/MM/YYYY}.
     */
    public static String formatIsoDate(String isoDate) {
        if (isoDate == null) {
            return "-";
        }
        String trimmed = isoDate.trim();
        if (trimmed.isEmpty()) {
            return "-";
        }
        SimpleDateFormat parser = new SimpleDateFormat("yyyy-MM-dd", Locale.US);
        parser.setLenient(false);
        try {
            Date parsed = parser.parse(trimmed);
            if (parsed == null) {
                return trimmed;
            }
            SimpleDateFormat out = new SimpleDateFormat("dd/MM/yyyy", INDIA_LOCALE);
            return out.format(parsed);
        } catch (ParseException ex) {
            return trimmed;
        }
    }

    /**
     * Converts an ISO-8601 UTC or offset timestamp to {@code DD/MM/YYYY, hh:mm:ss a IST}
     * in {@code Asia/Kolkata}.
     */
    public static String formatIsoTimestampIst(String isoTimestamp) {
        if (isoTimestamp == null) {
            return "-";
        }
        String trimmed = isoTimestamp.trim();
        if (trimmed.isEmpty()) {
            return "-";
        }

        Date parsed = parseIsoInstant(trimmed);
        if (parsed == null) {
            return trimmed;
        }

        SimpleDateFormat out = new SimpleDateFormat("dd/MM/yyyy, hh:mm:ss a 'IST'", INDIA_LOCALE);
        out.setTimeZone(IST_TIME_ZONE);
        String formatted = out.format(parsed);
        return formatted.replace(" am ", " AM ").replace(" pm ", " PM ");
    }

    private static Date parseIsoInstant(String raw) {
        Matcher matcher = ISO_TIMESTAMP_PATTERN.matcher(raw);
        if (!matcher.matches()) {
            return null;
        }

        String base = matcher.group(1);
        String frac = matcher.group(2);
        String zone = matcher.group(3);

        String millis;
        if (frac == null || frac.isEmpty()) {
            millis = "000";
        } else if (frac.length() >= 3) {
            millis = frac.substring(0, 3);
        } else if (frac.length() == 2) {
            millis = frac + "0";
        } else {
            millis = frac + "00";
        }

        String normalizedZone;
        if ("Z".equals(zone)) {
            normalizedZone = "+0000";
        } else if (zone != null && zone.contains(":")) {
            normalizedZone = zone.replace(":", "");
        } else {
            normalizedZone = zone;
        }

        SimpleDateFormat parser = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSSZ", Locale.US);
        parser.setLenient(false);
        try {
            return parser.parse(base + "." + millis + normalizedZone);
        } catch (ParseException ex) {
            return null;
        }
    }

    private static String formatIndianIntegerFallback(long value) {
        boolean negative = value < 0;
        String digits = Long.toString(value == Long.MIN_VALUE ? Long.MAX_VALUE : Math.abs(value));
        if (digits.length() <= 3) {
            return (negative ? "-" : "") + digits;
        }
        StringBuilder sb = new StringBuilder();
        int len = digits.length();
        String lastThree = digits.substring(len - 3);
        String remaining = digits.substring(0, len - 3);
        while (remaining.length() > 2) {
            sb.insert(0, "," + remaining.substring(remaining.length() - 2));
            remaining = remaining.substring(0, remaining.length() - 2);
        }
        sb.insert(0, remaining);
        sb.append(",").append(lastThree);
        if (negative) {
            sb.insert(0, '-');
        }
        return sb.toString();
    }
}
