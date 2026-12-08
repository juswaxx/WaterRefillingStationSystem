package com.example.waterrefillingstationsystem.fragments;

import android.app.Dialog;
import android.content.DialogInterface;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.AdapterView;
import android.widget.Spinner;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;
import androidx.fragment.app.DialogFragment;

import com.example.waterrefillingstationsystem.activities.MainActivity;
import com.example.waterrefillingstationsystem.databinding.DialogWorkflowOrderBinding;
import com.example.waterrefillingstationsystem.databinding.ItemWorkflowOrderLineBinding;
import com.example.waterrefillingstationsystem.models.OrderDraft;
import com.example.waterrefillingstationsystem.models.OrderState;
import com.example.waterrefillingstationsystem.repositories.OrderRepository;
import com.example.waterrefillingstationsystem.utils.WorkflowUi;
import com.google.android.gms.tasks.Task;
import com.google.android.gms.tasks.Tasks;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.firebase.firestore.DocumentSnapshot;
import com.google.firebase.firestore.FirebaseFirestore;
import com.google.firebase.firestore.QuerySnapshot;
import com.google.firebase.firestore.Source;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

public final class OrderEditorDialog extends DialogFragment {
    static final String ORDER_CREATED = "orderCreated";
    private static final String ORDER_ID = "orderId";
    private final List<ItemWorkflowOrderLineBinding> lines = new ArrayList<>();
    private List<DocumentSnapshot> customers = Collections.emptyList();
    private List<DocumentSnapshot> products = Collections.emptyList();
    private final String[] productIds = new String[OrderState.MAX_LINES];
    private String customerId = "";
    private DialogWorkflowOrderBinding binding;
    private OrderRepository repository;
    private boolean loaded;
    private boolean loading;
    private boolean saving;
    private boolean foreground;
    private int catalogRequest;
    private String deferredSaveError = "";

    public static OrderEditorDialog newInstance(String orderId) {
        Bundle arguments = new Bundle();
        arguments.putString(ORDER_ID, orderId);
        OrderEditorDialog form = new OrderEditorDialog();
        form.setArguments(arguments);
        return form;
    }

    @NonNull
    @Override
    public Dialog onCreateDialog(@Nullable Bundle savedState) {
        MaterialAlertDialogBuilder builder = new MaterialAlertDialogBuilder(requireContext());
        LayoutInflater inflater = LayoutInflater.from(builder.getContext());
        binding = DialogWorkflowOrderBinding.inflate(inflater);
        repository = new OrderRepository(FirebaseFirestore.getInstance());
        lines.clear();
        loaded = false;
        loading = false;
        saving = false;
        setCancelable(true);
        setupSelect(binding.orderType, OrderState.TYPES);
        setupSelect(binding.paymentMethod, OrderState.PAYMENTS);
        if (savedState != null) {
            customerId = savedState.getString("customerId", "");
            String[] previous = savedState.getStringArray("productIds");
            if (previous != null) System.arraycopy(previous, 0, productIds, 0, productIds.length);
        }
        String[] quantities = savedState == null ? null : savedState.getStringArray("quantities");
        for (int index = 0; index < OrderState.MAX_LINES; index++) {
            ItemWorkflowOrderLineBinding line = ItemWorkflowOrderLineBinding.inflate(
                    inflater, binding.productLines, false);
            binding.productLines.addView(line.getRoot());
            lines.add(line);
            line.product.setContentDescription("Product " + (index + 1));
            line.quantity.setText(quantities == null ? "1" : quantities[index]);
            line.product.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
                @Override
                public void onItemSelected(AdapterView<?> parent, View view, int position, long id) {
                    // A product selection updates the total and enables quantity entry.
                    line.quantityInput.setEnabled(loaded && !saving
                            && position > 0 && position <= products.size());
                    updateTotal();
                }

                @Override
                public void onNothingSelected(AdapterView<?> parent) {
                    updateTotal();
                }
            });
            line.quantity.addTextChangedListener(new TextWatcher() {
                @Override
                public void beforeTextChanged(CharSequence s, int start, int count, int after) {}

                @Override
                public void onTextChanged(CharSequence s, int start, int before, int count) {
                    updateTotal();
                }

                @Override
                public void afterTextChanged(Editable value) {}
            });
        }
        updateTotal();
        return builder.setTitle("New order")
                .setView(binding.getRoot())
                .setNegativeButton("Cancel", null)
                .setNeutralButton("Reload", null)
                .setPositiveButton("Save order", null)
                .create();
    }

    @Override
    public void onStart() {
        super.onStart();
        foreground = true;
        AlertDialog dialog = (AlertDialog) requireDialog();
        // Custom button events preserve the draft until its transaction commits.
        dialog.getButton(DialogInterface.BUTTON_NEUTRAL).setOnClickListener(button -> loadOptions(dialog));
        dialog.getButton(DialogInterface.BUTTON_POSITIVE).setOnClickListener(button -> save(dialog));
        onSessionChanged(host().isSessionReady());
    }

    @Override
    public void onStop() {
        onSessionChanged(false);
        foreground = false;
        super.onStop();
    }

    void onSessionChanged(boolean ready) {
        if (!foreground || binding == null || getDialog() == null) return;
        AlertDialog dialog = (AlertDialog) getDialog();
        if (!ready) {
            // A dialog has its own window. Hide it while the host verifies the user's role.
            dialog.hide();
            captureSelectedIds();
            catalogRequest++;
            loaded = false;
            loading = false;
            customers = Collections.emptyList();
            products = Collections.emptyList();
            binding.customer.setAdapter(null);
            for (ItemWorkflowOrderLineBinding line : lines) line.product.setAdapter(null);
            updateTotal();
            return;
        }
        dialog.show();
        if (!loaded && !loading && !saving) loadOptions(dialog);
        else refreshControls(dialog);
    }

    @Override
    public void onSaveInstanceState(@NonNull Bundle state) {
        super.onSaveInstanceState(state);
        if (binding == null) return;
        captureSelectedIds();
        String[] quantities = new String[lines.size()];
        for (int i = 0; i < lines.size(); i++) quantities[i] = String.valueOf(lines.get(i).quantity.getText());
        state.putString("customerId", customerId);
        state.putStringArray("productIds", productIds.clone());
        state.putStringArray("quantities", quantities);
    }

    @Override
    public void onDestroyView() {
        binding = null;
        lines.clear();
        products = Collections.emptyList();
        customers = Collections.emptyList();
        super.onDestroyView();
    }

    private void loadOptions(AlertDialog dialog) {
        if (!foreground || !host().isSessionReady() || loading || saving) return;
        captureSelectedIds();
        DialogWorkflowOrderBinding activeForm = binding;
        int request = ++catalogRequest;
        loaded = false;
        loading = true;
        setError("");
        refreshControls(dialog);
        Task<QuerySnapshot> customerTask = repository.activeCustomers().get(Source.SERVER);
        Task<QuerySnapshot> productTask = repository.activeProducts().get(Source.SERVER);
        Tasks.whenAllComplete(customerTask, productTask).addOnCompleteListener(result -> {
            if (binding != activeForm || request != catalogRequest) return;
            loading = false;
            if (!customerTask.isSuccessful() || !productTask.isSuccessful()) {
                Exception failure = !customerTask.isSuccessful() ? customerTask.getException() : productTask.getException();
                setError(WorkflowUi.error(failure));
                refreshControls(dialog);
                return;
            }
            customers = sorted(customerTask.getResult());
            products = sorted(productTask.getResult());
            loaded = true;
            boolean unavailable = bindOptions();
            if (!deferredSaveError.isEmpty()) {
                setError(deferredSaveError);
                deferredSaveError = "";
            } else if (unavailable) {
                setError("Review each unavailable selection and choose a replacement or clear it.");
            } else if (products.isEmpty()) {
                setError("No active products are available. Ask an administrator to check inventory.");
            }
            refreshControls(dialog);
        });
    }

    private boolean bindOptions() {
        List<String> customerLabels = new ArrayList<>();
        customerLabels.add("No customer selected");
        for (DocumentSnapshot customer : customers) {
            customerLabels.add(OrderRepository.text(customer, "name") + " · "
                    + OrderRepository.text(customer, "phone"));
        }
        boolean unavailable = setCatalogOptions(binding.customer, customers, customerLabels,
                customerId, "Previously selected customer unavailable");

        List<String> productLabels = new ArrayList<>();
        productLabels.add("Choose product");
        for (DocumentSnapshot product : products) {
            productLabels.add(OrderRepository.text(product, "name") + " · "
                    + OrderRepository.text(product, "containerSize") + " · "
                    + WorkflowUi.money(OrderRepository.number(product, "priceCents"))
                    + " (" + OrderRepository.number(product, "quantity") + " left)");
        }
        for (int i = 0; i < lines.size(); i++) {
            Spinner picker = lines.get(i).product;
            if (setCatalogOptions(picker, products, productLabels, productIds[i],
                    "Previously selected product unavailable")) {
                unavailable = true;
            }
        }
        updateTotal();
        return unavailable;
    }

    private boolean setCatalogOptions(Spinner spinner, List<DocumentSnapshot> documents,
                                      List<String> availableLabels, String selectedId,
                                      String unavailableLabel) {
        int position = find(documents, selectedId);
        List<String> labels = availableLabels;
        boolean unavailable = position == 0 && !TextUtils.isEmpty(selectedId);
        if (unavailable) {
            // Keep an unavailable selection visible until the operator explicitly replaces or clears it.
            labels = new ArrayList<>(availableLabels);
            position = labels.size();
            labels.add(unavailableLabel);
        }
        spinner.setAdapter(WorkflowUi.choices(requireContext(), labels));
        spinner.setSelection(position);
        return unavailable;
    }

    private void save(AlertDialog dialog) {
        if (!host().isSessionReady() || saving || !loaded) return;
        String type = OrderState.TYPES.get(binding.orderType.getSelectedItemPosition());
        String method = OrderState.PAYMENTS.get(binding.paymentMethod.getSelectedItemPosition());
        if (selectedUnavailable(customers, binding.customer)) {
            setError("Choose a replacement customer or clear the customer selection for a walk-in.");
            return;
        }
        String selectedCustomer = idAt(customers, binding.customer);
        if (selectedCustomer.isEmpty() && !OrderState.WALK_IN.equals(type)) {
            setError("Choose a customer for pickup or delivery.");
            return;
        }
        Set<String> selectedProducts = new HashSet<>();
        List<OrderDraft.Line> selectedLines = new ArrayList<>();
        for (ItemWorkflowOrderLineBinding line : lines) {
            if (selectedUnavailable(products, line.product)) {
                setError("Replace the unavailable product or choose the empty product option.");
                return;
            }
            int position = line.product.getSelectedItemPosition() - 1;
            if (position < 0) continue;
            DocumentSnapshot product = products.get(position);
            if (!selectedProducts.add(product.getId())) {
                setError("Choose each product once and enter its combined quantity.");
                return;
            }
            int quantity = quantity(line);
            if (quantity <= 0 || quantity > OrderState.MAX_QUANTITY) {
                setError("Enter a quantity from 1 to 1,000,000 for each selected product.");
                return;
            }
            if (quantity > OrderRepository.number(product, "quantity")) {
                setError(OrderRepository.text(product, "name") + " has insufficient stock.");
                return;
            }
            selectedLines.add(new OrderDraft.Line(product.getId(), quantity,
                    OrderRepository.number(product, "priceCents")));
        }
        if (selectedLines.isEmpty()) {
            setError("Choose at least one product.");
            return;
        }
        OrderDraft draft = new OrderDraft(selectedCustomer, type, method,
                String.valueOf(binding.notes.getText()).trim(), selectedLines);
        saving = true;
        setError("");
        refreshControls(dialog);
        DialogWorkflowOrderBinding activeForm = binding;
        String uid = host().uid();
        // The draft ID survives recreation so two callbacks cannot reserve stock twice.
        repository.create(requireArguments().getString(ORDER_ID), uid, draft)
                .addOnCompleteListener(task -> {
                    if (binding != activeForm) return;
                    saving = false;
                    if (task.isSuccessful()) {
                        getParentFragmentManager().setFragmentResult(ORDER_CREATED, new Bundle());
                        dismissAllowingStateLoss();
                    } else {
                        deferredSaveError = WorkflowUi.error(task.getException());
                        if (foreground && host().isSessionReady()) {
                            if (loaded) {
                                setError(deferredSaveError);
                                deferredSaveError = "";
                                refreshControls(dialog);
                            } else {
                                loadOptions(dialog);
                            }
                        }
                    }
                });
    }

    private void refreshControls(AlertDialog dialog) {
        boolean ready = loaded && !loading && !saving;
        dialog.getButton(DialogInterface.BUTTON_POSITIVE).setEnabled(ready && !products.isEmpty());
        dialog.getButton(DialogInterface.BUTTON_NEGATIVE).setEnabled(!saving);
        dialog.getButton(DialogInterface.BUTTON_NEUTRAL).setEnabled(!loading && !saving);
        setCancelable(!saving);
        binding.formProgress.setVisibility(loading || saving ? View.VISIBLE : View.GONE);
        binding.orderType.setEnabled(!saving);
        binding.paymentMethod.setEnabled(!saving);
        binding.customer.setEnabled(ready);
        binding.notes.setEnabled(!saving);
        for (ItemWorkflowOrderLineBinding line : lines) {
            line.product.setEnabled(ready);
            int position = line.product.getSelectedItemPosition();
            line.quantityInput.setEnabled(ready && position > 0 && position <= products.size());
        }
    }

    private void updateTotal() {
        if (binding == null) return;
        long cents = 0;
        for (ItemWorkflowOrderLineBinding line : lines) {
            int index = line.product.getSelectedItemPosition() - 1;
            int quantity = quantity(line);
            if (index >= 0 && index < products.size() && quantity > 0
                    && quantity <= OrderState.MAX_QUANTITY) {
                cents += OrderRepository.number(products.get(index), "priceCents") * quantity;
            }
        }
        binding.total.setText("Order total  " + WorkflowUi.money(cents));
    }

    private void setError(String message) {
        binding.formError.setText(message);
        binding.formError.setVisibility(message.isEmpty() ? View.GONE : View.VISIBLE);
        if (!message.isEmpty()) {
            binding.getRoot().post(() -> {
                if (binding != null) binding.getRoot().fullScroll(View.FOCUS_DOWN);
            });
        }
    }

    private void captureSelectedIds() {
        if (!loaded) return;
        if (!selectedUnavailable(customers, binding.customer)) {
            customerId = idAt(customers, binding.customer);
        }
        for (int i = 0; i < lines.size(); i++) {
            Spinner picker = lines.get(i).product;
            if (!selectedUnavailable(products, picker)) productIds[i] = idAt(products, picker);
        }
    }

    private MainActivity host() {
        return (MainActivity) requireActivity();
    }

    private void setupSelect(Spinner spinner, List<String> values) {
        List<String> labels = new ArrayList<>();
        for (String value : values) labels.add(OrderState.label(value));
        spinner.setAdapter(WorkflowUi.choices(spinner.getContext(), labels));
    }

    private static int quantity(ItemWorkflowOrderLineBinding line) {
        try {
            return Integer.parseInt(String.valueOf(line.quantity.getText()));
        } catch (NumberFormatException missing) {
            return 0;
        }
    }

    private static String idAt(List<DocumentSnapshot> documents, Spinner spinner) {
        int position = spinner.getSelectedItemPosition() - 1;
        return position >= 0 && position < documents.size() ? documents.get(position).getId() : "";
    }

    private static boolean selectedUnavailable(List<DocumentSnapshot> documents, Spinner spinner) {
        return spinner.getSelectedItemPosition() == documents.size() + 1;
    }

    private static int find(List<DocumentSnapshot> documents, String id) {
        for (int i = 0; i < documents.size(); i++) {
            if (documents.get(i).getId().equals(id)) return i + 1;
        }
        return 0;
    }

    private static List<DocumentSnapshot> sorted(QuerySnapshot snapshot) {
        List<DocumentSnapshot> docs = new ArrayList<>(snapshot.getDocuments());
        docs.sort(Comparator.comparing(doc -> OrderRepository.text(doc, "name"), String.CASE_INSENSITIVE_ORDER));
        return docs;
    }
}
