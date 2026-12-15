package com.example.waterrefillingstationsystem.models;

import static com.example.waterrefillingstationsystem.models.OrderState.*;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;

public final class OrderStateTest {
    @Test
    public void pickupMustBeReadyBeforeCompletion() {
        assertEquals(Arrays.asList(PROCESSING, CANCELLED), next(PICKUP, PENDING, false, false, false, false));
        assertEquals(Arrays.asList(READY, CANCELLED), next(PICKUP, PROCESSING, false, false, false, false));
        assertEquals(Arrays.asList(COMPLETED, CANCELLED), next(PICKUP, READY, false, false, false, false));
    }

    @Test
    public void walkInCanBeCompletedAtTheCounter() {
        assertTrue(next(WALK_IN, PENDING, false, false, false, false).contains(COMPLETED));
    }

    @Test
    public void deliveryCannotBeDispatchedWithoutAssignment() {
        assertFalse(next(DELIVERY, PROCESSING, false, false, false, false).contains(OUT));
        assertTrue(next(DELIVERY, PROCESSING, true, false, false, false).contains(OUT));
    }

    @Test
    public void courierCanOnlyDispatchAndCompleteAssignedDelivery() {
        assertTrue(next(DELIVERY, PENDING, false, false, true, false).isEmpty());
        assertTrue(next(DELIVERY, PROCESSING, false, false, true, false).isEmpty());
        assertEquals(Collections.singletonList(OUT), next(DELIVERY, PENDING, true, false, true, false));
        assertEquals(Collections.singletonList(OUT), next(DELIVERY, PROCESSING, true, false, true, false));
        assertEquals(Collections.singletonList(COMPLETED), next(DELIVERY, OUT, true, true, true, false));
        assertFalse(canAssign(DELIVERY, PROCESSING, true));
        assertFalse(canPay(OUT, UNPAID, true));
    }

    @Test
    public void onlineDeliveryRequiresCustomerReceiptBeforeCourierFinishes() {
        assertEquals(Collections.singletonList(OUT), next(DELIVERY, PROCESSING, true, false, true, true));
        assertTrue(next(DELIVERY, OUT, true, false, true, true).isEmpty());
        assertEquals(Collections.singletonList(COMPLETED),
                next(DELIVERY, RECEIVED, true, false, true, true));
        assertEquals(Collections.singletonList(CANCELLED),
                next(DELIVERY, PROCESSING, true, false, false, true));
        assertTrue(next(DELIVERY, RECEIVED, true, false, false, true).isEmpty());
        assertFalse(isRecognizedSale(RECEIVED, PAID));
    }

    @Test
    public void paidAndTerminalOrdersCannotBeCancelled() {
        assertFalse(next(DELIVERY, OUT, true, true, false, false).contains(CANCELLED));
        assertTrue(next(PICKUP, COMPLETED, false, false, false, false).isEmpty());
        assertTrue(next(WALK_IN, CANCELLED, false, false, false, false).isEmpty());
        assertFalse(canPay(CANCELLED, UNPAID, false));
    }

    @Test
    public void revenueRequiresBothCompletionAndPayment() {
        assertTrue(canPay(COMPLETED, UNPAID, false));
        assertTrue(isRecognizedSale(COMPLETED, PAID));
        assertFalse(isRecognizedSale(COMPLETED, UNPAID));
        assertFalse(isRecognizedSale(PROCESSING, PAID));
        assertFalse(isRecognizedSale(CANCELLED, PAID));
    }
}
