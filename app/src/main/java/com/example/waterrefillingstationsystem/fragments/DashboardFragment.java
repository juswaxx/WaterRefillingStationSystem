package com.example.waterrefillingstationsystem.fragments;

import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;

import com.example.waterrefillingstationsystem.R;
import com.example.waterrefillingstationsystem.activities.MainActivity;
import com.example.waterrefillingstationsystem.databinding.FragmentDashboardBinding;
import com.example.waterrefillingstationsystem.databinding.ItemDashboardLineBinding;
import com.example.waterrefillingstationsystem.databinding.ItemDashboardMetricBinding;
import com.example.waterrefillingstationsystem.models.DateWindow;
import com.example.waterrefillingstationsystem.models.Sale;
import com.example.waterrefillingstationsystem.models.SalesSummary;
import com.example.waterrefillingstationsystem.models.UserProfile;
import com.example.waterrefillingstationsystem.repositories.AnalyticsRepository;
import com.example.waterrefillingstationsystem.utils.Display;
import com.google.firebase.Timestamp;
import com.google.firebase.firestore.DocumentSnapshot;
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
    private final List<ListenerRegistration> listeners = new ArrayList<>();
    private final Map<String, List<DocumentSnapshot>> data = new HashMap<>();
    private final Set<String> pending = new HashSet<>();
    private final Set<String> unavailable = new HashSet<>();
    private FragmentDashboardBinding binding;
    private AnalyticsRepository repository;
    private MainActivity home;
    private DateWindow today;
    private String role;
    private int generation;
    private final Runnable dayRollover = this::subscribe;

    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
                             @Nullable Bundle savedState) {
        binding = FragmentDashboardBinding.inflate(inflater, container, false);
        home = (MainActivity) requireActivity();
        role = home.role();
        repository = new AnalyticsRepository();
        binding.greeting.setText(getString(R.string.dashboard_greeting, home.profileName()));
        configureActions();
        binding.retryDashboard.setOnClickListener(view -> subscribe());
        return binding.getRoot();
    }

    @Override public void onStart() {
        super.onStart();
        subscribe();
    }

    @Override public void onStop() {
        stopListeners();
        super.onStop();
    }

    @Override public void onDestroyView() {
        binding = null;
        super.onDestroyView();
    }

    private void configureActions() {
        if (UserProfile.DELIVERY.equals(role)) {
            binding.quickPrimary.setText(R.string.nav_deliveries);
            binding.quickPrimary.setOnClickListener(view -> home.navigate(R.id.nav_deliveries));
            binding.quickSecondary.setVisibility(View.GONE);
            binding.stockSection.setVisibility(View.GONE);
            binding.recentHeading.setText(R.string.recent_deliveries);
        } else {
            binding.quickPrimary.setText("New order");
            binding.quickPrimary.setOnClickListener(view -> home.openNewOrder());
            if (UserProfile.ADMIN.equals(role)) {
                binding.quickSecondary.setText(R.string.nav_reports);
                binding.quickSecondary.setOnClickListener(view -> home.navigate(R.id.nav_reports));
            } else {
                binding.quickSecondary.setText(R.string.nav_customers);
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
            watch("completed", repository.completedOrders());
            watch("deliveries", repository.activeDeliveries());
            watch("products", repository.products());
            if (UserProfile.ADMIN.equals(role)) {
                watch("sales", repository.sales(today));
                watch("recent", repository.recentSales());
            }
        }
        render();
    }

    private void watch(String key, Query query) {
        pending.add(key);
        int request = generation;
        // Each server snapshot replaces the corresponding dataset and refreshes the dashboard.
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
        binding.dashboardProgress.setVisibility(pending.isEmpty() ? View.GONE : View.VISIBLE);
        binding.dashboardMessage.setVisibility(unavailable.isEmpty() ? View.GONE : View.VISIBLE);
        binding.retryDashboard.setVisibility(unavailable.isEmpty() ? View.GONE : View.VISIBLE);
        binding.metrics.removeAllViews();

        if (UserProfile.DELIVERY.equals(role)) {
            renderDeliveryMetrics();
            return;
        }

        List<DocumentSnapshot> todayOrders = data.get("today");
        List<DocumentSnapshot> products = data.get("products");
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
                "Completed orders", count(data.get("completed")));
        addMetrics("Active deliveries", count(data.get("deliveries")), "Low-stock products",
                products == null ? "—" : Integer.toString(lowStock.size()));
        if (UserProfile.ADMIN.equals(role)) {
            List<DocumentSnapshot> sales = data.get("sales");
            SalesSummary summary = sales == null ? null : SalesSummary.calculate(sales(sales));
            addMetrics("Today’s sales", summary == null ? "—" : Display.money(summary.revenueCents),
                    "Today’s paid sales", summary == null ? "—" : Integer.toString(summary.count));
        }
        renderStock(lowStock, products != null);
        renderRecent();
    }

    private void renderDeliveryMetrics() {
        List<DocumentSnapshot> deliveries = data.get("deliveries");
        String active = "—";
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
                    Display.label(delivery.getString("status")));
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
        if (UserProfile.ADMIN.equals(role)) {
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
        LinearLayout row = new LinearLayout(requireContext());
        row.setOrientation(LinearLayout.HORIZONTAL);
        binding.metrics.addView(row, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        addMetric(row, firstLabel, firstValue, true);
        addMetric(row, secondLabel, secondValue, false);
    }

    private void addMetric(LinearLayout row, String label, String value, boolean first) {
        ItemDashboardMetricBinding metric = ItemDashboardMetricBinding.inflate(getLayoutInflater(), row, false);
        metric.metricLabel.setText(label);
        metric.metricValue.setText(value);
        int spacing = Math.round(8 * getResources().getDisplayMetrics().density);
        LinearLayout.LayoutParams layout = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        layout.bottomMargin = spacing;
        if (first) layout.setMarginEnd(spacing);
        row.addView(metric.getRoot(), layout);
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
        return snapshots == null ? "—" : Integer.toString(snapshots.size());
    }

    private static String matchingStatus(List<DocumentSnapshot> snapshots, String status) {
        if (snapshots == null) return "—";
        int count = 0;
        for (DocumentSnapshot snapshot : snapshots) if (status.equals(snapshot.getString("status"))) count++;
        return Integer.toString(count);
    }

    private static long number(DocumentSnapshot snapshot, String field) {
        Long number = snapshot.getLong(field);
        return number == null ? 0 : number;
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
