package com.example.waterrefillingstationsystem.repositories;

import com.google.android.gms.tasks.Task;
import com.google.firebase.firestore.DocumentReference;
import com.google.firebase.firestore.DocumentSnapshot;
import com.google.firebase.firestore.FieldValue;
import com.google.firebase.firestore.FirebaseFirestore;
import com.google.firebase.firestore.FirebaseFirestoreException;
import com.google.firebase.firestore.Query;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

public final class CustomerOrderRepository {
    public static final String REQUESTS = "customer_requests";
    public static final String SUBMITTED = "SUBMITTED";
    public static final String CONFIRMED = "CONFIRMED";
    public static final String DECLINED = "DECLINED";

    private final FirebaseFirestore db = FirebaseFirestore.getInstance();

    public DocumentReference account(String uid) {
        return db.collection("customer_accounts").document(uid);
    }

    public Task<Void> createAccount(String uid, String name, String phone) {
        DocumentReference reference = account(uid);
        Map<String, Object> profile = new HashMap<>();
        profile.put("name", name);
        profile.put("phone", phone);
        profile.put("createdAt", FieldValue.serverTimestamp());
        return db.runTransaction(tx -> {
            if (!tx.get(reference).exists()) tx.set(reference, profile);
            return null;
        });
    }

    public Query customerRequests(String uid) {
        return db.collection(REQUESTS).whereEqualTo("customerUid", uid)
                .orderBy("createdAt", Query.Direction.DESCENDING).limit(50);
    }

    public Query pendingRequests() {
        return db.collection(REQUESTS).whereEqualTo("status", SUBMITTED);
    }

    public DocumentReference newRequest() {
        return db.collection(REQUESTS).document();
    }

    public DocumentReference order(String requestId) {
        return db.collection("orders").document(requestId);
    }

    public Task<Void> submit(DocumentReference request, DocumentSnapshot profile, String type, String address,
                             String paymentMethod, List<Map<String, Object>> items, long totalCents) {
        Map<String, Object> fields = new HashMap<>();
        fields.put("customerUid", profile.getId());
        fields.put("customerName", profile.getString("name"));
        fields.put("customerPhone", profile.getString("phone"));
        fields.put("customerAddress", address);
        fields.put("type", type);
        fields.put("paymentMethod", paymentMethod);
        fields.put("items", items);
        fields.put("totalCents", totalCents);
        fields.put("status", SUBMITTED);
        fields.put("createdAt", FieldValue.serverTimestamp());
        fields.put("updatedAt", FieldValue.serverTimestamp());
        return db.runTransaction(tx -> {
            tx.set(request, fields);
            return null;
        });
    }

    public Task<Void> decline(DocumentReference request) {
        return db.runTransaction(tx -> {
            DocumentSnapshot current = tx.get(request);
            String status = current.getString("status");
            if (DECLINED.equals(status)) return null;
            if (!SUBMITTED.equals(status)) {
                throw new FirebaseFirestoreException("This request has already been reviewed.",
                        FirebaseFirestoreException.Code.FAILED_PRECONDITION);
            }
            tx.update(request, "status", DECLINED, "updatedAt", FieldValue.serverTimestamp());
            return null;
        });
    }
}
