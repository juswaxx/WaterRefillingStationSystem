package com.example.waterrefillingstationsystem.models;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Immutable order form values. The repository re-reads stock and prices in the transaction. */
public final class OrderDraft {
    public final String customerId;
    public final String type;
    public final String paymentMethod;
    public final String notes;
    public final List<Line> lines;

    public OrderDraft(String customerId, String type, String paymentMethod, String notes,
                      List<Line> lines) {
        this.customerId = customerId;
        this.type = type;
        this.paymentMethod = paymentMethod;
        this.notes = notes;
        this.lines = Collections.unmodifiableList(new ArrayList<>(lines));
    }

    public static final class Line {
        public final String productId;
        public final int quantity;
        public final long displayedPriceCents;

        public Line(String productId, int quantity, long displayedPriceCents) {
            this.productId = productId;
            this.quantity = quantity;
            this.displayedPriceCents = displayedPriceCents;
        }
    }
}
