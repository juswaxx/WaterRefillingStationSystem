package com.example.waterrefillingstationsystem.fragments;

import android.os.Bundle;
import android.text.InputType;
import android.text.TextUtils;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.LinearLayout;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;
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
import com.example.waterrefillingstationsystem.utils.DashboardMotion;
import com.example.waterrefillingstationsystem.utils.Ui;
import com.example.waterrefillingstationsystem.utils.WorkflowUi;
import com.google.android.gms.tasks.Task;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.snackbar.Snackbar;
import com.google.android.material.tabs.TabLayout;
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
    private static final String START_IN_HISTORY = "startInHistory";
    private FragmentCustomerOrdersBinding binding;
    private CustomerOrderRepository requests;
    private OrderRepository stationOrders;
    private DocumentSnapshot account;
    private ListenerRegistration listener;
    private ListenerRegistration catalogListener;
    private final List<ListenerRegistration> activeOrderListeners = new ArrayList<>();
    private AlertDialog activeDialog;
    private boolean staff;
    private int generation;
    private int catalogColumns = 1;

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

    public static CustomerOrdersFragment newCustomerHome(boolean showHistory) {
        CustomerOrdersFragment fragment = new CustomerOrdersFragment();
        Bundle args = new Bundle();
        args.putBoolean(START_IN_HISTORY, showHistory);
        fragment.setArguments(args);
        return fragment;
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
        if (getArguments() != null && getArguments().getBoolean(START_IN_HISTORY)) {
            binding.customerTabs.selectTab(binding.customerTabs.getTabAt(1));
        }

        binding.retry.setOnClickListener(ignored -> refresh());
        binding.btnViewBasket.setOnClickListener(v -> openCheckout());
        binding.customerTabs.addOnTabSelectedListener(new TabLayout.OnTabSelectedListener() {
            @Override public void onTabSelected(TabLayout.Tab tab) {
                showCustomerSection(true);
                binding.customerScroll.scrollTo(0, 0);
            }
            @Override public void onTabUnselected(TabLayout.Tab tab) { }
            @Override public void onTabReselected(TabLayout.Tab tab) {
                if (DashboardMotion.isEnabled(requireContext())) binding.customerScroll.smoothScrollTo(0, 0);
                else binding.customerScroll.scrollTo(0, 0);
            }
        });
        binding.customerScroll.addOnLayoutChangeListener((scroll, left, top, right, bottom,
                oldLeft, oldTop, oldRight, oldBottom) -> {
            int padding = getResources().getDimensionPixelSize(R.dimen.wr_page_padding);
            float density = getResources().getDisplayMetrics().density;
            float fontFactor = Math.max(1f, getResources().getConfiguration().fontScale / 1.2f);
            int columns = Math.max(1, Math.min(4, (int) ((right - left - padding * 2)
                    / (164 * density * fontFactor))));
            if (columns != catalogColumns) {
                catalogColumns = columns;
                renderCatalog();
            }
        });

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
        stopOrderListeners();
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
            binding.customerTabs.setVisibility(View.GONE);
            showSection(binding.customerCatalog, false, false, 0);
            binding.catalogMessage.setVisibility(View.GONE);
            showSection(binding.orderHistory, false, false, 0);
            showSection(binding.customerHero, false, false, 0);
            binding.customerEmptyOrders.setVisibility(View.GONE);
            showSection(binding.ordersHeading, false, false, 0);
            binding.primaryAction.setVisibility(View.GONE);
            binding.retry.setVisibility(View.GONE);
            binding.message.setVisibility(View.GONE);
            showSection(binding.customerCartBar, false, false, 0);
            DashboardMotion.reset(binding.catalogProducts);
            DashboardMotion.reset(binding.orders);
            DashboardMotion.reset(binding.customerEmptyOrders);
            DashboardMotion.reset(binding.cartItemsBadge);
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
        binding.ordersHeading.setText(staff ? R.string.wr_online_requests_subtitle : R.string.customer_orders_heading);
        showCustomerSection(false);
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
                binding.primaryAction.setVisibility(View.GONE);
                binding.customerTabs.setVisibility(View.VISIBLE);
                showCustomerSection(false);
                catalogMessage(R.string.customer_loading);
                observeCatalog(version);
                observe(requests.customerRequests(profile.getId()), version);
            } else {
                binding.primaryAction.setText(R.string.customer_setup_profile);
                binding.primaryAction.setOnClickListener(view -> editCustomerProfile());
                message(getString(R.string.customer_profile_help), false);
            }
        });
    }

    private void showCustomerSection(boolean animate) {
        boolean showOrders = staff || (account != null && isShowingOrderHistory());
        showSection(binding.customerHero, !showOrders, animate, 0);
        showSection(binding.customerCatalog, account != null && !showOrders, animate, 40);
        showSection(binding.ordersHeading, showOrders, animate, 0);
        showSection(binding.orderHistory, showOrders, animate, 40);
    }

    private static void showSection(View view, boolean visible, boolean animate, long delayMs) {
        int visibility = visible ? View.VISIBLE : View.GONE;
        if (view.getVisibility() == visibility) return;
        view.setVisibility(visibility);
        if (visible && animate) DashboardMotion.reveal(view, 8, delayMs);
        else DashboardMotion.reset(view);
    }

    public boolean isShowingOrderHistory() {
        return binding != null && binding.customerTabs.getSelectedTabPosition() == 1;
    }

    public boolean returnToShop() {
        if (!isShowingOrderHistory()) return false;
        binding.customerTabs.selectTab(binding.customerTabs.getTabAt(0));
        return true;
    }

    private void catalogMessage(int text) {
        binding.catalogMessage.setVisibility(text == 0 ? View.GONE : View.VISIBLE);
        if (text != 0) binding.catalogMessage.setText(text);
    }

    private void stopOrderListeners() {
        for (ListenerRegistration orderListener : activeOrderListeners) orderListener.remove();
        activeOrderListeners.clear();
    }

    private void observe(Query query, int version) {
        listener = query.addSnapshotListener(MetadataChanges.INCLUDE, (snapshot, error) -> {
            if (!isCurrent(version)) return;
            if (error != null) {
                stopOrderListeners();
                binding.orders.removeAllViews();
                binding.customerEmptyOrders.setVisibility(View.GONE);
                message(loadError(error), true);
                return;
            }
            if (snapshot == null || snapshot.getMetadata().isFromCache()) return;

            boolean arriving = binding.orders.getChildCount() == 0
                    && binding.customerEmptyOrders.getVisibility() != View.VISIBLE;
            List<DocumentSnapshot> rows = new ArrayList<>(snapshot.getDocuments());
            rows.sort(Comparator.comparing((DocumentSnapshot doc) -> doc.getDate("createdAt"),
                    Comparator.nullsLast(Comparator.reverseOrder())));
            stopOrderListeners();
            binding.orders.removeAllViews();
            for (DocumentSnapshot request : rows) {
                addRequestCard(request, version);
            }
            binding.customerEmptyOrders.setVisibility(!staff && rows.isEmpty() ? View.VISIBLE : View.GONE);
            message(staff && rows.isEmpty() ? getString(R.string.online_requests_empty) : "", false);
            if (!staff && arriving && isShowingOrderHistory()) {
                DashboardMotion.reveal(rows.isEmpty() ? binding.customerEmptyOrders : binding.orders, 6, 0);
            }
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

    private void addRequestCard(DocumentSnapshot request, int version) {
        ItemCustomerOrderBinding card = ItemCustomerOrderBinding.inflate(
                getLayoutInflater(), binding.orders, false);
        String type = text(request, "type");
        String label = staff ? text(request, "customerName") : WorkflowUi.label(type);
        String amount = WorkflowUi.money(OrderRepository.number(request, "totalCents"));
        String date = WorkflowUi.date(request);
        if (staff) date = getString(R.string.customer_product_choice, WorkflowUi.label(type), date);
        String status = requestStatus(request);

        card.orderIcon.setImageResource(OrderState.DELIVERY.equals(type)
                ? R.drawable.wr_ic_delivery : R.drawable.wr_ic_orders);
        card.orderType.setText(label);
        card.orderTotal.setText(amount);
        card.orderDate.setText(date);
        card.orderStatus.setText(status);

        String rawStatus = text(request, "status");
        if (CustomerOrderRepository.CONFIRMED.equals(rawStatus) && !staff) {
            Ui.setStatusColors(card.orderStatus, R.color.wr_customer_confirmed_bg, R.color.wr_dark);
            String orderDate = date;
            ListenerRegistration orderListener = requests.order(request.getId()).addSnapshotListener(
                    MetadataChanges.INCLUDE, (snapshot, error) -> {
                        if (!isCurrent(version)) return;
                        card.receivedItem.setVisibility(View.GONE);
                        if (error != null || snapshot == null || !snapshot.exists()) {
                            card.orderStatus.setText(R.string.customer_tracking_unavailable);
                            return;
                        }
                        String orderStatus = text(snapshot, "status");
                        String displayStatus = OrderState.COMPLETED.equals(orderStatus)
                                && OrderState.DELIVERY.equals(type)
                                ? getString(R.string.customer_delivered) : WorkflowUi.label(orderStatus);
                        card.orderStatus.setText(displayStatus);
                        card.getRoot().setContentDescription(getString(R.string.customer_order_button,
                                label, amount, displayStatus, orderDate));
                        if (OrderState.CANCELLED.equals(orderStatus)) {
                            Ui.setStatusColors(card.orderStatus, R.color.wr_customer_declined_bg, R.color.wr_danger);
                        } else if (OrderState.RECEIVED.equals(orderStatus) || OrderState.COMPLETED.equals(orderStatus)) {
                            Ui.setStatusColors(card.orderStatus, R.color.wr_customer_confirmed_bg, R.color.wr_success);
                        } else {
                            Ui.setStatusColors(card.orderStatus, R.color.wr_tint, R.color.wr_dark);
                        }
                        if (OrderState.DELIVERY.equals(type) && OrderState.OUT.equals(orderStatus)
                                && !snapshot.getMetadata().isFromCache()) {
                            card.receivedItem.setVisibility(View.VISIBLE);
                        }
                    });
            activeOrderListeners.add(orderListener);
            card.receivedItem.setOnClickListener(view -> confirmReceipt(request.getId(), version));
        } else if (CustomerOrderRepository.DECLINED.equals(rawStatus)) {
            Ui.setStatusColors(card.orderStatus, R.color.wr_customer_declined_bg, R.color.wr_danger);
        } else {
            Ui.setStatusColors(card.orderStatus, R.color.wr_warning_bg, R.color.wr_warning_text);
        }

        card.getRoot().setContentDescription(getString(R.string.customer_order_button, label, amount, status, date));
        card.getRoot().setOnClickListener(view -> showRequest(request, version));
        binding.orders.addView(card.getRoot());
    }

    private void confirmReceipt(String orderId, int version) {
        if (!isCurrent(version) || !host().isSessionReady()) return;
        AlertDialog dialog = showDialog(new MaterialAlertDialogBuilder(requireContext())
                .setTitle(R.string.customer_received_item)
                .setMessage(R.string.customer_receipt_prompt)
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(R.string.customer_received_item, null));
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(view ->
                submit(dialog, stationOrders.confirmReceipt(orderId, host().uid()),
                        R.string.customer_receipt_success, false));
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

    private void observeCatalog(int version) {
        catalogListener = stationOrders.activeProducts().addSnapshotListener(MetadataChanges.INCLUDE,
                (snapshot, error) -> {
                    if (!isCurrent(version)) return;
                    if (error != null) {
                        activeCatalogProducts.clear();
                        renderCatalog();
                        catalogMessage(R.string.customer_ordering_unavailable);
                        return;
                    }
                    if (snapshot == null || snapshot.getMetadata().isFromCache()) return;

                    boolean arriving = activeCatalogProducts.isEmpty();
                    activeCatalogProducts = availableProducts(snapshot.getDocuments());
                    renderCatalog();
                    catalogMessage(activeCatalogProducts.isEmpty() ? R.string.customer_catalog_empty : 0);
                    if (arriving && !activeCatalogProducts.isEmpty() && binding.customerCatalog.isShown()) {
                        DashboardMotion.reveal(binding.catalogProducts, 8, 0);
                    }
                });
    }

    private void renderCatalog() {
        if (binding == null) return;
        binding.catalogProducts.removeAllViews();
        LinearLayout row = null;
        for (int index = 0; index < activeCatalogProducts.size(); index++) {
            if (index % catalogColumns == 0) {
                row = new LinearLayout(requireContext());
                row.setOrientation(LinearLayout.HORIZONTAL);
                row.setWeightSum(catalogColumns);
                binding.catalogProducts.addView(row, new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            }
            addProductCard(row, activeCatalogProducts.get(index), index % catalogColumns);
        }
        updateCartBar();
    }

    private void addProductCard(LinearLayout row, DocumentSnapshot product, int column) {
        ItemCustomerProductCardBinding card = ItemCustomerProductCardBinding.inflate(
                getLayoutInflater(), row, false);
        LinearLayout.LayoutParams params = (LinearLayout.LayoutParams) card.getRoot().getLayoutParams();
        if (column == catalogColumns - 1) params.setMarginEnd(0);

        String id = product.getId();
        String name = text(product, "name");
        String size = text(product, "containerSize");
        long priceCents = OrderRepository.number(product, "priceCents");
        long maxStock = OrderRepository.number(product, "priceCents") <= 0 ? 0 : OrderRepository.number(product, "quantity");

        card.productName.setText(name);
        card.productSize.setText(size);
        card.productPrice.setText(WorkflowUi.money(priceCents));
        card.stockBadge.setText(getString(R.string.wr_stock_available, maxStock));
        card.btnAddProduct.setContentDescription(getString(R.string.wr_add_one, name));
        card.btnIncrement.setContentDescription(getString(R.string.wr_add_one, name));
        card.btnDecrement.setContentDescription(getString(R.string.wr_remove_one, name));

        updateProductCardState(card, id, maxStock, false);

        card.btnAddProduct.setOnClickListener(v -> {
            CartItem item = cart.get(id);
            if (item == null) {
                if (cart.size() >= OrderState.MAX_LINES) {
                    notifyUser(getString(R.string.wr_basket_limit, OrderState.MAX_LINES));
                    return;
                }
                cart.put(id, new CartItem(product, 1));
            } else if (item.quantity < maxStock) {
                item.quantity++;
            }
            updateProductCardState(card, id, maxStock, true);
            updateCartBar();
        });

        card.btnIncrement.setOnClickListener(v -> {
            CartItem item = cart.get(id);
            if (item != null && item.quantity < maxStock && cart.size() <= OrderState.MAX_LINES) {
                item.quantity++;
                updateProductCardState(card, id, maxStock, true);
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
                updateProductCardState(card, id, maxStock, true);
                updateCartBar();
            }
        });

        row.addView(card.getRoot(), params);
    }

    private void updateProductCardState(ItemCustomerProductCardBinding card, String productId,
                                        long maxStock, boolean animate) {
        CartItem item = cart.get(productId);
        int qty = item == null ? 0 : item.quantity;
        boolean stepperWasVisible = card.stepperContainer.getVisibility() == View.VISIBLE;
        showSection(card.btnAddProduct, qty == 0, animate, 0);
        showSection(card.stepperContainer, qty > 0, animate, 0);
        if (qty > 0) {
            card.stepperQuantity.setText(String.valueOf(qty));
            card.btnIncrement.setEnabled(qty < maxStock);
            if (animate && stepperWasVisible) DashboardMotion.emphasize(card.stepperQuantity);
        } else {
            card.btnAddProduct.setEnabled(maxStock > 0);
            DashboardMotion.reset(card.stepperQuantity);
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
            String count = String.valueOf(totalQuantity);
            boolean countChanged = !TextUtils.equals(binding.cartItemsBadge.getText(), count);
            boolean barWasVisible = binding.customerCartBar.getVisibility() == View.VISIBLE;
            binding.cartItemsBadge.setText(count);
            binding.cartItemsBadge.setContentDescription(getResources().getQuantityString(
                    R.plurals.wr_basket_items, totalQuantity, totalQuantity));
            binding.cartTotalPrice.setText(WorkflowUi.money(totalCents));
            showSection(binding.customerCartBar, true, true, 0);
            if (barWasVisible && countChanged) DashboardMotion.emphasize(binding.cartItemsBadge);
        } else {
            showSection(binding.customerCartBar, false, false, 0);
            DashboardMotion.reset(binding.cartItemsBadge);
        }
    }

    private void openCheckout() {
        if (account == null) {
            editCustomerProfile();
            return;
        }

        if (cart.isEmpty()) {
            notifyUser(getString(R.string.wr_basket_empty));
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
                showSection(dialogBinding.addressInputLayout, delivery, true, 0);
            }
        });

        DocumentReference draft = requests.newRequest();
        AlertDialog dialog = showDialog(new MaterialAlertDialogBuilder(requireContext())
                .setTitle(R.string.wr_cart_title)
                .setView(dialogBinding.getRoot())
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(R.string.customer_submit_order, null));
        Button submitOrder = dialog.getButton(AlertDialog.BUTTON_POSITIVE);
        Button cancel = dialog.getButton(AlertDialog.BUTTON_NEGATIVE);

        List<CartItem> basket = new ArrayList<>(cart.values());
        basket.sort(Comparator.comparing(item -> text(item.product, "name"), String.CASE_INSENSITIVE_ORDER));
        for (CartItem item : basket) addCheckoutLine(dialogBinding, item, submitOrder);
        updateCheckoutTotals(dialogBinding);

        submitOrder.setOnClickListener(v -> {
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

            submitOrder.setEnabled(false);
            submitOrder.setText(R.string.wr_submitting_order);
            dialog.setCancelable(false);
            cancel.setEnabled(false);
            requests.submit(draft, account, selectedType, isDelivery ? address : "", paymentMethod,
                    items, totalCents).addOnCompleteListener(result -> {
                if (binding == null || activeDialog != dialog) return;
                if (result.isSuccessful()) {
                    cart.clear();
                    renderCatalog();
                    dialog.dismiss();
                    notifyUser(getString(R.string.customer_submit_success));
                } else {
                    submitOrder.setEnabled(!cart.isEmpty());
                    submitOrder.setText(R.string.customer_submit_order);
                    cancel.setEnabled(true);
                    dialog.setCancelable(true);
                    notifyUser(WorkflowUi.error(result.getException()));
                }
            });
        });
    }

    private void addCheckoutLine(DialogCustomerCheckoutBinding checkout, CartItem item, Button submitOrder) {
        ItemCheckoutLineBinding line = ItemCheckoutLineBinding.inflate(
                getLayoutInflater(), checkout.checkoutItemsList, false);
        String id = item.product.getId();
        String name = text(item.product, "name");
        long price = OrderRepository.number(item.product, "priceCents");
        long stock = OrderRepository.number(item.product, "quantity");

        line.checkoutItemName.setText(name);
        line.checkoutItemUnitPrice.setText(getString(R.string.wr_unit_price, WorkflowUi.money(price)));
        line.btnCheckoutPlus.setContentDescription(getString(R.string.wr_add_one, name));
        line.btnCheckoutMinus.setContentDescription(getString(R.string.wr_remove_one, name));

        Runnable updateLine = () -> {
            line.checkoutItemQty.setText(String.valueOf(item.quantity));
            line.checkoutItemSubtotal.setText(WorkflowUi.money(price * item.quantity));
            line.btnCheckoutPlus.setEnabled(item.quantity < stock);
        };
        line.btnCheckoutPlus.setOnClickListener(view -> {
            if (!submitOrder.isEnabled() || item.quantity >= stock
                    || cart.size() > OrderState.MAX_LINES) return;
            item.quantity++;
            updateLine.run();
            DashboardMotion.emphasize(line.checkoutItemQty);
            updateCheckoutTotals(checkout);
            renderCatalog();
        });
        line.btnCheckoutMinus.setOnClickListener(view -> {
            if (!submitOrder.isEnabled()) return;
            item.quantity--;
            if (item.quantity == 0) {
                cart.remove(id);
                checkout.checkoutItemsList.removeView(line.getRoot());
            } else {
                updateLine.run();
                DashboardMotion.emphasize(line.checkoutItemQty);
            }
            updateCheckoutTotals(checkout);
            renderCatalog();
            if (cart.isEmpty() && activeDialog != null) activeDialog.dismiss();
        });

        updateLine.run();
        checkout.checkoutItemsList.addView(line.getRoot());
    }

    private void updateCheckoutTotals(DialogCustomerCheckoutBinding checkout) {
        long total = 0;
        for (CartItem item : cart.values()) {
            total += item.quantity * OrderRepository.number(item.product, "priceCents");
        }
        String amount = WorkflowUi.money(total);
        checkout.checkoutSubtotal.setText(amount);
        checkout.checkoutTotal.setText(amount);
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
        Snackbar snackbar = Snackbar.make(anchor == null ? binding.getRoot() : anchor,
                message, Snackbar.LENGTH_LONG);
        if (anchor == null && binding.customerCartBar.getVisibility() == View.VISIBLE) {
            snackbar.setAnchorView(binding.customerCartBar);
        }
        snackbar.show();
    }
}
