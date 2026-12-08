package com.example.waterrefillingstationsystem.fragments;

import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.text.InputType;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.LinearLayout;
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
import com.example.waterrefillingstationsystem.databinding.DialogCustomerCheckoutBinding;
import com.example.waterrefillingstationsystem.databinding.FragmentCustomerOrdersBinding;
import com.example.waterrefillingstationsystem.databinding.ItemCheckoutLineBinding;
import com.example.waterrefillingstationsystem.databinding.ItemCustomerOrderBinding;
import com.example.waterrefillingstationsystem.databinding.ItemCustomerProductCardBinding;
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
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public final class CustomerOrdersFragment extends Fragment {
    private FragmentCustomerOrdersBinding binding;
    private CustomerOrderRepository requests;
    private OrderRepository stationOrders;
    private DocumentSnapshot account;
    private ListenerRegistration listener;
    private ListenerRegistration catalogListener;
    private AlertDialog activeDialog;
    private boolean staff;
    private int generation;

    // Foodpanda / Grab-style Cart State
    private final Map<String, CartItem> cart = new HashMap<>();
    private List<DocumentSnapshot> activeCatalogProducts = new ArrayList<>();

    private static final class CartItem {
        final DocumentSnapshot product;
        int quantity;

        CartItem(DocumentSnapshot product, int quantity) {
            this.product = product;
            this.quantity = quantity;
        }
    }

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
        binding.btnViewBasket.setOnClickListener(v -> openFoodpandaCheckout());
        binding.customerCartBar.setOnClickListener(v -> openFoodpandaCheckout());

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
        cart.clear();
        activeCatalogProducts.clear();
        if (catalogListener != null) {
            catalogListener.remove();
            catalogListener = null;
        }
        if (listener != null) {
            listener.remove();
            listener = null;
        }
        if (activeDialog != null) {
            activeDialog.dismiss();
            activeDialog = null;
        }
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
            binding.customerCartBar.setVisibility(View.GONE);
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
                binding.primaryAction.setOnClickListener(view -> openFoodpandaCheckout());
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
            Number qtyNum = (Number) item.get("quantity");
            Number priceNum = (Number) item.get("unitPriceCents");
            long quantity = qtyNum == null ? 0 : qtyNum.longValue();
            long price = priceNum == null ? 0 : priceNum.longValue();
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

    // Foodpanda / Grab Product Catalog Grid Observation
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

                    activeCatalogProducts = availableProducts(snapshot.getDocuments());
                    renderFoodpandaCatalog();
                });
    }

    private void renderFoodpandaCatalog() {
        if (binding == null) return;
        binding.catalogProducts.removeAllViews();
        for (DocumentSnapshot product : activeCatalogProducts) {
            addFoodpandaProductCard(product);
        }
        binding.customerCatalog.setVisibility(activeCatalogProducts.isEmpty() ? View.GONE : View.VISIBLE);
        updateCartBar();
    }

    private void addFoodpandaProductCard(DocumentSnapshot product) {
        ItemCustomerProductCardBinding card = ItemCustomerProductCardBinding.inflate(
                getLayoutInflater(), binding.catalogProducts, false);

        String id = product.getId();
        String name = text(product, "name");
        String size = text(product, "containerSize");
        long priceCents = OrderRepository.number(product, "priceCents");
        long maxStock = OrderRepository.number(product, "priceCents") <= 0 ? 0 : OrderRepository.number(product, "quantity");

        card.productName.setText(name);
        card.productSize.setText(size);
        card.productPrice.setText(WorkflowUi.money(priceCents));
        card.stockBadge.setText(getString(R.string.customer_order_product, maxStock, "In stock", ""));

        updateProductCardState(card, id, maxStock);

        card.btnAddProduct.setOnClickListener(v -> {
            CartItem item = cart.get(id);
            if (item == null) {
                cart.put(id, new CartItem(product, 1));
            } else if (item.quantity < maxStock) {
                item.quantity++;
            }
            updateProductCardState(card, id, maxStock);
            updateCartBar();
        });

        card.btnIncrement.setOnClickListener(v -> {
            CartItem item = cart.get(id);
            if (item != null && item.quantity < maxStock && cart.size() <= OrderState.MAX_LINES) {
                item.quantity++;
                updateProductCardState(card, id, maxStock);
                updateCartBar();
            } else if (item != null && item.quantity >= maxStock) {
                notifyUser("Maximum available stock reached for " + name);
            }
        });

        card.btnDecrement.setOnClickListener(v -> {
            CartItem item = cart.get(id);
            if (item != null) {
                item.quantity--;
                if (item.quantity <= 0) {
                    cart.remove(id);
                }
                updateProductCardState(card, id, maxStock);
                updateCartBar();
            }
        });

        binding.catalogProducts.addView(card.getRoot());
    }

    private void updateProductCardState(ItemCustomerProductCardBinding card, String productId, long maxStock) {
        CartItem item = cart.get(productId);
        int qty = item == null ? 0 : item.quantity;
        if (qty > 0) {
            card.btnAddProduct.setVisibility(View.GONE);
            card.stepperContainer.setVisibility(View.VISIBLE);
            card.stepperQuantity.setText(String.valueOf(qty));
            card.btnIncrement.setEnabled(qty < maxStock);
        } else {
            card.btnAddProduct.setVisibility(View.VISIBLE);
            card.stepperContainer.setVisibility(View.GONE);
            card.btnAddProduct.setEnabled(maxStock > 0);
        }
    }

    private void updateCartBar() {
        if (binding == null) return;
        int totalQuantity = 0;
        long totalCents = 0;
        for (CartItem item : cart.values()) {
            totalQuantity += item.quantity;
            totalCents += item.quantity * OrderRepository.number(item.product, "priceCents");
        }

        if (totalQuantity > 0) {
            binding.cartItemsBadge.setText(String.valueOf(totalQuantity));
            binding.cartTotalPrice.setText(WorkflowUi.money(totalCents));
            binding.customerCartBar.setVisibility(View.VISIBLE);
        } else {
            binding.customerCartBar.setVisibility(View.GONE);
        }
    }

    // Foodpanda / Grab Checkout Bottom Sheet / Dialog Implementation
    private void openFoodpandaCheckout() {
        if (account == null) {
            editCustomerProfile();
            return;
        }

        if (cart.isEmpty()) {
            notifyUser("Your basket is empty. Select items to add to cart!");
            return;
        }

        DialogCustomerCheckoutBinding dialogBinding = DialogCustomerCheckoutBinding.inflate(getLayoutInflater());

        String savedAddress = text(account, "address");
        if (!savedAddress.isEmpty()) {
            dialogBinding.editDeliveryAddress.setText(savedAddress);
        }

        List<String> paymentLabels = labels(OrderState.PAYMENTS);
        dialogBinding.paymentMethodSpinner.setAdapter(WorkflowUi.choices(requireContext(), paymentLabels));

        // Mode toggle handling (Delivery vs Pickup)
        dialogBinding.modeToggleGroup.addOnButtonCheckedListener((group, checkedId, isChecked) -> {
            if (isChecked) {
                boolean delivery = checkedId == R.id.btn_mode_delivery;
                dialogBinding.addressInputLayout.setVisibility(delivery ? View.VISIBLE : View.GONE);
            }
        });

        Runnable updateCheckoutTotals = () -> {
            dialogBinding.checkoutItemsList.removeAllViews();
            long grandTotalCents = 0;
            List<String> itemIds = new ArrayList<>(cart.keySet());
            for (String id : itemIds) {
                CartItem item = cart.get(id);
                if (item == null || item.quantity <= 0) continue;
                ItemCheckoutLineBinding line = ItemCheckoutLineBinding.inflate(
                        getLayoutInflater(), dialogBinding.checkoutItemsList, false);

                String name = text(item.product, "name");
                long priceCents = OrderRepository.number(item.product, "priceCents");
                long maxStock = OrderRepository.number(item.product, "quantity");
                long subtotalCents = priceCents * item.quantity;
                grandTotalCents += subtotalCents;

                line.checkoutItemName.setText(name);
                line.checkoutItemUnitPrice.setText(String.format("%s each", WorkflowUi.money(priceCents)));
                line.checkoutItemQty.setText(String.valueOf(item.quantity));
                line.checkoutItemSubtotal.setText(WorkflowUi.money(subtotalCents));

                line.btnCheckoutPlus.setOnClickListener(v -> {
                    if (item.quantity < maxStock && cart.size() <= OrderState.MAX_LINES) {
                        item.quantity++;
                        renderFoodpandaCatalog();
                        openFoodpandaCheckout(); // Refresh dialog totals
                    } else if (item.quantity >= maxStock) {
                        notifyUser("Max stock reached for " + name);
                    }
                });

                line.btnCheckoutMinus.setOnClickListener(v -> {
                    item.quantity--;
                    if (item.quantity <= 0) {
                        cart.remove(id);
                    }
                    renderFoodpandaCatalog();
                    if (cart.isEmpty() && activeDialog != null) {
                        activeDialog.dismiss();
                    } else {
                        openFoodpandaCheckout();
                    }
                });

                dialogBinding.checkoutItemsList.addView(line.getRoot());
            }

            dialogBinding.checkoutSubtotal.setText(WorkflowUi.money(grandTotalCents));
            dialogBinding.checkoutTotal.setText(WorkflowUi.money(grandTotalCents));
            dialogBinding.btnPlaceOrder.setText("Place Order • " + WorkflowUi.money(grandTotalCents));
        };

        updateCheckoutTotals.run();

        DocumentReference draft = requests.newRequest();
        AlertDialog dialog = showDialog(new MaterialAlertDialogBuilder(requireContext())
                .setView(dialogBinding.getRoot()));

        dialogBinding.btnPlaceOrder.setOnClickListener(v -> {
            boolean isDelivery = dialogBinding.modeToggleGroup.getCheckedButtonId() == R.id.btn_mode_delivery;
            String selectedType = isDelivery ? OrderState.DELIVERY : OrderState.PICKUP;
            String address = dialogBinding.editDeliveryAddress.getText() != null
                    ? dialogBinding.editDeliveryAddress.getText().toString().trim() : "";

            if (isDelivery && address.length() < 5) {
                dialogBinding.addressInputLayout.setError(getString(R.string.customer_address_invalid));
                return;
            }

            List<Map<String, Object>> items = new ArrayList<>();
            long totalCents = 0;
            for (CartItem item : cart.values()) {
                if (item.quantity <= 0) continue;
                long priceCents = OrderRepository.number(item.product, "priceCents");
                Map<String, Object> line = new HashMap<>();
                line.put("productId", item.product.getId());
                line.put("productName", text(item.product, "name"));
                line.put("quantity", item.quantity);
                line.put("unitPriceCents", priceCents);
                items.add(line);
                totalCents += item.quantity * priceCents;
            }

            if (items.isEmpty() || items.size() > OrderState.MAX_LINES) {
                notifyUser(getString(R.string.customer_select_products));
                return;
            }

            String paymentMethod = OrderState.PAYMENTS.get(
                    Math.max(0, dialogBinding.paymentMethodSpinner.getSelectedItemPosition()));

            dialogBinding.btnPlaceOrder.setEnabled(false);
            submit(dialog, requests.submit(draft, account, selectedType, isDelivery ? address : "",
                    paymentMethod, items, totalCents), R.string.customer_submit_success, false);

            cart.clear();
            renderFoodpandaCatalog();
        });
    }

    private static List<DocumentSnapshot> availableProducts(List<DocumentSnapshot> snapshots) {
        List<DocumentSnapshot> products = new ArrayList<>();
        for (DocumentSnapshot product : snapshots) {
            if (OrderRepository.number(product, "quantity") > 0) products.add(product);
        }
        products.sort(Comparator.comparing(product -> text(product, "name"), String.CASE_INSENSITIVE_ORDER));
        return products;
    }

    private static List<String> labels(List<String> values) {
        List<String> labels = new ArrayList<>();
        for (String value : values) labels.add(WorkflowUi.label(value));
        return labels;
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
        if (positive != null) positive.setEnabled(false);
        if (neutral != null) neutral.setEnabled(false);

        task.addOnCompleteListener(result -> {
            if (binding == null || activeDialog != dialog) return;
            if (result.isSuccessful()) {
                dialog.dismiss();
                notifyUser(getString(success));
                if (reload) refresh();
            } else {
                if (positive != null) positive.setEnabled(true);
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
