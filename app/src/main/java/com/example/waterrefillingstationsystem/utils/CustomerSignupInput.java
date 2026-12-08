package com.example.waterrefillingstationsystem.utils;

import com.example.waterrefillingstationsystem.R;

public final class CustomerSignupInput {
    private CustomerSignupInput() { }

    public static boolean validName(String value) {
        return value.length() >= 2 && value.length() <= 100;
    }

    public static boolean validPhone(String value) {
        return value.length() <= 25 && value.matches("[+]?(?:[() .-]*[0-9]){7,15}[() .-]*");
    }

    public static int passwordError(String password, String confirmation) {
        if (password.length() < 8) return R.string.customer_password_minimum;
        return password.equals(confirmation) ? 0 : R.string.customer_password_mismatch;
    }
}
