package com.example.waterrefillingstationsystem;

import androidx.test.ext.junit.runners.AndroidJUnit4;

import com.example.waterrefillingstationsystem.utils.CustomerSignupInput;

import org.junit.Test;
import org.junit.runner.RunWith;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

@RunWith(AndroidJUnit4.class)
public final class CustomerSignupTest {
    @Test
    public void newAccountRequiresMatchingPasswords() {
        assertEquals(R.string.customer_password_minimum,
                CustomerSignupInput.passwordError("Short7", "Short7"));
        assertEquals(R.string.customer_password_mismatch,
                CustomerSignupInput.passwordError("SamplePassword8", "DifferentPassword8"));
        assertEquals(0, CustomerSignupInput.passwordError("SamplePassword8", "SamplePassword8"));
    }

    @Test
    public void registrationAndProfileRecoveryRequireValidContactInformation() {
        assertTrue(CustomerSignupInput.validName("Example Customer"));
        assertFalse(CustomerSignupInput.validName("X"));
        assertTrue(CustomerSignupInput.validPhone("+63 917 000 0001"));
        assertFalse(CustomerSignupInput.validPhone("1234"));
        assertFalse(CustomerSignupInput.validPhone("not a phone number"));
    }
}
