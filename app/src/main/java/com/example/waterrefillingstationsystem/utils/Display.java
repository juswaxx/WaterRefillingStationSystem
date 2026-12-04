package com.example.waterrefillingstationsystem.utils;

import java.math.BigDecimal;
import java.text.NumberFormat;
import java.util.Locale;

public final class Display {
    private static final Locale PHILIPPINES = Locale.forLanguageTag("en-PH");

    private Display() { }

    public static String money(long cents) {
        return NumberFormat.getCurrencyInstance(PHILIPPINES).format(BigDecimal.valueOf(cents, 2));
    }

    public static String label(String value) {
        if (value == null || value.isEmpty()) return "—";
        if ("GCASH".equals(value)) return "GCash";
        String plain = value.toLowerCase(Locale.ROOT).replace('_', ' ');
        return Character.toUpperCase(plain.charAt(0)) + plain.substring(1);
    }
}
