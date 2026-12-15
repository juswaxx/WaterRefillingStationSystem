package com.example.waterrefillingstationsystem.models;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/** Business rules shared by the order form, action dialogs, and transactions. */
public final class OrderState {
    public static final String WALK_IN = "WALK_IN";
    public static final String PICKUP = "PICKUP";
    public static final String DELIVERY = "DELIVERY";
    public static final String PENDING = "PENDING";
    public static final String PROCESSING = "PROCESSING";
    public static final String READY = "READY_FOR_PICKUP";
    public static final String OUT = "OUT_FOR_DELIVERY";
    public static final String RECEIVED = "RECEIVED";
    public static final String COMPLETED = "COMPLETED";
    public static final String CANCELLED = "CANCELLED";
    public static final String PAID = "PAID";
    public static final String UNPAID = "UNPAID";
    public static final String WALK_IN_CUSTOMER = "Walk-in customer";
    public static final int MAX_LINES = 3;
    public static final int MAX_QUANTITY = 1_000_000;
    public static final int MAX_NOTES = 1_000;
    public static final List<String> TYPES = Collections.unmodifiableList(
            Arrays.asList(WALK_IN, PICKUP, DELIVERY));
    public static final List<String> PAYMENTS = Collections.unmodifiableList(
            Arrays.asList("CASH", "GCASH", "BANK_TRANSFER"));
    public static final List<String> STATUSES = Collections.unmodifiableList(
            Arrays.asList(PENDING, PROCESSING, READY, OUT, RECEIVED, COMPLETED, CANCELLED));

    private OrderState() {}

    public static List<String> next(String type, String status, boolean assigned,
                                    boolean paid, boolean courier, boolean onlineDelivery) {
        List<String> actions = new ArrayList<>();
        if (courier) {
            if (assigned && DELIVERY.equals(type)) {
                if (PENDING.equals(status) || PROCESSING.equals(status)) actions.add(OUT);
                if ((onlineDelivery ? RECEIVED : OUT).equals(status)) actions.add(COMPLETED);
            }
            return actions;
        }
        if (PENDING.equals(status)) {
            actions.add(PROCESSING);
            if (WALK_IN.equals(type)) actions.add(COMPLETED);
        }
        if (PROCESSING.equals(status)) {
            if (PICKUP.equals(type)) actions.add(READY);
            if (WALK_IN.equals(type)) actions.add(COMPLETED);
            if (DELIVERY.equals(type) && assigned && !onlineDelivery) actions.add(OUT);
        }
        if (READY.equals(status) || (OUT.equals(status) && !onlineDelivery)) actions.add(COMPLETED);
        if (!paid && STATUSES.contains(status) && !COMPLETED.equals(status)
                && !RECEIVED.equals(status) && !CANCELLED.equals(status)) {
            actions.add(CANCELLED);
        }
        return actions;
    }

    public static boolean canPay(String status, String payment, boolean courier) {
        return !courier && STATUSES.contains(status) && !CANCELLED.equals(status)
                && UNPAID.equals(payment);
    }

    public static boolean canAssign(String type, String status, boolean courier) {
        return !courier && DELIVERY.equals(type)
                && (PENDING.equals(status) || PROCESSING.equals(status));
    }

    public static boolean isRecognizedSale(String status, String payment) {
        return COMPLETED.equals(status) && PAID.equals(payment);
    }

    public static String label(String value) {
        switch (value) {
            case WALK_IN: return "Walk-in";
            case PICKUP: return "Pickup";
            case DELIVERY: return "Delivery";
            case PENDING: return "Pending";
            case PROCESSING: return "Processing";
            case READY: return "Ready for Pickup";
            case OUT: return "Out for Delivery";
            case RECEIVED: return "Received by Customer";
            case COMPLETED: return "Completed";
            case CANCELLED: return "Cancelled";
            case PAID: return "Paid";
            case UNPAID: return "Unpaid";
            case "CASH": return "Cash";
            case "GCASH": return "GCash";
            case "BANK_TRANSFER": return "Bank transfer";
            default: return value;
        }
    }
}
