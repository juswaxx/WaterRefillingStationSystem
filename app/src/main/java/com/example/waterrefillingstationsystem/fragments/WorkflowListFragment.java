package com.example.waterrefillingstationsystem.fragments;

import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AdapterView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;
import androidx.fragment.app.Fragment;
import androidx.recyclerview.widget.LinearLayoutManager;

import com.example.waterrefillingstationsystem.R;
import com.example.waterrefillingstationsystem.activities.MainActivity;
import com.example.waterrefillingstationsystem.adapters.WorkflowRecordAdapter;
import com.example.waterrefillingstationsystem.databinding.FragmentWorkflowListBinding;
import com.example.waterrefillingstationsystem.models.OrderState;
import com.example.waterrefillingstationsystem.models.UserProfile;
import com.example.waterrefillingstationsystem.repositories.OrderRepository;
import com.example.waterrefillingstationsystem.utils.WorkflowUi;
import com.google.android.gms.tasks.Task;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.snackbar.Snackbar;
import com.google.firebase.firestore.DocumentSnapshot;
import com.google.firebase.firestore.FirebaseFirestore;
import com.google.firebase.firestore.ListenerRegistration;
import com.google.firebase.firestore.MetadataChanges;
import com.google.firebase.firestore.Query;
import com.google.firebase.firestore.Source;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;

abstract class WorkflowListFragment extends Fragment {
    private FragmentWorkflowListBinding binding;
    private WorkflowRecordAdapter adapter;
    private OrderRepository repository;
    private ListenerRegistration updates;
    private List<DocumentSnapshot> rows = Collections.emptyList();
    private final List<String> statuses = new ArrayList<>();
    private AlertDialog dialog;
    private String dialogRecord;
    private boolean busy;
    private boolean loading;
    private int subscription;
    private String problem;

    protected abstract boolean deliveryScreen();

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
                             @Nullable Bundle savedState) {
        binding = FragmentWorkflowListBinding.inflate(inflater, container, false);
        return binding.getRoot();
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedState) {
        super.onViewCreated(view, savedState);
        repository = new OrderRepository(FirebaseFirestore.getInstance());
        boolean deliveries = deliveryScreen();
        binding.screenSubtitle.setText(deliveries
                ? (courier() ? "Your assignments and delivery history" : "Assignments and delivery progress")
                : "Create orders, track fulfillment, and record payments");
        binding.createOrder.setVisibility(deliveries ? View.GONE : View.VISIBLE);
        binding.createOrder.setOnClickListener(button -> openEditor());
        binding.onlineRequests.setVisibility(deliveries ? View.GONE : View.VISIBLE);
        binding.onlineRequests.setOnClickListener(button -> host().navigate(R.id.nav_online_requests));
        getParentFragmentManager().setFragmentResultListener("stationSessionLocked",
                getViewLifecycleOwner(), (requestKey, result) -> onSessionChanged(false));
        getParentFragmentManager().setFragmentResultListener("stationSessionReady",
                getViewLifecycleOwner(), (requestKey, result) -> {
                    if (host().isSessionReady()) onSessionChanged(true);
                });
        getChildFragmentManager().setFragmentResultListener(OrderEditorDialog.ORDER_CREATED,
                getViewLifecycleOwner(), (requestKey, result) -> notifyUser("Order created."));
        Bundle arguments = getArguments();
        if (!deliveries && savedState == null && arguments != null
                && arguments.getBoolean("openCreate")) {
            view.post(() -> {
                if (binding != null && isResumed()) openEditor();
            });
        }
        adapter = new WorkflowRecordAdapter(deliveries, this::openRecord,
                deliveries && courier() ? this::handleQuickDeliveryAction : null);
        binding.records.setLayoutManager(new LinearLayoutManager(requireContext()));
        binding.records.setAdapter(adapter);

        statuses.clear();
        statuses.add("");
        statuses.addAll(OrderState.STATUSES);
        if (deliveries) statuses.remove(OrderState.READY);
        List<String> labels = new ArrayList<>();
        labels.add("All statuses");
        for (int i = 1; i < statuses.size(); i++) labels.add(OrderState.label(statuses.get(i)));
        binding.statusFilter.setAdapter(WorkflowUi.choices(requireContext(), labels));
        binding.statusFilter.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override
            public void onItemSelected(AdapterView<?> parent, View row, int position, long id) {
                render();
            }

            @Override
            public void onNothingSelected(AdapterView<?> parent) {
                render();
            }
        });
        binding.search.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {}

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
                render();
            }

            @Override
            public void afterTextChanged(Editable value) {}
        });
    }

    @Override
    public void onStart() {
        super.onStart();
        // Visible screen owns the snapshot subscription. Courier records require current server authorization.
        int activeSubscription = ++subscription;
        loading = true;
        problem = null;
        render();
        Query query = deliveryScreen() ? repository.deliveries(host().uid(), courier()) : repository.orders();
        updates = query.addSnapshotListener(MetadataChanges.INCLUDE, (snapshot, error) -> {
            if (binding == null || activeSubscription != subscription) return;
            loading = false;
            problem = error == null ? null : WorkflowUi.error(error);
            if (snapshot != null && deliveryScreen() && courier() && snapshot.getMetadata().isFromCache()) {
                problem = "Connect to the internet to verify your assigned deliveries.";
            }
            rows = problem == null && snapshot != null ? snapshot.getDocuments() : Collections.emptyList();
            if (dialogRecord != null && rows.stream().noneMatch(row -> row.getId().equals(dialogRecord))) {
                closeDialog();
            }
            render();
        });
    }

    @Override
    public void onStop() {
        subscription++;
        if (updates != null) {
            updates.remove();
            updates = null;
        }
        closeDialog();
        if (deliveryScreen() && courier()) {
            rows = Collections.emptyList();
            render();
        }
        super.onStop();
    }

    @Override
    public void onDestroyView() {
        binding.records.setAdapter(null);
        binding = null;
        adapter = null;
        busy = false;
        rows = Collections.emptyList();
        super.onDestroyView();
    }

    private void onSessionChanged(boolean ready) {
        if (!ready) closeDialog();
        Fragment editor = getChildFragmentManager().findFragmentByTag("newOrder");
        if (editor instanceof OrderEditorDialog) {
            ((OrderEditorDialog) editor).onSessionChanged(ready);
        }
    }

    private void openEditor() {
        if (host().isSessionReady() && !getChildFragmentManager().isStateSaved()
                && getChildFragmentManager().findFragmentByTag("newOrder") == null) {
            OrderEditorDialog.newInstance(repository.newOrderId())
                    .showNow(getChildFragmentManager(), "newOrder");
        }
    }

    private void render() {
        if (binding == null || adapter == null) return;
        int selected = binding.statusFilter.getSelectedItemPosition();
        String status = selected < 0 || selected >= statuses.size() ? "" : statuses.get(selected);
        String search = String.valueOf(binding.search.getText()).trim().toLowerCase(Locale.ROOT);
        List<DocumentSnapshot> visible = new ArrayList<>();
        for (DocumentSnapshot row : rows) {
            if (!status.isEmpty() && !status.equals(OrderRepository.text(row, "status"))) continue;
            String match = row.getId() + " " + OrderRepository.text(row, "customerName")
                    + " " + OrderRepository.text(row, "customerPhone")
                    + " " + OrderRepository.text(row, "customerAddress");
            if (match.toLowerCase(Locale.ROOT).contains(search)) visible.add(row);
        }
        adapter.submitList(visible);
        binding.records.setVisibility(visible.isEmpty() ? View.INVISIBLE : View.VISIBLE);
        binding.progress.setVisibility(loading || busy ? View.VISIBLE : View.GONE);
        binding.emptyState.setVisibility(visible.isEmpty() && !loading && !busy ? View.VISIBLE : View.GONE);
        if (problem != null) {
            binding.emptyState.setText(problem);
        } else if (!search.isEmpty() || !status.isEmpty()) {
            binding.emptyState.setText("No records match your filters.");
        } else {
            binding.emptyState.setText(deliveryScreen() ? "No deliveries to show." : "No orders yet.");
        }
    }

    private void openRecord(DocumentSnapshot doc) {
        if (!host().isSessionReady() || busy
                || rows.stream().noneMatch(row -> row.getId().equals(doc.getId()))) return;
        MaterialAlertDialogBuilder builder = new MaterialAlertDialogBuilder(requireContext())
                .setTitle(OrderRepository.text(doc, "customerName"))
                .setMessage(details(doc))
                .setNegativeButton("Close", null);

        List<RecordAction> actions = actions(doc);
        if (actions.size() == 1) {
            builder.setPositiveButton(actions.get(0).label, (clicked, which) -> actions.get(0).run.run());
        } else if (actions.size() > 1) {
            builder.setPositiveButton("Actions", (clicked, which) -> showActions(doc, actions));
        }
        showDialog(doc.getId(), builder);
    }

    private String details(DocumentSnapshot doc) {
        String status = WorkflowUi.label(OrderRepository.text(doc, "status"));
        String payment = WorkflowUi.label(OrderRepository.text(doc, "paymentStatus"));
        String method = WorkflowUi.label(OrderRepository.text(doc, "paymentMethod"));
        String date = WorkflowUi.date(doc);
        StringBuilder text = new StringBuilder("Order ").append(doc.getId()).append("\n");
        if (!date.isEmpty()) text.append(date).append("\n");
        text.append(status).append(" · ").append(payment);
        if (!method.isEmpty()) text.append(" · ").append(method);
        if (!deliveryScreen()) {
            text.append("\n").append(WorkflowUi.label(OrderRepository.text(doc, "type")));
            if (OrderState.DELIVERY.equals(OrderRepository.text(doc, "type"))) {
                text.append(OrderRepository.text(doc, "assignedTo").isEmpty()
                        ? " · Awaiting assignment" : " · Courier assigned");
            }
        }
        String phone = OrderRepository.text(doc, "customerPhone");
        String address = OrderRepository.text(doc, "customerAddress");
        if (!phone.isEmpty() || !address.isEmpty()) text.append("\n");
        if (!phone.isEmpty()) text.append("\n").append(phone);
        if (!address.isEmpty()) text.append("\n").append(address);
        text.append("\n\n");
        for (Map<String, Object> line : OrderRepository.items(doc)) {
            Number price = (Number) line.get("unitPriceCents");
            text.append(line.get("quantity")).append(" × ").append(line.get("productName"));
            if (price != null) text.append("  ·  ").append(WorkflowUi.money(price.longValue())).append(" each");
            text.append("\n");
        }
        text.append("\nTotal  ").append(WorkflowUi.money(OrderRepository.number(doc, "totalCents")));
        String notes = OrderRepository.text(doc, "notes");
        if (!notes.isEmpty()) text.append("\n\n").append(notes);
        return text.toString();
    }

    private List<RecordAction> actions(DocumentSnapshot doc) {
        String status = OrderRepository.text(doc, "status");
        String payment = OrderRepository.text(doc, "paymentStatus");
        String type = deliveryScreen() ? OrderState.DELIVERY : OrderRepository.text(doc, "type");
        String assigned = OrderRepository.text(doc, "assignedTo");
        List<RecordAction> actions = new ArrayList<>();
        boolean onlineDelivery = OrderState.DELIVERY.equals(type)
                && Boolean.TRUE.equals(doc.getBoolean("online"));
        List<String> nextTargets = OrderState.next(type, status, !assigned.isEmpty(),
                OrderState.PAID.equals(payment), courier(), onlineDelivery);
        for (String target : nextTargets) {
            String label = actionLabel(type, target);
            actions.add(new RecordAction(label, () -> confirmStatus(doc, status, target, label)));
        }
        if (!deliveryScreen() && OrderState.canPay(status, payment, courier())) {
            actions.add(new RecordAction("Record payment", () -> confirmPayment(doc)));
        }
        if (host().isSessionReady() && OrderState.canAssign(type, status, courier())) {
            actions.add(new RecordAction(assigned.isEmpty() ? "Assign delivery" : "Change courier",
                    () -> loadCouriers(doc, assigned)));
        }
        return actions;
    }

    private String actionLabel(String type, String target) {
        if (OrderState.OUT.equals(target)) return "Start delivery";
        if (OrderState.COMPLETED.equals(target)) {
            return OrderState.DELIVERY.equals(type) ? "Finish delivery" : "Complete order";
        }
        if (OrderState.CANCELLED.equals(target)) return "Cancel order";
        return "Mark " + OrderState.label(target).toLowerCase(Locale.ROOT);
    }

    private void handleQuickDeliveryAction(DocumentSnapshot doc) {
        if (!host().isSessionReady() || busy || !courier()) return;
        String status = OrderRepository.text(doc, "status");
        boolean online = Boolean.TRUE.equals(doc.getBoolean("online"));
        List<String> targets = OrderState.next(OrderState.DELIVERY, status,
                host().uid().equals(OrderRepository.text(doc, "assignedTo")), false, true, online);
        if (!targets.isEmpty()) {
            String target = targets.get(0);
            confirmStatus(doc, status, target, actionLabel(OrderState.DELIVERY, target));
        }
    }

    private void showActions(DocumentSnapshot doc, List<RecordAction> actions) {
        String[] labels = new String[actions.size()];
        for (int i = 0; i < actions.size(); i++) labels[i] = actions.get(i).label;
        showDialog(doc.getId(), new MaterialAlertDialogBuilder(requireContext())
                .setTitle("Update " + (deliveryScreen() ? "delivery" : "order"))
                .setItems(labels, (clicked, which) -> actions.get(which).run.run())
                .setNegativeButton("Close", null));
    }

    private void confirmStatus(DocumentSnapshot doc, String expected, String status, String label) {
        String message = "Change status to " + OrderState.label(status) + "?";
        if (OrderState.CANCELLED.equals(status)) {
            message = "Cancel this order and return its reserved items to inventory?";
        } else if (OrderState.COMPLETED.equals(status) && (deliveryScreen()
                || OrderState.DELIVERY.equals(OrderRepository.text(doc, "type")))) {
            message = "Confirm that the items were delivered to "
                    + OrderRepository.text(doc, "customerName") + "?";
        }
        // The confirmation click dispatches a status event. Completion also updates delivery and sales.
        showDialog(doc.getId(), new MaterialAlertDialogBuilder(requireContext())
                .setTitle(label)
                .setMessage(message)
                .setNegativeButton("Back", null)
                .setPositiveButton("Confirm", (clicked, which) -> perform(
                        repository.changeStatus(doc.getId(), expected, status, host().uid(), courier()),
                        "Status updated.")));
    }

    private void confirmPayment(DocumentSnapshot doc) {
        String amount = WorkflowUi.money(OrderRepository.number(doc, "totalCents"));
        String method = WorkflowUi.label(OrderRepository.text(doc, "paymentMethod"));
        showDialog(doc.getId(), new MaterialAlertDialogBuilder(requireContext())
                .setTitle("Record payment")
                .setMessage("Confirm receipt of " + amount + " via " + method + "?")
                .setNegativeButton("Back", null)
                .setPositiveButton("Confirm", (clicked, which) -> perform(
                        repository.markPaid(doc.getId(), host().uid()), "Payment recorded.")));
    }

    private void loadCouriers(DocumentSnapshot doc, String current) {
        FragmentWorkflowListBinding activeView = binding;
        busy = true;
        render();
        boolean administrator = UserProfile.ADMIN.equals(host().role());
        repository.couriers(administrator).get(Source.SERVER).addOnCompleteListener(task -> {
            if (activeView != binding) return;
            busy = false;
            render();
            if (!isResumed()) return;
            if (!task.isSuccessful()) {
                notifyUser(WorkflowUi.error(task.getException()));
                return;
            }
            List<DocumentSnapshot> couriers = new ArrayList<>(task.getResult().getDocuments());
            couriers.sort(Comparator.comparing(row -> OrderRepository.text(row, "name"),
                    String.CASE_INSENSITIVE_ORDER));
            if (couriers.isEmpty()) {
                notifyUser("No active delivery accounts are available.");
                return;
            }
            String[] labels = new String[couriers.size()];
            for (int i = 0; i < couriers.size(); i++) {
                DocumentSnapshot user = couriers.get(i);
                labels[i] = OrderRepository.text(user, "name");
                if (user.getId().equals(current)) labels[i] += " (assigned)";
            }
            showDialog(doc.getId(), new MaterialAlertDialogBuilder(requireContext())
                    .setTitle("Choose delivery personnel")
                    .setItems(labels, (clicked, which) -> showDialog(doc.getId(),
                            new MaterialAlertDialogBuilder(requireContext())
                                    .setTitle("Confirm assignment")
                                    .setMessage("Assign this delivery to " + labels[which] + "?")
                                    .setNegativeButton("Back", null)
                                    .setPositiveButton("Assign", (confirm, button) -> perform(
                                            repository.assign(doc.getId(), current, couriers.get(which).getId(),
                                                    host().uid()),
                                            "Delivery assigned."))))
                    .setNegativeButton("Back", null));
        });
    }

    private void perform(Task<Void> task, String result) {
        FragmentWorkflowListBinding activeView = binding;
        busy = true;
        render();
        // Task completion reports either the committed transaction or a recoverable error.
        task.addOnCompleteListener(operation -> {
            if (binding != activeView) return;
            busy = false;
            render();
            if (isResumed()) {
                notifyUser(operation.isSuccessful() ? result : WorkflowUi.error(operation.getException()));
            }
        });
    }

    private void showDialog(String orderId, MaterialAlertDialogBuilder builder) {
        if (!host().isSessionReady()) return;
        closeDialog();
        dialogRecord = orderId;
        AlertDialog created = builder.create();
        dialog = created;
        created.setOnDismissListener(ignored -> {
            if (dialog == created) {
                dialog = null;
                dialogRecord = null;
            }
        });
        created.show();
    }

    private void closeDialog() {
        if (dialog != null) dialog.dismiss();
        dialog = null;
        dialogRecord = null;
    }

    private void notifyUser(String message) {
        if (binding != null && host().isSessionReady()) {
            Snackbar.make(binding.getRoot(), message, Snackbar.LENGTH_LONG).show();
        }
    }

    private MainActivity host() {
        return (MainActivity) requireActivity();
    }

    private boolean courier() {
        return "DELIVERY".equals(host().role());
    }

    private static final class RecordAction {
        final String label;
        final Runnable run;

        RecordAction(String label, Runnable run) {
            this.label = label;
            this.run = run;
        }
    }
}
