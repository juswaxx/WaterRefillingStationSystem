package com.example.waterrefillingstationsystem.repositories;

import com.google.android.gms.tasks.Task;
import com.google.firebase.firestore.DocumentReference;
import com.google.firebase.firestore.DocumentSnapshot;
import com.google.firebase.firestore.FieldValue;
import com.google.firebase.firestore.FirebaseFirestore;
import com.google.firebase.firestore.FirebaseFirestoreException;
import com.google.firebase.firestore.Query;
import com.google.firebase.firestore.Source;
import com.google.firebase.firestore.Transaction;

import java.util.Collections;
import java.util.HashMap;
import java.util.Map;

import static com.google.firebase.firestore.FirebaseFirestoreException.Code.ALREADY_EXISTS;
import static com.google.firebase.firestore.FirebaseFirestoreException.Code.FAILED_PRECONDITION;
import static com.google.firebase.firestore.FirebaseFirestoreException.Code.NOT_FOUND;
import static com.google.firebase.firestore.FirebaseFirestoreException.Code.OUT_OF_RANGE;

public final class CatalogRepository {
    public static final long MAX_QUANTITY = 1_000_000L;
    public static final long MAX_PRICE_CENTS = 100_000_000L;

    private final FirebaseFirestore db = FirebaseFirestore.getInstance();

    public Query query(String collection, boolean activeOnly) {
        Query query = db.collection(collection);
        return activeOnly ? query.whereEqualTo("active", true) : query;
    }

    public Task<Void> saveCustomer(String id, String name, String phone, String address) {
        Map<String, Object> fields = new HashMap<>();
        fields.put("name", name);
        fields.put("phone", phone);
        fields.put("address", address);
        fields.put("updatedAt", FieldValue.serverTimestamp());
        if (id == null) {
            addCreationFields(fields);
            DocumentReference customer = db.collection("customers").document();
            return db.runTransaction(tx -> {
                tx.set(customer, fields);
                return null;
            });
        }
        return update(db.collection("customers").document(id), fields);
    }

    public Task<Void> saveProduct(String id, String name, String description, String containerSize,
                                  long priceCents, long initialQuantity, long lowStockThreshold,
                                  String actorUid) {
        Map<String, Object> fields = new HashMap<>();
        fields.put("name", name);
        fields.put("description", description);
        fields.put("containerSize", containerSize);
        fields.put("priceCents", priceCents);
        fields.put("lowStockThreshold", lowStockThreshold);
        fields.put("updatedAt", FieldValue.serverTimestamp());
        if (id != null) {
            return update(db.collection("products").document(id), fields);
        }

        DocumentReference product = db.collection("products").document();
        DocumentReference log = db.collection("inventory_logs").document();
        addCreationFields(fields);
        fields.put("quantity", initialQuantity);
        fields.put("lastStockLogId", initialQuantity == 0 ? "" : log.getId());

        // Opening stock and its audit entry are committed as a single inventory event.
        return db.runTransaction(tx -> {
            tx.set(product, fields);
            if (initialQuantity > 0) {
                tx.set(log, stockLog(product.getId(), actorUid, "INITIAL", 0, initialQuantity));
            }
            return null;
        });
    }

    public String newStockEventId() {
        return db.collection("inventory_logs").document().getId();
    }

    public Task<Void> adjustStock(String productId, long delta, String actorUid, String eventId) {
        DocumentReference product = db.collection("products").document(productId);
        DocumentReference log = db.collection("inventory_logs").document(eventId);

        // Read the event first so a retry after an uncertain commit cannot apply the delta twice.
        return db.runTransaction(tx -> {
            DocumentSnapshot applied = tx.get(log);
            if (applied.exists()) {
                Long appliedDelta = applied.getLong("delta");
                if ("ADJUSTMENT".equals(applied.getString("reason"))
                        && productId.equals(applied.getString("productId"))
                        && actorUid.equals(applied.getString("actorUid"))
                        && appliedDelta != null && appliedDelta == delta) {
                    return null;
                }
                throw new FirebaseFirestoreException("Adjustment already submitted.", FAILED_PRECONDITION);
            }
            // Read current stock before writing so concurrent inventory events are retried safely.
            DocumentSnapshot current = tx.get(product);
            if (!current.exists()) {
                throw new FirebaseFirestoreException("Product unavailable.", NOT_FOUND);
            }
            Long storedQuantity = current.getLong("quantity");
            long before = storedQuantity == null ? 0 : storedQuantity;
            long after = before + delta;
            if (delta == 0 || after < 0 || after > MAX_QUANTITY) {
                throw new FirebaseFirestoreException("Stock is outside the allowed range.", OUT_OF_RANGE);
            }
            tx.update(product, "quantity", after, "lastStockLogId", log.getId(),
                    "updatedAt", FieldValue.serverTimestamp());
            tx.set(log, stockLog(productId, actorUid, "ADJUSTMENT", before, after));
            return null;
        });
    }

    public Task<Void> saveUser(String uid, String name, String email, String role, boolean create) {
        DocumentReference user = db.collection("users").document(uid);
        Map<String, Object> fields = new HashMap<>();
        fields.put("name", name);
        fields.put("email", email);
        fields.put("role", role);
        fields.put("updatedAt", FieldValue.serverTimestamp());
        return db.runTransaction(tx -> {
            DocumentSnapshot current = tx.get(user);
            if (create) {
                if (current.exists()) {
                    throw new FirebaseFirestoreException("Account already onboarded.", ALREADY_EXISTS);
                }
                addCreationFields(fields);
                tx.set(user, fields);
            } else {
                if (!current.exists()) {
                    throw new FirebaseFirestoreException("Account unavailable.", NOT_FOUND);
                }
                tx.update(user, fields);
            }
            syncCourier(tx, uid, name, role, create || Boolean.TRUE.equals(current.getBoolean("active")));
            return null;
        });
    }

    public Task<DocumentSnapshot> stationSettings() {
        return db.collection("settings").document("station").get(Source.SERVER);
    }

    public Task<Void> saveStationSettings(String name, String contactPhone) {
        Map<String, Object> settings = new HashMap<>();
        settings.put("name", name);
        settings.put("contactPhone", contactPhone);
        settings.put("updatedAt", FieldValue.serverTimestamp());
        return db.collection("settings").document("station").set(settings);
    }

    public Task<Void> setActive(String collection, String id, boolean active) {
        Map<String, Object> fields = new HashMap<>();
        fields.put("active", active);
        fields.put("updatedAt", FieldValue.serverTimestamp());
        DocumentReference document = db.collection(collection).document(id);
        if (!"users".equals(collection)) return update(document, fields);

        return db.runTransaction(tx -> {
            DocumentSnapshot user = tx.get(document);
            if (!user.exists()) {
                throw new FirebaseFirestoreException("Account unavailable.", NOT_FOUND);
            }
            tx.update(document, fields);
            syncCourier(tx, id, user.getString("name"), user.getString("role"), active);
            return null;
        });
    }

    private void syncCourier(Transaction tx, String uid, String name, String role, boolean active) {
        DocumentReference courier = db.collection("couriers").document(uid);
        if (active && "DELIVERY".equals(role)) {
            tx.set(courier, Collections.singletonMap("name", name));
        } else {
            tx.delete(courier);
        }
    }

    private Task<Void> update(DocumentReference document, Map<String, Object> fields) {
        return db.runTransaction(tx -> {
            if (!tx.get(document).exists()) {
                throw new FirebaseFirestoreException("Record unavailable.", NOT_FOUND);
            }
            tx.update(document, fields);
            return null;
        });
    }

    private static void addCreationFields(Map<String, Object> fields) {
        fields.put("active", true);
        fields.put("createdAt", FieldValue.serverTimestamp());
    }

    private static Map<String, Object> stockLog(String productId, String actorUid, String reason,
                                                long before, long after) {
        Map<String, Object> fields = new HashMap<>();
        fields.put("productId", productId);
        fields.put("orderId", "");
        fields.put("actorUid", actorUid);
        fields.put("reason", reason);
        fields.put("delta", after - before);
        fields.put("quantityBefore", before);
        fields.put("quantityAfter", after);
        fields.put("createdAt", FieldValue.serverTimestamp());
        return fields;
    }
}
