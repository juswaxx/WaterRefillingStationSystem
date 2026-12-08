package com.example.waterrefillingstationsystem.repositories;

import com.example.waterrefillingstationsystem.models.DateWindow;
import com.google.firebase.Timestamp;
import com.google.firebase.firestore.FirebaseFirestore;
import com.google.firebase.firestore.Query;

import java.util.Arrays;
import java.util.Date;

public final class AnalyticsRepository {
    private final FirebaseFirestore db = FirebaseFirestore.getInstance();

    public Query customers() {
        return db.collection("customers");
    }

    public Query products() {
        return db.collection("products").whereEqualTo("active", true);
    }

    public Query todayOrders(DateWindow window) {
        return db.collection("orders")
                .whereGreaterThanOrEqualTo("createdAt", timestamp(window.start))
                .whereLessThan("createdAt", timestamp(window.end))
                .orderBy("createdAt", Query.Direction.DESCENDING);
    }

    public Query pendingOrders() {
        return db.collection("orders").whereEqualTo("status", "PENDING");
    }

    public Query pendingCustomerRequests() {
        return db.collection("customer_requests")
                .whereEqualTo("status", "SUBMITTED")
                .orderBy("createdAt", Query.Direction.DESCENDING);
    }

    public Query completedOrders() {
        return db.collection("orders").whereEqualTo("status", "COMPLETED");
    }

    public Query activeDeliveries() {
        return db.collection("deliveries")
                .whereIn("status", Arrays.asList("PENDING", "PROCESSING", "OUT_FOR_DELIVERY"));
    }

    public Query assignedDeliveries(String uid) {
        return db.collection("deliveries").whereEqualTo("assignedTo", uid);
    }

    public Query sales(DateWindow window) {
        return db.collection("transactions")
                .whereGreaterThanOrEqualTo("createdAt", timestamp(window.start))
                .whereLessThan("createdAt", timestamp(window.end))
                .orderBy("createdAt", Query.Direction.DESCENDING);
    }

    public Query recentSales() {
        return db.collection("transactions").orderBy("createdAt", Query.Direction.DESCENDING).limit(5);
    }

    private static Timestamp timestamp(long millis) { return new Timestamp(new Date(millis)); }
}
