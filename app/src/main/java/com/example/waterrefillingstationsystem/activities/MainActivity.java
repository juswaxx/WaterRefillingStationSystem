package com.example.waterrefillingstationsystem.activities;

import android.content.Intent;
import android.os.Bundle;
import android.view.View;

import androidx.activity.EdgeToEdge;
import androidx.activity.OnBackPressedCallback;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.view.ViewCompat;
import androidx.fragment.app.Fragment;

import com.example.waterrefillingstationsystem.R;
import com.example.waterrefillingstationsystem.databinding.ActivityMainBinding;
import com.example.waterrefillingstationsystem.fragments.CustomerOrdersFragment;
import com.example.waterrefillingstationsystem.fragments.CustomersFragment;
import com.example.waterrefillingstationsystem.fragments.DashboardFragment;
import com.example.waterrefillingstationsystem.fragments.DeliveriesFragment;
import com.example.waterrefillingstationsystem.fragments.MoreFragment;
import com.example.waterrefillingstationsystem.fragments.OrdersFragment;
import com.example.waterrefillingstationsystem.fragments.ProductsFragment;
import com.example.waterrefillingstationsystem.fragments.ReportsFragment;
import com.example.waterrefillingstationsystem.fragments.UsersFragment;
import com.example.waterrefillingstationsystem.models.UserProfile;
import com.example.waterrefillingstationsystem.repositories.SessionRepository;
import com.example.waterrefillingstationsystem.utils.DashboardMotion;
import com.example.waterrefillingstationsystem.utils.Ui;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.navigation.NavigationBarView;
import com.google.firebase.FirebaseApp;
import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseUser;
import com.google.firebase.firestore.ListenerRegistration;
import com.google.firebase.firestore.MetadataChanges;
import com.google.firebase.firestore.Source;

public final class MainActivity extends AppCompatActivity {
    private static final String DESTINATION = "destination";
    private static final String CUSTOMER_HISTORY_UID = "customerHistoryUid";

    private ActivityMainBinding binding;
    private SessionRepository sessions;
    private ListenerRegistration profileEvents;
    private FirebaseAuth.AuthStateListener authEvents;
    private UserProfile profile;
    private String customerUid;
    private String checkedUid;
    private int sessionRequest;
    private int destination = R.id.nav_dashboard;
    private int displayedPage;
    private boolean sessionReady;
    private Fragment.SavedState restoredOrderState;
    private String restoredOrderUid;
    private String restoredOrderRole;
    private String restoredCustomerHistoryUid;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        // Protected fragments are recreated only after the server confirms this session.
        super.onCreate(null);
        EdgeToEdge.enable(this);
        binding = ActivityMainBinding.inflate(getLayoutInflater());
        setContentView(binding.getRoot());
        Ui.applyWindowInsets(binding.getRoot());
        ViewCompat.setAccessibilityHeading(binding.welcomeTitle, true);
        if (savedInstanceState != null) {
            destination = savedInstanceState.getInt(DESTINATION, destination);
            restoredOrderState = savedInstanceState.getParcelable("orderState");
            restoredOrderUid = savedInstanceState.getString("orderUid");
            restoredOrderRole = savedInstanceState.getString("orderRole");
            restoredCustomerHistoryUid = savedInstanceState.getString(CUSTOMER_HISTORY_UID);
        }

        if (FirebaseApp.getApps(this).isEmpty()) {
            showWelcome();
            return;
        }
        sessions = new SessionRepository();
        authEvents = auth -> {
            FirebaseUser current = auth.getCurrentUser();
            if (current == null) {
                if (checkedUid != null) showWelcome();
            } else if (!current.getUid().equals(checkedUid)) {
                checkProfile();
            }
        };

        binding.welcomeSignIn.setOnClickListener(view -> startActivity(
                new Intent(this, LoginActivity.class).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP)));
        binding.profileRetry.setOnClickListener(view -> checkProfile());
        binding.profileSignOut.setOnClickListener(view -> confirmLogout());
        binding.toolbar.setOnMenuItemClickListener(item -> {
            if (item.getItemId() != R.id.action_sign_out) return false;
            confirmLogout();
            return true;
        });
        navigation().setOnItemSelectedListener(item -> navigate(item.getItemId()));
        getOnBackPressedDispatcher().addCallback(this, new OnBackPressedCallback(true) {
            @Override public void handleOnBackPressed() {
                if (profile != null && destination != R.id.nav_dashboard) {
                    if (destination == R.id.nav_online_requests) {
                        navigate(R.id.nav_orders);
                        return;
                    }
                    navigate(destination == R.id.nav_reports || destination == R.id.nav_users
                            || (destination == R.id.nav_deliveries && UserProfile.ADMIN.equals(role()))
                            ? R.id.nav_more : R.id.nav_dashboard);
                    return;
                }
                Fragment screen = getSupportFragmentManager().findFragmentById(R.id.content);
                if (sessionReady && customerUid != null && screen instanceof CustomerOrdersFragment
                        && ((CustomerOrdersFragment) screen).returnToShop()) return;
                finish();
            }
        });
    }

    @Override
    protected void onStart() {
        super.onStart();
        if (sessions == null) return;
        sessions.auth().addAuthStateListener(authEvents);
        checkProfile();
    }

    @Override
    protected void onStop() {
        sessionRequest++;
        sessionReady = false;
        removeProfileListener();
        if (sessions != null) sessions.auth().removeAuthStateListener(authEvents);
        super.onStop();
    }

    @Override
    protected void onSaveInstanceState(Bundle state) {
        state.putInt(DESTINATION, destination);
        Fragment orderScreen = getSupportFragmentManager().findFragmentById(R.id.content);
        if (profile != null && orderScreen instanceof OrdersFragment) {
            state.putParcelable("orderState",
                    getSupportFragmentManager().saveFragmentInstanceState(orderScreen));
            state.putString("orderUid", uid());
            state.putString("orderRole", role());
        }
        if (customerUid != null && orderScreen instanceof CustomerOrdersFragment
                && ((CustomerOrdersFragment) orderScreen).isShowingOrderHistory()) {
            state.putString(CUSTOMER_HISTORY_UID, customerUid);
        }
        super.onSaveInstanceState(state);
    }

    public String role() { return profile == null ? "" : profile.role; }
    public String uid() { return profile == null ? (customerUid == null ? "" : customerUid) : profile.uid; }
    public String profileName() { return profile == null ? "" : profile.name; }
    public boolean isSessionReady() { return sessionReady; }

    private void checkProfile() {
        if (isFinishing() || getSupportFragmentManager().isStateSaved()) return;
        FirebaseUser current = sessions.auth().getCurrentUser();
        if (current == null) {
            showWelcome();
            return;
        }

        removeProfileListener();
        checkedUid = current.getUid();
        int request = ++sessionRequest;
        showGate(getString(R.string.profile_loading), true, false);
        sessions.profile(checkedUid).get(Source.SERVER).addOnCompleteListener(task -> {
            if (request != sessionRequest || isFinishing() || isDestroyed()) return;
            if (!task.isSuccessful()) {
                lock(Ui.error(task.getException(), getString(R.string.profile_failed)));
                return;
            }
            if (task.getResult().exists()) {
                applyProfile(UserProfile.authorized(task.getResult()));
            } else {
                showCustomerHome(current.getUid());
            }

            // A live role change immediately rebuilds the navigation and discards the old screen.
            profileEvents = sessions.profile(checkedUid).addSnapshotListener(MetadataChanges.INCLUDE,
                    (snapshot, error) -> {
                        if (request != sessionRequest || isFinishing()) return;
                        if (error != null) {
                            lock(Ui.error(error, getString(R.string.profile_failed)));
                        } else if (snapshot != null && !snapshot.getMetadata().isFromCache()
                                && !snapshot.getMetadata().hasPendingWrites()) {
                            if (snapshot.exists()) {
                                applyProfile(UserProfile.authorized(snapshot));
                            } else if (profile != null) {
                                lock(getString(R.string.profile_denied));
                            }
                        }
                    });
        });
    }

    private void showCustomerHome(String uid) {
        boolean changed = !uid.equals(customerUid) || displayedPage != R.id.nav_customer_orders;
        profile = null;
        customerUid = uid;
        destination = R.id.nav_customer_orders;
        displayedPage = R.id.nav_customer_orders;
        binding.accessGate.setVisibility(View.GONE);
        binding.content.setVisibility(View.VISIBLE);
        navigation().setVisibility(View.GONE);
        binding.toolbar.getMenu().findItem(R.id.action_sign_out).setVisible(true);
        binding.toolbar.setTitle(R.string.app_name);
        binding.toolbar.setSubtitle(R.string.customer_role);
        sessionReady = true;
        if (changed) {
            CustomerOrdersFragment customerHome = CustomerOrdersFragment.newCustomerHome(
                    uid.equals(restoredCustomerHistoryUid));
            restoredCustomerHistoryUid = null;
            getSupportFragmentManager().beginTransaction().setReorderingAllowed(true)
                    .setCustomAnimations(dashboardPageEnter(), 0)
                    .replace(R.id.content, customerHome).commitNow();
        }
        getSupportFragmentManager().setFragmentResult("stationSessionReady", new Bundle());
    }

    private void applyProfile(UserProfile next) {
        if (next == null) {
            lock(getString(R.string.profile_denied));
            return;
        }

        boolean changed = profile == null || !profile.role.equals(next.role)
                || !profile.uid.equals(next.uid);
        customerUid = null;
        profile = next;
        if (changed) {
            displayedPage = 0;
            navigation().getMenu().clear();
            int menu;
            switch (role()) {
                case UserProfile.ADMIN: menu = R.menu.wr_admin_navigation; break;
                case UserProfile.STAFF: menu = R.menu.wr_staff_navigation; break;
                default: menu = R.menu.wr_delivery_navigation;
            }
            navigation().inflateMenu(menu);
        }
        binding.accessGate.setVisibility(View.GONE);
        binding.content.setVisibility(View.VISIBLE);
        navigation().setVisibility(View.VISIBLE);
        binding.toolbar.getMenu().findItem(R.id.action_sign_out).setVisible(true);
        binding.toolbar.setSubtitle(next.roleLabel());
        boolean unlocked = !sessionReady || changed;
        sessionReady = true;
        navigate(isAllowed(destination) ? destination : R.id.nav_dashboard);
        if (unlocked) getSupportFragmentManager().setFragmentResult("stationSessionReady", new Bundle());
    }

    private void lock(String message) {
        showGate(message, false, true);
        clearProfile();
    }

    private void clearProfile() {
        profile = null;
        customerUid = null;
        displayedPage = 0;
        Fragment previous = getSupportFragmentManager().findFragmentById(R.id.content);
        if (previous != null && !getSupportFragmentManager().isStateSaved()) {
            getSupportFragmentManager().beginTransaction().remove(previous).commitNow();
        }
    }

    private void showGate(String message, boolean loading, boolean retry) {
        if (sessionReady) {
            sessionReady = false;
            getSupportFragmentManager().setFragmentResult("stationSessionLocked", new Bundle());
        }
        binding.toolbar.setTitle(R.string.app_name);
        binding.toolbar.setSubtitle(null);
        binding.toolbar.getMenu().findItem(R.id.action_sign_out).setVisible(false);
        binding.content.setVisibility(View.GONE);
        navigation().setVisibility(View.GONE);
        binding.accessGate.setVisibility(View.VISIBLE);
        binding.welcomeTitle.setText(R.string.wr_access_unavailable);
        binding.welcomeTitle.setVisibility(retry ? View.VISIBLE : View.GONE);
        binding.welcomeSignIn.setVisibility(View.GONE);
        binding.profileProgress.setVisibility(loading ? View.VISIBLE : View.GONE);
        binding.profileRetry.setVisibility(retry ? View.VISIBLE : View.GONE);
        binding.profileSignOut.setVisibility(retry ? View.VISIBLE : View.GONE);
        binding.profileMessage.setText(message);
    }

    private NavigationBarView navigation() {
        return getResources().getBoolean(R.bool.wr_use_navigation_rail)
                ? binding.navigationRail : binding.bottomNavigation;
    }

    private boolean isAllowed(int page) {
        return UserProfile.canOpen(role(), page);
    }

    public boolean navigate(int page) {
        return navigate(page, false);
    }

    public void openNewOrder() {
        navigate(R.id.nav_orders, true);
    }

    private boolean navigate(int page, boolean openCreate) {
        if (!sessionReady || !isAllowed(page) || getSupportFragmentManager().isStateSaved()) return false;
        destination = page;
        if (displayedPage != page || openCreate) {
            Fragment fragment;
            if (page == R.id.nav_orders) {
                fragment = new OrdersFragment();
                if (openCreate) {
                    Bundle arguments = new Bundle();
                    arguments.putBoolean("openCreate", true);
                    fragment.setArguments(arguments);
                } else if (restoredOrderState != null && uid().equals(restoredOrderUid)
                        && role().equals(restoredOrderRole)) {
                    fragment.setInitialSavedState(restoredOrderState);
                }
            } else if (page == R.id.nav_online_requests) {
                fragment = new CustomerOrdersFragment();
            } else if (page == R.id.nav_customers) {
                fragment = new CustomersFragment();
            } else if (page == R.id.nav_products) {
                fragment = new ProductsFragment();
            } else if (page == R.id.nav_deliveries) {
                fragment = new DeliveriesFragment();
            } else if (page == R.id.nav_reports) {
                fragment = new ReportsFragment();
            } else if (page == R.id.nav_users) {
                fragment = new UsersFragment();
            } else if (page == R.id.nav_more) {
                fragment = new MoreFragment();
            } else {
                fragment = new DashboardFragment();
            }
            restoredOrderState = null;
            getSupportFragmentManager().beginTransaction()
                    .setReorderingAllowed(true).setCustomAnimations(pageEnter(page), 0)
                    .replace(R.id.content, fragment).commitNow();
            displayedPage = page;
        }
        binding.toolbar.setTitle(pageTitle(page));
        int menuPage = page == R.id.nav_online_requests ? R.id.nav_orders
                : navigation().getMenu().findItem(page) == null ? R.id.nav_more : page;
        if (navigation().getMenu().findItem(menuPage) != null) {
            navigation().getMenu().findItem(menuPage).setChecked(true);
        }
        return true;
    }

    private int pageEnter(int page) {
        if (!UserProfile.ADMIN.equals(role())) return R.anim.wr_page_enter;
        return page == R.id.nav_dashboard ? 0 : dashboardPageEnter();
    }

    private int dashboardPageEnter() {
        return DashboardMotion.isEnabled(this) ? R.animator.wr_dashboard_page_enter : 0;
    }

    private int pageTitle(int page) {
        if (page == R.id.nav_dashboard) return R.string.dashboard_title;
        if (page == R.id.nav_orders) return R.string.nav_orders;
        if (page == R.id.nav_online_requests) return R.string.online_requests;
        if (page == R.id.nav_customers) return R.string.nav_customers;
        if (page == R.id.nav_products) return R.string.nav_products;
        if (page == R.id.nav_deliveries) return R.string.nav_deliveries;
        if (page == R.id.nav_reports) return R.string.nav_reports;
        if (page == R.id.nav_users) return R.string.nav_users;
        return R.string.nav_more;
    }

    private void confirmLogout() {
        if (sessions == null) return;
        new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.sign_out)
                .setMessage(R.string.logout_message)
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(R.string.sign_out, (dialog, which) -> {
                    sessions.auth().signOut();
                    showWelcome();
                })
                .show();
    }

    private void showWelcome() {
        sessionRequest++;
        removeProfileListener();
        checkedUid = null;
        destination = R.id.nav_dashboard;
        restoredOrderState = null;
        restoredCustomerHistoryUid = null;

        boolean canSignIn = sessions != null;
        int message = canSignIn ? R.string.wr_welcome_description : R.string.firebase_setup_needed;
        showGate(getString(message), false, false);
        clearProfile();
        binding.welcomeTitle.setText(R.string.wr_welcome_title);
        binding.welcomeTitle.setVisibility(View.VISIBLE);
        binding.welcomeSignIn.setVisibility(canSignIn ? View.VISIBLE : View.GONE);
    }

    private void removeProfileListener() {
        if (profileEvents != null) {
            profileEvents.remove();
            profileEvents = null;
        }
    }
}
