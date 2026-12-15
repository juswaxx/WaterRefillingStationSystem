package com.example.waterrefillingstationsystem.repositories;

import com.example.waterrefillingstationsystem.models.OrderDraft;
import com.example.waterrefillingstationsystem.models.OrderState;
import com.google.android.gms.tasks.Task;
import com.google.android.gms.tasks.Tasks;
import com.google.firebase.firestore.DocumentReference;
import com.google.firebase.firestore.DocumentSnapshot;
import com.google.firebase.firestore.FieldValue;
import com.google.firebase.firestore.FirebaseFirestore;
import com.google.firebase.firestore.FirebaseFirestoreException;
import com.google.firebase.firestore.Query;
import com.google.firebase.firestore.Transaction;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Coordinates each workflow event as one Firestore transaction. */
public final class OrderRepository {
    private final FirebaseFirestore db;

    public OrderRepository(FirebaseFirestore db) {
        this.db = db;
    }

    public Query orders() {
        return db.collection("orders").orderBy("createdAt", Query.Direction.DESCENDING);
    }

    public Query deliveries(String uid, boolean courier) {
        Query query = db.collection("deliveries");
        if (courier) query = query.whereEqualTo("assignedTo", uid);
        return query.orderBy("createdAt", Query.Direction.DESCENDING);
    }

    public Query activeCustomers() {
        return db.collection("customers").whereEqualTo("active", true);
    }

    public Query activeProducts() {
        return db.collection("products").whereEqualTo("active", true);
    }

    public Query couriers(boolean administrator) {
        if (administrator) {
            return db.collection("users").whereEqualTo("role", OrderState.DELIVERY)
                    .whereEqualTo("active", true);
        }
        return db.collection("couriers");
    }

    public String newOrderId() {
        return db.collection("orders").document().getId();
    }

    public Task<Void> create(String orderId, String actor, OrderDraft draft) {
        try {
            validate(draft);
        } catch (FirebaseFirestoreException invalid) {
            return Tasks.forException(invalid);
        }
        DocumentReference order = row("orders", orderId);
        return db.runTransaction(transaction -> {
            // Reusing the draft ID makes re-submission after rotation or a network retry safe.
            DocumentSnapshot existing = transaction.get(order);
            if (existing.exists()) {
                require(actor.equals(text(existing, "createdBy")), "The order ID is already in use.");
                return null;
            }

            String name = OrderState.WALK_IN_CUSTOMER;
            String phone = "";
            String address = "";
            if (!draft.customerId.isEmpty()) {
                DocumentSnapshot customer = transaction.get(row("customers", draft.customerId));
                require(customer.exists() && Boolean.TRUE.equals(customer.getBoolean("active")),
                        "This customer is inactive. Choose an active customer.");
                name = text(customer, "name");
                phone = text(customer, "phone");
                address = text(customer, "address");
            }
            writeNewOrder(transaction, order, actor, draft, name, phone, address, false);
            return null;
        });
    }

    public Task<Void> confirmCustomerRequest(String id, String actor) {
        DocumentReference request = row(CustomerOrderRepository.REQUESTS, id);
        DocumentReference order = row("orders", id);
        return db.runTransaction(transaction -> {
            DocumentSnapshot pending = transaction.get(request);
            DocumentSnapshot existing = transaction.get(order);
            if (existing.exists() && Boolean.TRUE.equals(existing.getBoolean("online"))
                    && CustomerOrderRepository.CONFIRMED.equals(text(pending, "status"))) {
                return null;
            }
            require(pending.exists() && !existing.exists()
                    && CustomerOrderRepository.SUBMITTED.equals(text(pending, "status")),
                    "This request has already been reviewed.");

            List<OrderDraft.Line> lines = new ArrayList<>();
            for (Map<String, Object> item : items(pending)) {
                lines.add(new OrderDraft.Line((String) item.get("productId"),
                        ((Number) item.get("quantity")).intValue(),
                        ((Number) item.get("unitPriceCents")).longValue()));
            }
            OrderDraft draft = new OrderDraft(text(pending, "customerUid"), text(pending, "type"),
                    text(pending, "paymentMethod"), "Online customer order", lines);
            validate(draft);
            writeNewOrder(transaction, order, actor, draft, text(pending, "customerName"),
                    text(pending, "customerPhone"), text(pending, "customerAddress"), true);
            transaction.update(request, "status", CustomerOrderRepository.CONFIRMED,
                    "updatedAt", FieldValue.serverTimestamp());
            return null;
        });
    }

    private void writeNewOrder(Transaction transaction, DocumentReference order, String actor,
                               OrderDraft draft, String name, String phone, String address,
                               boolean online) throws FirebaseFirestoreException {
        List<StockChange> stockChanges = new ArrayList<>();
        List<Map<String, Object>> lines = new ArrayList<>();
        long total = 0;
        for (OrderDraft.Line choice : draft.lines) {
            DocumentSnapshot product = transaction.get(row("products", choice.productId));
            require(product.exists() && Boolean.TRUE.equals(product.getBoolean("active")),
                    "A selected product is no longer active.");
            String productName = text(product, "name");
            long unitPrice = number(product, "priceCents");
            require(unitPrice == choice.displayedPriceCents,
                    productName + " has a new price. Review the order before confirming.");
            long before = number(product, "quantity");
            require(before >= choice.quantity, productName + " has only " + before + " in stock.");
            stockChanges.add(new StockChange(product.getReference(), before, before - choice.quantity));
            Map<String, Object> line = new HashMap<>();
            line.put("productId", product.getId());
            line.put("productName", productName);
            line.put("quantity", choice.quantity);
            line.put("unitPriceCents", unitPrice);
            lines.add(line);
            total += unitPrice * choice.quantity;
        }

        Map<String, Object> fields = new HashMap<>();
        fields.put("customerId", draft.customerId);
        fields.put("customerName", name);
        fields.put("customerPhone", phone);
        fields.put("customerAddress", address);
        fields.put("items", lines);
        fields.put("totalCents", total);
        fields.put("type", draft.type);
        fields.put("paymentMethod", draft.paymentMethod);
        fields.put("paymentStatus", OrderState.UNPAID);
        fields.put("status", OrderState.PENDING);
        fields.put("assignedTo", "");
        fields.put("notes", draft.notes);
        fields.put("createdBy", actor);
        fields.put("createdAt", FieldValue.serverTimestamp());
        fields.put("updatedAt", FieldValue.serverTimestamp());
        if (online) fields.put("online", true);
        transaction.set(order, fields);
        for (StockChange stock : stockChanges) {
            writeStock(transaction, stock, order.getId(), actor, "DEDUCTION");
        }
    }

    public Task<Void> changeStatus(String id, String expected, String target, String actor,
                                   boolean courier) {
        return mutate(id, actor, courier, (transaction, order) -> {
            String status = text(order, "status");
            if (target.equals(status)) return Collections.emptyMap();
            require(status.equals(expected), "This order changed. Reopen it and try again.");
            String type = text(order, "type");
            boolean assigned = !text(order, "assignedTo").isEmpty();
            boolean paid = OrderState.PAID.equals(text(order, "paymentStatus"));
            boolean onlineDelivery = OrderState.DELIVERY.equals(type)
                    && Boolean.TRUE.equals(order.getBoolean("online"));
            require(!onlineDelivery || !OrderState.OUT.equals(status) || !OrderState.COMPLETED.equals(target),
                    "The customer must confirm receipt before you can finish this delivery.");
            require(OrderState.next(type, status, assigned, paid, courier, onlineDelivery).contains(target),
                    "This status change is no longer available.");
            if (OrderState.CANCELLED.equals(target)) {
                // Read all products before writing the restoration. The status check runs again on retry.
                List<StockChange> restore = new ArrayList<>();
                for (Map<String, Object> item : items(order)) {
                    DocumentSnapshot product = transaction.get(row("products", (String) item.get("productId")));
                    require(product.exists(), "A product record needed for stock restoration is missing.");
                    long before = number(product, "quantity");
                    long quantity = ((Number) item.get("quantity")).longValue();
                    restore.add(new StockChange(product.getReference(), before, before + quantity));
                }
                for (StockChange stock : restore) {
                    writeStock(transaction, stock, id, actor, "RESTORATION");
                }
            }
            return Collections.singletonMap("status", target);
        });
    }

    public Task<Void> confirmReceipt(String id, String customerUid) {
        return mutate(id, customerUid, false, (transaction, order) -> {
            require(Boolean.TRUE.equals(order.getBoolean("online"))
                            && customerUid.equals(text(order, "customerId"))
                            && OrderState.DELIVERY.equals(text(order, "type"))
                            && !text(order, "assignedTo").isEmpty(),
                    "This delivery is unavailable for receipt confirmation.");
            String status = text(order, "status");
            if (OrderState.RECEIVED.equals(status) || OrderState.COMPLETED.equals(status)) {
                return Collections.emptyMap();
            }
            require(OrderState.OUT.equals(status), "This order is no longer out for delivery.");
            return Collections.singletonMap("status", OrderState.RECEIVED);
        });
    }

    public Task<Void> markPaid(String id, String actor) {
        return mutate(id, actor, false, (transaction, order) -> {
            String payment = text(order, "paymentStatus");
            if (OrderState.PAID.equals(payment)) return Collections.emptyMap();
            require(OrderState.canPay(text(order, "status"), payment, false),
                    "Payment cannot be recorded for this order.");
            return Collections.singletonMap("paymentStatus", OrderState.PAID);
        });
    }

    public Task<Void> assign(String id, String expected, String assignee, String actor) {
        return mutate(id, actor, false, (transaction, order) -> {
            String current = text(order, "assignedTo");
            if (assignee.equals(current)) return Collections.emptyMap();
            require(current.equals(expected), "This assignment changed. Reopen the order and try again.");
            require(OrderState.canAssign(text(order, "type"), text(order, "status"), false),
                    "An order can only be assigned before dispatch.");
            Map<String, Object> updates = new HashMap<>();
            updates.put("assignedTo", assignee);
            if (OrderState.PENDING.equals(text(order, "status"))) {
                updates.put("status", OrderState.PROCESSING);
            }
            return updates;
        });
    }

    private Task<Void> mutate(String id, String actor, boolean courier, Mutation event) {
        return db.runTransaction(transaction -> {
            DocumentSnapshot order = transaction.get(row("orders", id));
            require(order.exists(), "This order is no longer available.");
            String previousAssignment = text(order, "assignedTo");
            require(!courier || actor.equals(previousAssignment), "This delivery is assigned to another account.");
            Map<String, Object> change = new HashMap<>(event.apply(transaction, order));
            if (change.isEmpty()) return null;

            String status = (String) change.getOrDefault("status", text(order, "status"));
            String payment = (String) change.getOrDefault("paymentStatus", text(order, "paymentStatus"));
            String assignment = (String) change.getOrDefault("assignedTo", previousAssignment);
            change.put("updatedAt", FieldValue.serverTimestamp());
            transaction.update(order.getReference(), change);

            if (!assignment.isEmpty()) {
                DocumentReference delivery = row("deliveries", id);
                Map<String, Object> mirror = new HashMap<>();
                mirror.put("assignedTo", assignment);
                mirror.put("status", status);
                mirror.put("paymentStatus", payment);
                if (Boolean.TRUE.equals(order.getBoolean("online"))) mirror.put("online", true);
                mirror.put("updatedAt", FieldValue.serverTimestamp());
                if (previousAssignment.isEmpty()) {
                    for (String key : new String[]{"customerName", "customerPhone", "customerAddress",
                            "items", "totalCents", "notes"}) {
                        mirror.put(key, order.get(key));
                    }
                    mirror.put("createdAt", FieldValue.serverTimestamp());
                    transaction.set(delivery, mirror);
                } else {
                    transaction.update(delivery, mirror);
                }
            }
            if (OrderState.isRecognizedSale(status, payment)
                    && !OrderState.isRecognizedSale(text(order, "status"), text(order, "paymentStatus"))) {
                // One immutable revenue record per order, even if concurrent events are retried.
                Map<String, Object> sale = new HashMap<>();
                sale.put("customerName", order.get("customerName"));
                sale.put("paymentMethod", order.get("paymentMethod"));
                sale.put("items", order.get("items"));
                sale.put("totalCents", order.get("totalCents"));
                sale.put("createdAt", FieldValue.serverTimestamp());
                transaction.set(row("transactions", id), sale);
            }
            return null;
        });
    }

    private void writeStock(Transaction transaction, StockChange stock, String orderId, String actor,
                            String reason) {
        String productId = stock.product.getId();
        String logId = orderId + "_" + productId + "_" + reason;
        Map<String, Object> update = new HashMap<>();
        update.put("quantity", stock.after);
        update.put("lastStockLogId", logId);
        update.put("updatedAt", FieldValue.serverTimestamp());
        transaction.update(stock.product, update);

        Map<String, Object> audit = new HashMap<>();
        audit.put("productId", productId);
        audit.put("orderId", orderId);
        audit.put("actorUid", actor);
        audit.put("reason", reason);
        audit.put("delta", stock.after - stock.before);
        audit.put("quantityBefore", stock.before);
        audit.put("quantityAfter", stock.after);
        audit.put("createdAt", FieldValue.serverTimestamp());
        transaction.set(row("inventory_logs", logId), audit);
    }

    private static void validate(OrderDraft draft) throws FirebaseFirestoreException {
        require(OrderState.TYPES.contains(draft.type), "Choose an order type.");
        require(OrderState.PAYMENTS.contains(draft.paymentMethod), "Choose a payment method.");
        require(!draft.customerId.isEmpty() || OrderState.WALK_IN.equals(draft.type),
                "Choose a customer for pickup or delivery.");
        require(draft.notes.length() <= OrderState.MAX_NOTES, "Use at most 1,000 characters for notes.");
        require(!draft.lines.isEmpty() && draft.lines.size() <= OrderState.MAX_LINES,
                "Choose one to three products.");
        Set<String> ids = new HashSet<>();
        for (OrderDraft.Line line : draft.lines) {
            require(!line.productId.isEmpty() && ids.add(line.productId),
                    "Select each product only once.");
            require(line.quantity > 0 && line.quantity <= OrderState.MAX_QUANTITY,
                    "Enter a valid product quantity.");
        }
    }

    private DocumentReference row(String collection, String id) {
        return db.collection(collection).document(id);
    }

    public static String text(DocumentSnapshot doc, String key) {
        String value = doc.getString(key);
        return value == null ? "" : value;
    }

    public static long number(DocumentSnapshot doc, String key) {
        Long value = doc.getLong(key);
        return value == null ? 0 : value;
    }

    @SuppressWarnings("unchecked")
    public static List<Map<String, Object>> items(DocumentSnapshot snapshot) {
        Object value = snapshot.get("items");
        return value instanceof List ? (List<Map<String, Object>>) value : Collections.emptyList();
    }

    private static void require(boolean condition, String message) throws FirebaseFirestoreException {
        if (!condition) {
            throw new FirebaseFirestoreException(message, FirebaseFirestoreException.Code.FAILED_PRECONDITION);
        }
    }

    private interface Mutation {
        Map<String, Object> apply(Transaction transaction, DocumentSnapshot order)
                throws FirebaseFirestoreException;
    }

    private static final class StockChange {
        private final DocumentReference product;
        private final long before;
        private final long after;

        private StockChange(DocumentReference product, long before, long after) {
            this.product = product;
            this.before = before;
            this.after = after;
        }
    }
}
