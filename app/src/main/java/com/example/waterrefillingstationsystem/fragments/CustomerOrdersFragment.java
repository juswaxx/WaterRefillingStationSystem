package com.example.waterrefillingstationsystem.fragments;

import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.text.InputType;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AdapterView;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.Spinner;
import android.widget.TextView;

import androidx.annotation.ColorRes;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;
import androidx.core.content.ContextCompat;
import androidx.core.view.ViewCompat;
import androidx.fragment.app.Fragment;

import com.example.waterrefillingstationsystem.R;
import com.example.waterrefillingstationsystem.activities.MainActivity;
import com.example.waterrefillingstationsystem.databinding.FragmentCustomerOrdersBinding;
import com.example.waterrefillingstationsystem.databinding.ItemCustomerCatalogProductBinding;
import com.example.waterrefillingstationsystem.databinding.ItemCustomerOrderBinding;
import com.example.waterrefillingstationsystem.models.OrderState;
import com.example.waterrefillingstationsystem.models.UserProfile;
import com.example.waterrefillingstationsystem.repositories.CustomerOrderRepository;
import com.example.waterrefillingstationsystem.repositories.OrderRepository;
import com.example.waterrefillingstationsystem.utils.CatalogForm;
import com.example.waterrefillingstationsystem.utils.CustomerSignupInput;
import com.example.waterrefillingstationsystem.utils.WorkflowUi;
import com.google.android.gms.tasks.Task;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.snackbar.Snackbar;
import com.google.firebase.firestore.DocumentReference;
import com.google.firebase.firestore.DocumentSnapshot;
import com.google.firebase.firestore.FirebaseFirestore;
import com.google.firebase.firestore.FirebaseFirestoreException;
import com.google.firebase.firestore.ListenerRegistration;
import com.google.firebase.firestore.MetadataChanges;
import com.google.firebase.firestore.Query;
import com.google.firebase.firestore.Source;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

public final class CustomerOrdersFragment extends Fragment {
    private static final List<String> TYPES = Arrays.asList(OrderState.PICKUP, OrderState.DELIVERY);
    private static final int PRODUCT_PREVIEW_LIMIT = 6;

    private FragmentCustomerOrdersBinding binding;
    private CustomerOrderRepository requests;
    private OrderRepository stationOrders;
    private DocumentSnapshot account;
    private ListenerRegistration listener;
    private ListenerRegistration catalogListener;
    private AlertDialog activeDialog;
    private boolean openingCatalog;
    private boolean staff;
    private int generation;

    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
                             @Nullable Bundle state) {
        binding = FragmentCustomerOrdersBinding.inflate(inflater, container, false);
        return binding.getRoot();
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle state) {
        super.onViewCreated(view, state);
        requests = new CustomerOrderRepository();
        stationOrders = new OrderRepository(FirebaseFirestore.getInstance());
        binding.customerHero.setClipToOutline(true);
        ViewCompat.setAccessibilityHeading(binding.heroHeading, true);
        ViewCompat.setAccessibilityHeading(binding.catalogHeading, true);
        ViewCompat.setAccessibilityHeading(binding.ordersHeading, true);
        binding.retry.setOnClickListener(ignored -> refresh());
        getParentFragmentManager().setFragmentResultListener("stationSessionReady",
                getViewLifecycleOwner(), (key, result) -> refresh());
        getParentFragmentManager().setFragmentResultListener("stationSessionLocked",
                getViewLifecycleOwner(), (key, result) -> clearSession());
    }

    @Override
    public void onStart() {
        super.onStart();
        if (host().isSessionReady()) refresh();
    }

    @Override
    public void onStop() {
        clearSession();
        super.onStop();
    }

    @Override
    public void onDestroyView() {
        binding = null;
        super.onDestroyView();
    }

    private MainActivity host() {
        return (MainActivity) requireActivity();
    }

    private void clearSession() {
        generation++;
        account = null;
        openingCatalog = false;
        if (catalogListener != null) {
            catalogListener.remove();
            catalogListener = null;
        }
        if (listener != null) {
            listener.remove();
            listener = null;
        }
        if (activeDialog != null) activeDialog.dismiss();
        if (binding != null) {
            binding.orders.removeAllViews();
            binding.catalogProducts.removeAllViews();
            binding.customerCatalog.setVisibility(View.GONE);
            binding.customerHero.setVisibility(View.GONE);
            binding.customerEmptyOrders.setVisibility(View.GONE);
            binding.ordersHeading.setVisibility(View.GONE);
            binding.primaryAction.setVisibility(View.GONE);
            binding.retry.setVisibility(View.GONE);
            binding.message.setVisibility(View.GONE);
        }
    }

    private boolean isCurrent(int version) {
        return binding != null && version == generation && host().isSessionReady();
    }

    private void refresh() {
        if (binding == null || !host().isSessionReady()) return;
        clearSession();
        int version = generation;
        staff = UserProfile.canOpen(host().role(), R.id.nav_online_requests);
        binding.ordersHeading.setText(staff ? R.string.online_requests : R.string.customer_orders_heading);
        binding.ordersHeading.setVisibility(staff ? View.VISIBLE : View.GONE);
        binding.customerHero.setVisibility(staff ? View.GONE : View.VISIBLE);
        message(getString(R.string.customer_loading), false);
        if (staff) {
            observe(requests.pendingRequests(), version);
            return;
        }

        requests.account(host().uid()).get(Source.SERVER).addOnCompleteListener(task -> {
            if (!isCurrent(version)) return;
            if (!task.isSuccessful()) {
                message(loadError(task.getException()), true);
                return;
            }

            DocumentSnapshot profile = task.getResult();
            binding.primaryAction.setEnabled(true);
            binding.primaryAction.setVisibility(View.VISIBLE);
            if (profile.exists()) {
                account = profile;
                binding.primaryAction.setText(R.string.customer_place_order);
                binding.primaryAction.setOnClickListener(view -> openCatalog(version, null));
                binding.ordersHeading.setVisibility(View.VISIBLE);
                observeCatalog(version);
                observe(requests.customerRequests(profile.getId()), version);
            } else {
                binding.primaryAction.setText(R.string.customer_setup_profile);
                binding.primaryAction.setOnClickListener(view -> editCustomerProfile());
                message(getString(R.string.customer_profile_help), false);
            }
        });
    }

    private void observe(Query query, int version) {
        listener = query.addSnapshotListener(MetadataChanges.INCLUDE, (snapshot, error) -> {
            if (!isCurrent(version)) return;
            if (error != null) {
                binding.orders.removeAllViews();
                binding.customerEmptyOrders.setVisibility(View.GONE);
                message(loadError(error), true);
                return;
            }
            if (snapshot == null || snapshot.getMetadata().isFromCache()) return;

            List<DocumentSnapshot> rows = new ArrayList<>(snapshot.getDocuments());
            rows.sort(Comparator.comparing((DocumentSnapshot doc) -> doc.getDate("createdAt"),
                    Comparator.nullsLast(Comparator.reverseOrder())));
            binding.orders.removeAllViews();
            for (DocumentSnapshot request : rows) {
                if (staff) addStaffRequest(request, version);
                else addCustomerRequest(request, version);
            }
            binding.customerEmptyOrders.setVisibility(!staff && rows.isEmpty() ? View.VISIBLE : View.GONE);
            message(staff && rows.isEmpty() ? getString(R.string.online_requests_empty) : "", false);
        });
    }

    private String loadError(Exception error) {
        if (!staff && error instanceof FirebaseFirestoreException) {
            FirebaseFirestoreException firestore = (FirebaseFirestoreException) error;
            String detail = firestore.getMessage();
            if (firestore.getCode() == FirebaseFirestoreException.Code.PERMISSION_DENIED
                    || (firestore.getCode() == FirebaseFirestoreException.Code.FAILED_PRECONDITION
                    && detail != null && detail.toLowerCase(java.util.Locale.ROOT).contains("index"))) {
                return getString(R.string.customer_ordering_unavailable);
            }
        }
        return WorkflowUi.error(error);
    }

    private void message(String text, boolean retry) {
        binding.message.setText(text);
        binding.message.setVisibility(text.isEmpty() ? View.GONE : View.VISIBLE);
        binding.retry.setVisibility(retry ? View.VISIBLE : View.GONE);
    }

    private void addStaffRequest(DocumentSnapshot request, int version) {
        MaterialButton row = new MaterialButton(requireContext(), null,
                com.google.android.material.R.attr.materialButtonOutlinedStyle);
        row.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));
        row.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        row.setMinHeight(Math.round(64 * row.getResources().getDisplayMetrics().density));
        row.setText(getString(R.string.customer_order_button,
                text(request, "customerName"),
                WorkflowUi.money(OrderRepository.number(request, "totalCents")), requestStatus(request),
                WorkflowUi.date(request)));
        row.setOnClickListener(view -> showRequest(request, version));
        binding.orders.addView(row);
    }

    private void addCustomerRequest(DocumentSnapshot request, int version) {
        ItemCustomerOrderBinding card = ItemCustomerOrderBinding.inflate(
                getLayoutInflater(), binding.orders, false);
        String type = text(request, "type");
        String label = WorkflowUi.label(type);
        String amount = WorkflowUi.money(OrderRepository.number(request, "totalCents"));
        String date = WorkflowUi.date(request);
        String status = requestStatus(request);
        card.orderIcon.setImageResource(OrderState.DELIVERY.equals(type)
                ? R.drawable.wr_ic_delivery : R.drawable.wr_ic_orders);
        card.orderType.setText(label);
        card.orderTotal.setText(amount);
        card.orderDate.setText(date);
        card.orderStatus.setText(status);
        switch (text(request, "status")) {
            case CustomerOrderRepository.CONFIRMED:
                tintStatus(card.orderStatus, R.color.wr_customer_confirmed_bg, R.color.wr_success);
                break;
            case CustomerOrderRepository.DECLINED:
                tintStatus(card.orderStatus, R.color.wr_customer_declined_bg, R.color.wr_danger);
                break;
            default:
                tintStatus(card.orderStatus, R.color.wr_warning_bg, R.color.wr_warning_text);
                break;
        }
        card.getRoot().setContentDescription(getString(R.string.customer_order_button, label, amount, status, date));
        card.getRoot().setOnClickListener(view -> showRequest(request, version));
        binding.orders.addView(card.getRoot());
    }

    private void tintStatus(TextView status, @ColorRes int background, @ColorRes int foreground) {
        GradientDrawable pill = new GradientDrawable();
        pill.setColor(ContextCompat.getColor(requireContext(), background));
        pill.setCornerRadius(24 * getResources().getDisplayMetrics().density);
        status.setBackground(pill);
        status.setTextColor(ContextCompat.getColor(requireContext(), foreground));
    }

    private String requestStatus(DocumentSnapshot request) {
        switch (text(request, "status")) {
            case CustomerOrderRepository.CONFIRMED: return getString(R.string.customer_confirmed);
            case CustomerOrderRepository.DECLINED: return getString(R.string.customer_declined);
            default: return getString(R.string.customer_submitted);
        }
    }

    private void showRequest(DocumentSnapshot request, int version) {
        if (staff || !CustomerOrderRepository.CONFIRMED.equals(text(request, "status"))) {
            showDetails(request, null);
            return;
        }
        requests.order(request.getId()).get(Source.SERVER).addOnCompleteListener(task -> {
            if (!isCurrent(version)) return;
            if (task.isSuccessful() && task.getResult().exists()) {
                showDetails(request, task.getResult());
            } else {
                notifyUser(WorkflowUi.error(task.getException()));
            }
        });
    }

    private void showDetails(DocumentSnapshot request, @Nullable DocumentSnapshot order) {
        StringBuilder details = new StringBuilder(getString(R.string.customer_order_total,
                WorkflowUi.label(text(request, "type")), WorkflowUi.label(text(request, "paymentMethod")),
                WorkflowUi.money(OrderRepository.number(request, "totalCents"))));
        details.append("\n").append(order == null ? requestStatus(request)
                : WorkflowUi.label(text(order, "status")));
        if (order != null) {
            details.append("\n").append(getString(R.string.customer_payment_status,
                    WorkflowUi.label(text(order, "paymentStatus"))));
        }
        if (staff) {
            details.append("\n\n").append(getString(R.string.customer_order_contact,
                    text(request, "customerName"), text(request, "customerPhone")));
        }
        String address = text(request, "customerAddress");
        if (!address.isEmpty()) {
            details.append("\n").append(getString(R.string.customer_location_detail, address));
        }
        details.append("\n");
        for (Map<String, Object> item : OrderRepository.items(request)) {
            long quantity = ((Number) item.get("quantity")).longValue();
            long price = ((Number) item.get("unitPriceCents")).longValue();
            details.append("\n").append(getString(R.string.customer_order_product, quantity,
                    item.get("productName"), WorkflowUi.money(quantity * price)));
        }

        MaterialAlertDialogBuilder builder = new MaterialAlertDialogBuilder(requireContext())
                .setTitle(staff ? text(request, "customerName") : getString(R.string.customer_orders_heading))
                .setMessage(details).setNegativeButton(android.R.string.cancel, null);
        if (staff) {
            builder.setPositiveButton(R.string.customer_accept_order, null)
                    .setNeutralButton(R.string.customer_decline_order, null);
        }
        AlertDialog dialog = showDialog(builder);
        if (staff) {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(view ->
                    submit(dialog, stationOrders.confirmCustomerRequest(request.getId(), host().uid()),
                            R.string.customer_accept_success, false));
            dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener(view ->
                    submit(dialog, requests.decline(request.getReference()), R.string.customer_decline_success, false));
        }
    }

    private void editCustomerProfile() {
        CatalogForm form = new CatalogForm(requireContext());
        CatalogForm.Field name = form.field(R.string.catalog_name, "",
                InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_WORDS, 100);
        CatalogForm.Field phone = form.field(R.string.catalog_phone, "", InputType.TYPE_CLASS_PHONE, 25);
        AlertDialog dialog = showForm(R.string.customer_complete_profile, R.string.catalog_save, form);
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(view -> {
            boolean validName = name.validate(CustomerSignupInput::validName, R.string.catalog_invalid_name);
            boolean validPhone = phone.validate(CustomerSignupInput::validPhone, R.string.catalog_invalid_phone);
            if (validName && validPhone) {
                submit(dialog, requests.createAccount(host().uid(), name.value(), phone.value()),
                        R.string.catalog_changes_saved, true);
            }
        });
    }

    private void observeCatalog(int version) {
        catalogListener = stationOrders.activeProducts().addSnapshotListener(MetadataChanges.INCLUDE,
                (snapshot, error) -> {
                    if (!isCurrent(version)) return;
                    if (error != null) {
                        binding.catalogProducts.removeAllViews();
                        binding.customerCatalog.setVisibility(View.GONE);
                        return;
                    }
                    if (snapshot == null || snapshot.getMetadata().isFromCache()) return;

                    List<DocumentSnapshot> products = availableProducts(snapshot.getDocuments());
                    binding.catalogProducts.removeAllViews();
                    for (int i = 0; i < Math.min(products.size(), PRODUCT_PREVIEW_LIMIT); i++) {
                        addCatalogProduct(products.get(i), version);
                    }
                    binding.customerCatalog.setVisibility(products.isEmpty() ? View.GONE : View.VISIBLE);
                });
    }

    private void addCatalogProduct(DocumentSnapshot product, int version) {
        ItemCustomerCatalogProductBinding card = ItemCustomerCatalogProductBinding.inflate(
                getLayoutInflater(), binding.catalogProducts, false);
        String name = text(product, "name");
        String size = text(product, "containerSize");
        String price = WorkflowUi.money(OrderRepository.number(product, "priceCents"));
        card.productName.setText(name);
        card.productSize.setText(size);
        card.productPrice.setText(price);
        card.getRoot().setContentDescription(getString(R.string.customer_product_accessibility, name, size, price));
        card.getRoot().setOnClickListener(view -> openCatalog(version, product.getId()));
        binding.catalogProducts.addView(card.getRoot());
    }

    private static List<DocumentSnapshot> availableProducts(List<DocumentSnapshot> snapshots) {
        List<DocumentSnapshot> products = new ArrayList<>();
        for (DocumentSnapshot product : snapshots) {
            if (OrderRepository.number(product, "quantity") > 0) products.add(product);
        }
        products.sort(Comparator.comparing(product -> text(product, "name"), String.CASE_INSENSITIVE_ORDER));
        return products;
    }

    private void openCatalog(int version, @Nullable String productId) {
        if (!isCurrent(version) || account == null || openingCatalog) return;
        openingCatalog = true;
        binding.primaryAction.setEnabled(false);
        stationOrders.activeProducts().get(Source.SERVER).addOnCompleteListener(task -> {
            if (!isCurrent(version)) return;
            openingCatalog = false;
            binding.primaryAction.setEnabled(true);
            if (!task.isSuccessful()) {
                notifyUser(WorkflowUi.error(task.getException()));
                return;
            }
            List<DocumentSnapshot> products = availableProducts(task.getResult().getDocuments());
            if (products.isEmpty()) {
                notifyUser(getString(R.string.customer_catalog_empty));
                return;
            }
            int selected = 0;
            if (productId != null) {
                for (int i = 0; i < products.size(); i++) {
                    if (productId.equals(products.get(i).getId())) {
                        selected = i + 1;
                        break;
                    }
                }
                if (selected == 0) {
                    notifyUser(getString(R.string.customer_selected_product_unavailable));
                    return;
                }
            }
            editRequest(products, selected);
        });
    }

    private void editRequest(List<DocumentSnapshot> products, int firstProductPosition) {
        CatalogForm form = new CatalogForm(requireContext());
        form.note(getString(R.string.customer_payment_info));
        Spinner type = addChoices(form, getString(R.string.customer_order_type), labels(TYPES));
        CatalogForm.Field address = form.field(R.string.customer_address_hint, "",
                InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE, 500);
        Spinner method = addChoices(form, getString(R.string.customer_payment_method),
                labels(OrderState.PAYMENTS));
        List<String> productLabels = new ArrayList<>();
        productLabels.add(getString(R.string.customer_choose_product));
        for (DocumentSnapshot product : products) {
            productLabels.add(getString(R.string.customer_product_choice, text(product, "name"),
                    WorkflowUi.money(OrderRepository.number(product, "priceCents"))));
        }

        List<Spinner> itemChoices = new ArrayList<>();
        List<CatalogForm.Field> quantities = new ArrayList<>();
        for (int i = 0; i < OrderState.MAX_LINES; i++) {
            itemChoices.add(addChoices(form, getString(R.string.customer_select_product_number, i + 1), productLabels));
            quantities.add(form.field(R.string.customer_quantity, "1", InputType.TYPE_CLASS_NUMBER, 7));
        }
        itemChoices.get(0).setSelection(firstProductPosition);
        TextView subtotal = new TextView(requireContext());
        form.add(subtotal);
        Runnable updateTotal = () -> {
            long cents = 0;
            for (int i = 0; i < itemChoices.size(); i++) {
                int selected = itemChoices.get(i).getSelectedItemPosition();
                if (selected > 0) {
                    cents += OrderRepository.number(products.get(selected - 1), "priceCents")
                            * amount(quantities.get(i).value());
                }
            }
            subtotal.setText(getString(R.string.customer_subtotal, WorkflowUi.money(cents)));
        };
        address.setVisible(false);
        whenSelected(type, () -> address.setVisible(type.getSelectedItemPosition() == 1));
        for (int i = 0; i < itemChoices.size(); i++) {
            whenSelected(itemChoices.get(i), updateTotal);
            quantities.get(i).onValueChanged(updateTotal);
        }
        updateTotal.run();

        DocumentReference draft = requests.newRequest();
        AlertDialog dialog = showForm(R.string.customer_place_order, R.string.customer_submit_order, form);
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(view -> {
            String selectedType = TYPES.get(type.getSelectedItemPosition());
            boolean delivery = OrderState.DELIVERY.equals(selectedType);
            if (delivery && !address.validate(value -> value.length() >= 5, R.string.customer_address_invalid)) {
                return;
            }
            List<Map<String, Object>> items = new ArrayList<>();
            Set<String> selectedIds = new HashSet<>();
            long total = 0;
            for (int i = 0; i < itemChoices.size(); i++) {
                int selected = itemChoices.get(i).getSelectedItemPosition();
                if (selected <= 0) continue;
                DocumentSnapshot product = products.get(selected - 1);
                if (!selectedIds.add(product.getId())) {
                    notifyUser(getString(R.string.customer_select_products));
                    return;
                }
                CatalogForm.Field quantity = quantities.get(i);
                if (!quantity.validate(value -> amount(value) > 0
                        && amount(value) <= OrderRepository.number(product, "quantity"),
                        R.string.customer_invalid_quantity)) return;

                int count = amount(quantity.value());
                long price = OrderRepository.number(product, "priceCents");
                Map<String, Object> line = new HashMap<>();
                line.put("productId", product.getId());
                line.put("productName", text(product, "name"));
                line.put("quantity", count);
                line.put("unitPriceCents", price);
                items.add(line);
                total += count * price;
            }
            if (items.isEmpty()) {
                notifyUser(getString(R.string.customer_select_products));
                return;
            }
            submit(dialog, requests.submit(draft, account, selectedType, delivery ? address.value() : "",
                    OrderState.PAYMENTS.get(method.getSelectedItemPosition()), items, total),
                    R.string.customer_submit_success, false);
        });
    }

    private Spinner addChoices(CatalogForm form, String label, List<String> labels) {
        Spinner spinner = new Spinner(requireContext(), Spinner.MODE_DROPDOWN);
        spinner.setId(View.generateViewId());
        spinner.setContentDescription(label);
        spinner.setMinimumHeight(Math.round(48 * spinner.getResources().getDisplayMetrics().density));
        spinner.setAdapter(WorkflowUi.choices(requireContext(), labels));
        TextView title = new TextView(requireContext());
        title.setText(label);
        title.setLabelFor(spinner.getId());
        form.add(title);
        form.add(spinner);
        return spinner;
    }

    private static void whenSelected(Spinner spinner, Runnable action) {
        spinner.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override public void onItemSelected(AdapterView<?> parent, View view, int position, long id) {
                action.run();
            }

            @Override public void onNothingSelected(AdapterView<?> parent) { }
        });
    }

    private static List<String> labels(List<String> values) {
        List<String> labels = new ArrayList<>();
        for (String value : values) labels.add(WorkflowUi.label(value));
        return labels;
    }

    private static int amount(String value) {
        try {
            int amount = Integer.parseInt(value);
            return amount > 0 && amount <= OrderState.MAX_QUANTITY ? amount : 0;
        } catch (NumberFormatException ignored) {
            return 0;
        }
    }

    private static String text(DocumentSnapshot snapshot, String key) {
        return OrderRepository.text(snapshot, key);
    }

    private AlertDialog showForm(int title, int action, CatalogForm form) {
        return showDialog(new MaterialAlertDialogBuilder(requireContext())
                .setTitle(title).setView(form.view())
                .setNegativeButton(android.R.string.cancel, null).setPositiveButton(action, null));
    }

    private AlertDialog showDialog(MaterialAlertDialogBuilder builder) {
        if (activeDialog != null) activeDialog.dismiss();
        AlertDialog dialog = builder.show();
        activeDialog = dialog;
        dialog.setOnDismissListener(ignored -> {
            if (activeDialog == dialog) activeDialog = null;
        });
        return dialog;
    }

    private void submit(AlertDialog dialog, Task<Void> task, int success, boolean reload) {
        Button positive = dialog.getButton(AlertDialog.BUTTON_POSITIVE);
        Button neutral = dialog.getButton(AlertDialog.BUTTON_NEUTRAL);
        positive.setEnabled(false);
        if (neutral != null) neutral.setEnabled(false);
        task.addOnCompleteListener(result -> {
            if (binding == null || activeDialog != dialog) return;
            if (result.isSuccessful()) {
                dialog.dismiss();
                notifyUser(getString(success));
                if (reload) refresh();
            } else {
                positive.setEnabled(true);
                if (neutral != null) neutral.setEnabled(true);
                notifyUser(WorkflowUi.error(result.getException()));
            }
        });
    }

    private void notifyUser(String message) {
        if (binding == null) return;
        View anchor = activeDialog == null ? null : activeDialog.findViewById(android.R.id.content);
        Snackbar.make(anchor == null ? binding.getRoot() : anchor, message, Snackbar.LENGTH_LONG).show();
    }
}
