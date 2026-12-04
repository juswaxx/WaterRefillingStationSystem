package com.example.waterrefillingstationsystem.models;

import com.google.firebase.Timestamp;
import com.google.firebase.firestore.DocumentSnapshot;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;

public final class Sale {
    public final String id;
    public final String customer;
    public final String method;
    public final long totalCents;
    public final long recordedAt;
    public final List<Line> items;

    public Sale(String id, String customer, String method, long totalCents,
                long recordedAt, List<Line> items) {
        this.id = id;
        this.customer = customer;
        this.method = method;
        this.totalCents = totalCents;
        this.recordedAt = recordedAt;
        this.items = Collections.unmodifiableList(new ArrayList<>(items));
    }

    public static Sale from(DocumentSnapshot snapshot) {
        // A pending local write is not a recorded sale until the server commits it.
        if (snapshot.getMetadata().hasPendingWrites()) return null;
        Timestamp timestamp = snapshot.getTimestamp("createdAt");
        Long total = snapshot.getLong("totalCents");
        Object products = snapshot.get("items");
        String name = snapshot.getString("customerName");
        String method = snapshot.getString("paymentMethod");
        if (timestamp == null || total == null || total < 0 || !(products instanceof List)
                || name == null || method == null) return null;

        List<Line> lines = new ArrayList<>();
        for (Object product : (List<?>) products) {
            if (!(product instanceof Map)) return null;
            Map<?, ?> item = (Map<?, ?>) product;
            Object id = item.get("productId");
            Object title = item.get("productName");
            Object quantity = item.get("quantity");
            Object price = item.get("unitPriceCents");
            if (!(id instanceof String) || !(title instanceof String)
                    || !(quantity instanceof Long) || !(price instanceof Long)
                    || (Long) quantity <= 0 || (Long) price < 0) return null;
            lines.add(new Line((String) id, (String) title, (Long) quantity, (Long) price));
        }
        return new Sale(snapshot.getId(), name, method, total, timestamp.toDate().getTime(), lines);
    }

    public static final class Line {
        public final String productId;
        public final String name;
        public final long quantity;
        public final long unitPriceCents;

        public Line(String productId, String name, long quantity, long unitPriceCents) {
            this.productId = productId;
            this.name = name;
            this.quantity = quantity;
            this.unitPriceCents = unitPriceCents;
        }
    }
}
