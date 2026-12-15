package com.example.waterrefillingstationsystem.fragments;

import android.os.Bundle;
import android.text.TextUtils;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;
import androidx.fragment.app.Fragment;

import com.example.waterrefillingstationsystem.R;
import com.example.waterrefillingstationsystem.activities.MainActivity;
import com.example.waterrefillingstationsystem.databinding.FragmentDashboardBinding;
import com.example.waterrefillingstationsystem.databinding.ItemAdminOnlineRequestBinding;
import com.example.waterrefillingstationsystem.databinding.ItemDashboardLineBinding;
import com.example.waterrefillingstationsystem.databinding.ItemDashboardMetricBinding;
import com.example.waterrefillingstationsystem.models.DateWindow;
import com.example.waterrefillingstationsystem.models.OrderState;
import com.example.waterrefillingstationsystem.models.Sale;
import com.example.waterrefillingstationsystem.models.SalesSummary;
import com.example.waterrefillingstationsystem.models.UserProfile;
import com.example.waterrefillingstationsystem.repositories.AnalyticsRepository;
import com.example.waterrefillingstationsystem.repositories.CustomerOrderRepository;
import com.example.waterrefillingstationsystem.repositories.OrderRepository;
import com.example.waterrefillingstationsystem.utils.DashboardMotion;
import com.example.waterrefillingstationsystem.utils.Display;
import com.example.waterrefillingstationsystem.utils.WorkflowUi;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.snackbar.Snackbar;
import com.google.firebase.Timestamp;
import com.google.firebase.firestore.DocumentSnapshot;
import com.google.firebase.firestore.FirebaseFirestore;
import com.google.firebase.firestore.ListenerRegistration;
import com.google.firebase.firestore.MetadataChanges;
import com.google.firebase.firestore.Query;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

public final class DashboardFragment extends Fragment {
    private static final String NO_VALUE = "—";
    private final List<ListenerRegistration> listeners = new ArrayList<>();
    private final Map<String, List<DocumentSnapshot>> data = new HashMap<>();
    private final Map<String, TextView> metricValues = new HashMap<>();
    private final Set<String> pending = new HashSet<>();
    private final Set<String> unavailable = new HashSet<>();
    private FragmentDashboardBinding binding;
    private AnalyticsRepository repository;
    private OrderRepository stationOrders;
    private CustomerOrderRepository customerRequests;
    private MainActivity home;
    private DateWindow today;
    private String role;
    private boolean admin;
    private int generation;
    private AlertDialog activeDialog;
    private final Runnable dayRollover = this::subscribe;

    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
                             @Nullable Bundle savedState) {
        binding = FragmentDashboardBinding.inflate(inflater, container, false);
        home = (MainActivity) requireActivity();
        role = home.role();
        admin = UserProfile.ADMIN.equals(role);
        repository = new AnalyticsRepository();
        stationOrders = new OrderRepository(FirebaseFirestore.getInstance());
        customerRequests = new CustomerOrderRepository();
        binding.greeting.setText(getString(R.string.dashboard_greeting, home.profileName()));
        configureActions();
        binding.retryDashboard.setOnClickListener(view -> subscribe());
        binding.btnViewAllOnline.setOnClickListener(view -> home.navigate(R.id.nav_online_requests));
        return binding.getRoot();
    }

    @Override public void onViewCreated(@NonNull View view, @Nullable Bundle savedState) {
        super.onViewCreated(view, savedState);
        if (admin) {
            DashboardMotion.reveal(binding.dashboardHero, 12, 0);
            DashboardMotion.reveal(binding.dashboardActionsHeading, 8, 45);
            DashboardMotion.reveal(binding.dashboardActions, 8, 45);
        }
    }

    @Override public void onStart() {
        super.onStart();
        subscribe();
    }

    @Override public void onStop() {
        stopListeners();
        if (activeDialog != null) {
            activeDialog.dismiss();
            activeDialog = null;
        }
        super.onStop();
    }

    @Override public void onDestroyView() {
        metricValues.clear();
        binding = null;
        super.onDestroyView();
    }

    private void configureActions() {
        if (UserProfile.DELIVERY.equals(role)) {
            binding.quickPrimary.setText(R.string.nav_deliveries);
            binding.quickPrimary.setIconResource(R.drawable.wr_ic_delivery);
            binding.quickPrimary.setOnClickListener(view -> home.navigate(R.id.nav_deliveries));
            binding.quickSecondary.setVisibility(View.GONE);
            binding.stockSection.setVisibility(View.GONE);
            binding.recentHeading.setText(R.string.recent_deliveries);
        } else {
            binding.quickPrimary.setText(R.string.workflow_new_order);
            binding.quickPrimary.setIconResource(R.drawable.ic_workflow_add);
            binding.quickPrimary.setOnClickListener(view -> home.openNewOrder());
            if (admin) {
                binding.quickSecondary.setText(R.string.nav_reports);
                binding.quickSecondary.setIconResource(R.drawable.wr_ic_reports);
                binding.quickSecondary.setOnClickListener(view -> home.navigate(R.id.nav_reports));
            } else {
                binding.quickSecondary.setText(R.string.nav_customers);
                binding.quickSecondary.setIconResource(R.drawable.wr_ic_people);
                binding.quickSecondary.setOnClickListener(view -> home.navigate(R.id.nav_customers));
                binding.recentHeading.setText(R.string.recent_orders);
            }
        }
    }

    private void subscribe() {
        stopListeners();
        data.clear();
        unavailable.clear();
        pending.clear();
        today = DateWindow.day(System.currentTimeMillis());
        binding.dashboardDate.setText(today.label());
        binding.getRoot().postDelayed(dayRollover, Math.max(1L, today.end - System.currentTimeMillis()));

        if (UserProfile.DELIVERY.equals(role)) {
            watch("deliveries", repository.assignedDeliveries(home.uid()));
        } else {
            watch("customers", repository.customers());
            watch("today", repository.todayOrders(today));
            watch("pending", repository.pendingOrders());
            watch("onlineRequests", customerRequests.pendingRequests());
            watch("completed", repository.completedOrders());
            watch("deliveries", repository.activeDeliveries());
            watch("products", repository.products());
            if (admin) {
                watch("sales", repository.sales(today));
                watch("recent", repository.recentSales());
            }
        }
        render();
    }

    private void watch(String key, Query query) {
        pending.add(key);
        int request = generation;
        listeners.add(query.addSnapshotListener(MetadataChanges.INCLUDE, (snapshot, error) -> {
            if (binding == null || request != generation) return;
            pending.remove(key);
            if (error != null || snapshot == null || snapshot.getMetadata().isFromCache()) {
                data.remove(key);
                unavailable.add(key);
            } else {
                data.put(key, snapshot.getDocuments());
                unavailable.remove(key);
            }
            render();
        }));
    }

    private void stopListeners() {
        generation++;
        if (binding != null) binding.getRoot().removeCallbacks(dayRollover);
        for (ListenerRegistration listener : listeners) listener.remove();
        listeners.clear();
    }

    private void render() {
        if (binding == null) return;
        binding.dashboardProgress.setVisibility(pending.isEmpty() ? View.GONE : View.VISIBLE);
        binding.dashboardMessage.setVisibility(unavailable.isEmpty() ? View.GONE : View.VISIBLE);
        binding.retryDashboard.setVisibility(unavailable.isEmpty() ? View.GONE : View.VISIBLE);
        if (UserProfile.DELIVERY.equals(role)) {
            renderDeliveryMetrics();
            return;
        }

        List<DocumentSnapshot> todayOrders = data.get("today");
        List<DocumentSnapshot> products = data.get("products");
        List<DocumentSnapshot> onlineRequests = data.get("onlineRequests");
        List<DocumentSnapshot> lowStock = new ArrayList<>();
        if (products != null) {
            for (DocumentSnapshot product : products) {
                long quantity = number(product, "quantity");
                if (quantity <= number(product, "lowStockThreshold")) lowStock.add(product);
            }
            lowStock.sort((first, second) -> Long.compare(number(first, "quantity"), number(second, "quantity")));
        }

        addMetrics("Total customers", count(data.get("customers")), "Today’s orders", count(todayOrders));
        addMetrics("Pending orders", count(data.get("pending")),
                "Online requests", count(onlineRequests));
        addMetrics("Active deliveries", count(data.get("deliveries")), "Low-stock products",
                products == null ? NO_VALUE : Integer.toString(lowStock.size()));
        if (admin) {
            List<DocumentSnapshot> sales = data.get("sales");
            SalesSummary summary = sales == null ? null : SalesSummary.calculate(sales(sales));
            addMetrics("Today’s sales", summary == null ? NO_VALUE : Display.money(summary.revenueCents),
                    "Today’s paid sales", summary == null ? NO_VALUE : Integer.toString(summary.count));
        }
        renderOnlineRequests(onlineRequests);
        renderStock(lowStock, products != null);
        renderRecent();
    }

    private void renderOnlineRequests(List<DocumentSnapshot> requests) {
        boolean wasVisible = binding.onlineRequestsSection.getVisibility() == View.VISIBLE;
        binding.onlineRequestsList.removeAllViews();
        if (requests == null || requests.isEmpty()) {
            binding.onlineRequestsSection.setVisibility(View.GONE);
            if (admin && wasVisible) DashboardMotion.reset(binding.onlineRequestsSection);
            return;
        }
        binding.onlineRequestsSection.setVisibility(View.VISIBLE);
        List<DocumentSnapshot> newestFirst = new ArrayList<>(requests);
        newestFirst.sort(java.util.Comparator.comparing(
                (DocumentSnapshot request) -> request.getDate("createdAt"),
                java.util.Comparator.nullsLast(java.util.Comparator.reverseOrder())));
        for (DocumentSnapshot request : newestFirst) {
            ItemAdminOnlineRequestBinding card = ItemAdminOnlineRequestBinding.inflate(
                    getLayoutInflater(), binding.onlineRequestsList, false);
            String name = text(request, "customerName");
            String phone = text(request, "customerPhone");
            String address = text(request, "customerAddress");
            String type = text(request, "type");
            long total = number(request, "totalCents");

            card.customerName.setText(name.isEmpty() ? "Customer Request" : name);
            card.customerPhone.setText(phone);
            card.requestTotal.setText(WorkflowUi.money(total));
            card.requestIcon.setImageResource(OrderState.DELIVERY.equals(type)
                    ? R.drawable.wr_ic_delivery : R.drawable.wr_ic_orders);

            StringBuilder itemsSummary = new StringBuilder();
            List<Map<String, Object>> items = OrderRepository.items(request);
            for (int i = 0; i < items.size(); i++) {
                Map<String, Object> item = items.get(i);
                if (i > 0) itemsSummary.append(", ");
                itemsSummary.append(item.get("quantity")).append("× ").append(item.get("productName"));
            }
            card.requestItemsSummary.setText(itemsSummary.toString());

            if (!address.isEmpty()) {
                card.requestAddress.setText(String.format("📍 %s", address));
                card.requestAddress.setVisibility(View.VISIBLE);
            } else {
                card.requestAddress.setVisibility(View.GONE);
            }

            card.btnAccept.setOnClickListener(v -> acceptRequest(request));
            card.btnDecline.setOnClickListener(v -> declineRequest(request));
            card.getRoot().setOnClickListener(v -> showRequestDetailsDialog(request));
            binding.onlineRequestsList.addView(card.getRoot());
        }
        if (admin && !wasVisible) DashboardMotion.reveal(binding.onlineRequestsSection, 10, 0);
    }

    private void acceptRequest(DocumentSnapshot request) {
        String uid = home.uid();
        if (uid.isEmpty()) return;
        binding.dashboardProgress.setVisibility(View.VISIBLE);
        stationOrders.confirmCustomerRequest(request.getId(), uid).addOnCompleteListener(task -> {
            if (binding == null) return;
            binding.dashboardProgress.setVisibility(View.GONE);
            if (task.isSuccessful()) {
                Snackbar.make(binding.getRoot(), R.string.customer_accept_success, Snackbar.LENGTH_LONG).show();
            } else {
                Snackbar.make(binding.getRoot(), WorkflowUi.error(task.getException()), Snackbar.LENGTH_LONG).show();
            }
        });
    }

    private void declineRequest(DocumentSnapshot request) {
        binding.dashboardProgress.setVisibility(View.VISIBLE);
        customerRequests.decline(request.getReference()).addOnCompleteListener(task -> {
            if (binding == null) return;
            binding.dashboardProgress.setVisibility(View.GONE);
            if (task.isSuccessful()) {
                Snackbar.make(binding.getRoot(), R.string.customer_decline_success, Snackbar.LENGTH_LONG).show();
            } else {
                Snackbar.make(binding.getRoot(), WorkflowUi.error(task.getException()), Snackbar.LENGTH_LONG).show();
            }
        });
    }

    private void showRequestDetailsDialog(DocumentSnapshot request) {
        String type = text(request, "type");
        String paymentMethod = text(request, "paymentMethod");
        long totalCents = number(request, "totalCents");
        String name = text(request, "customerName");
        String phone = text(request, "customerPhone");
        String address = text(request, "customerAddress");

        StringBuilder details = new StringBuilder();
        details.append("Customer: ").append(name).append("\n");
        if (!phone.isEmpty()) details.append("Phone: ").append(phone).append("\n");
        details.append("Type: ").append(WorkflowUi.label(type)).append("\n");
        details.append("Payment: ").append(WorkflowUi.label(paymentMethod)).append("\n");
        if (!address.isEmpty()) details.append("Address: ").append(address).append("\n");
        details.append("\nItems:\n");
        for (Map<String, Object> item : OrderRepository.items(request)) {
            Number qtyNum = (Number) item.get("quantity");
            Number priceNum = (Number) item.get("unitPriceCents");
            long qty = qtyNum == null ? 0 : qtyNum.longValue();
            long price = priceNum == null ? 0 : priceNum.longValue();
            details.append("• ").append(qty).append(" × ").append(item.get("productName"))
                    .append(" (").append(WorkflowUi.money(qty * price)).append(")\n");
        }
        details.append("\nTotal: ").append(WorkflowUi.money(totalCents));

        MaterialAlertDialogBuilder builder = new MaterialAlertDialogBuilder(requireContext())
                .setTitle("Incoming Customer Order")
                .setMessage(details.toString())
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(R.string.customer_accept_order, (d, w) -> acceptRequest(request))
                .setNeutralButton(R.string.customer_decline_order, (d, w) -> declineRequest(request));

        if (activeDialog != null) activeDialog.dismiss();
        activeDialog = builder.show();
    }

    private void renderDeliveryMetrics() {
        List<DocumentSnapshot> deliveries = data.get("deliveries");
        String active = NO_VALUE;
        if (deliveries != null) {
            int activeCount = 0;
            for (DocumentSnapshot delivery : deliveries) {
                String status = delivery.getString("status");
                if (!"COMPLETED".equals(status) && !"CANCELLED".equals(status)) activeCount++;
            }
            active = Integer.toString(activeCount);
            deliveries = new ArrayList<>(deliveries);
            deliveries.sort((first, second) -> Long.compare(millis(second, "updatedAt"), millis(first, "updatedAt")));
        }
        addMetrics("Active deliveries", active, "Completed deliveries", matchingStatus(deliveries, "COMPLETED"));
        addMetrics("Assigned deliveries", count(deliveries), "Cancelled deliveries", matchingStatus(deliveries, "CANCELLED"));
        binding.recentList.removeAllViews();
        if (deliveries == null) {
            addLine(binding.recentList, "Waiting for delivery data", "", "");
            return;
        }
        for (DocumentSnapshot delivery : deliveries.subList(0, Math.min(5, deliveries.size()))) {
            addLine(binding.recentList, delivery.getString("customerName"), date(delivery, "updatedAt"),
                     WorkflowUi.label(OrderRepository.text(delivery, "status")));
        }
        if (deliveries.isEmpty()) addLine(binding.recentList, "No assigned deliveries", "", "");
    }

    private void renderStock(List<DocumentSnapshot> lowStock, boolean loaded) {
        binding.stockList.removeAllViews();
        if (!loaded) {
            addLine(binding.stockList, "Waiting for inventory data", "", "");
        } else if (lowStock.isEmpty()) {
            addLine(binding.stockList, "All active products have sufficient stock", "", "");
        } else {
            for (DocumentSnapshot product : lowStock.subList(0, Math.min(5, lowStock.size()))) {
                addLine(binding.stockList, product.getString("name"),
                        "Alert threshold " + number(product, "lowStockThreshold"),
                        number(product, "quantity") + " left");
            }
            if (lowStock.size() > 5) {
                addLine(binding.stockList, "Open Inventory to see all " + lowStock.size() + " alerts", "", "");
            }
        }
    }

    private void renderRecent() {
        binding.recentList.removeAllViews();
        if (admin) {
            List<DocumentSnapshot> recent = data.get("recent");
            if (recent == null) {
                addLine(binding.recentList, "Waiting for transaction data", "", "");
                return;
            }
            List<Sale> sales = sales(recent);
            for (Sale sale : sales) {
                addLine(binding.recentList, sale.customer, DateWindow.dateTime(sale.recordedAt),
                        Display.money(sale.totalCents));
            }
            if (sales.isEmpty()) addLine(binding.recentList, "No paid transactions yet", "", "");
        } else {
            List<DocumentSnapshot> orders = data.get("today");
            if (orders == null) {
                addLine(binding.recentList, "Waiting for order data", "", "");
                return;
            }
            for (DocumentSnapshot order : orders.subList(0, Math.min(5, orders.size()))) {
                addLine(binding.recentList, order.getString("customerName"), date(order, "createdAt"),
                        Display.label(order.getString("status")));
            }
            if (orders.isEmpty()) addLine(binding.recentList, "No orders today", "", "");
        }
    }

    private void addMetrics(String firstLabel, String firstValue, String secondLabel, String secondValue) {
        if (metricValues.containsKey(firstLabel)) {
            updateMetric(firstLabel, firstValue);
            updateMetric(secondLabel, secondValue);
            return;
        }

        LinearLayout row = new LinearLayout(requireContext());
        row.setOrientation(LinearLayout.HORIZONTAL);
        int rowIndex = binding.metrics.getChildCount();
        binding.metrics.addView(row, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        addMetric(row, firstLabel, firstValue, true);
        addMetric(row, secondLabel, secondValue, false);
        if (admin) DashboardMotion.reveal(row, 10, 80 + rowIndex * 35L);
    }

    private void addMetric(LinearLayout row, String label, String value, boolean first) {
        ItemDashboardMetricBinding metric = ItemDashboardMetricBinding.inflate(getLayoutInflater(), row, false);
        metric.metricLabel.setText(label);
        metric.metricValue.setText(value);
        metricValues.put(label, metric.metricValue);
        int spacing = Math.round(8 * getResources().getDisplayMetrics().density);
        LinearLayout.LayoutParams layout = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        layout.bottomMargin = spacing;
        if (first) layout.setMarginEnd(spacing);
        row.addView(metric.getRoot(), layout);
    }

    private void updateMetric(String label, String value) {
        TextView metric = metricValues.get(label);
        if (TextUtils.equals(metric.getText(), value)) return;
        metric.setText(value);
        if (admin) {
            if (NO_VALUE.equals(value)) DashboardMotion.reset(metric);
            else DashboardMotion.reveal(metric, 4, 0);
        }
    }

    private void addLine(LinearLayout target, String name, String subtitle, String value) {
        ItemDashboardLineBinding line = ItemDashboardLineBinding.inflate(getLayoutInflater(), target, true);
        line.lineTitle.setText(name);
        line.lineSubtitle.setText(subtitle);
        line.lineSubtitle.setVisibility(subtitle.isEmpty() ? View.GONE : View.VISIBLE);
        line.lineValue.setText(value);
        line.lineValue.setVisibility(value.isEmpty() ? View.GONE : View.VISIBLE);
    }

    private static List<Sale> sales(List<DocumentSnapshot> documents) {
        List<Sale> result = new ArrayList<>();
        for (DocumentSnapshot document : documents) {
            Sale sale = Sale.from(document);
            if (sale != null) result.add(sale);
        }
        return result;
    }

    private static String count(List<DocumentSnapshot> snapshots) {
        return snapshots == null ? NO_VALUE : Integer.toString(snapshots.size());
    }

    private static String matchingStatus(List<DocumentSnapshot> snapshots, String status) {
        if (snapshots == null) return NO_VALUE;
        int count = 0;
        for (DocumentSnapshot snapshot : snapshots) if (status.equals(snapshot.getString("status"))) count++;
        return Integer.toString(count);
    }

    private static String text(DocumentSnapshot snapshot, String field) {
        return OrderRepository.text(snapshot, field);
    }

    private static long number(DocumentSnapshot snapshot, String field) {
        return OrderRepository.number(snapshot, field);
    }

    private static long millis(DocumentSnapshot snapshot, String field) {
        Timestamp time = snapshot.getTimestamp(field);
        return time == null ? 0 : time.toDate().getTime();
    }

    private static String date(DocumentSnapshot snapshot, String field) {
        long time = millis(snapshot, field);
        return time == 0 ? "" : DateWindow.dateTime(time);
    }
}
