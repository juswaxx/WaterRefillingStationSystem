package com.example.waterrefillingstationsystem.models;

import com.example.waterrefillingstationsystem.R;

import org.junit.Test;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public final class UserProfileNavigationTest {
    @Test
    public void administratorCanOpenEveryStationPage() {
        for (int page : new int[]{R.id.nav_dashboard, R.id.nav_orders, R.id.nav_customers,
                R.id.nav_products, R.id.nav_deliveries, R.id.nav_online_requests, R.id.nav_reports,
                R.id.nav_users, R.id.nav_more}) {
            assertTrue(UserProfile.canOpen(UserProfile.ADMIN, page));
        }
    }

    @Test
    public void staffCanOpenOperationalPagesOnly() {
        for (int page : new int[]{R.id.nav_dashboard, R.id.nav_orders, R.id.nav_customers,
                R.id.nav_products, R.id.nav_deliveries, R.id.nav_online_requests}) {
            assertTrue(UserProfile.canOpen(UserProfile.STAFF, page));
        }
        for (int page : new int[]{R.id.nav_reports, R.id.nav_users, R.id.nav_more}) {
            assertFalse(UserProfile.canOpen(UserProfile.STAFF, page));
        }
    }

    @Test
    public void deliveryPersonnelCanOpenDashboardAndDeliveriesOnly() {
        assertTrue(UserProfile.canOpen(UserProfile.DELIVERY, R.id.nav_dashboard));
        assertTrue(UserProfile.canOpen(UserProfile.DELIVERY, R.id.nav_deliveries));
        for (int page : new int[]{R.id.nav_orders, R.id.nav_customers, R.id.nav_products,
                R.id.nav_online_requests, R.id.nav_reports, R.id.nav_users, R.id.nav_more}) {
            assertFalse(UserProfile.canOpen(UserProfile.DELIVERY, page));
        }
    }

    @Test
    public void anUnknownRoleCannotOpenProtectedPages() {
        for (String role : new String[]{null, "", "administrator"}) {
            assertFalse(UserProfile.canOpen(role, R.id.nav_dashboard));
            assertFalse(UserProfile.canOpen(role, R.id.nav_deliveries));
            assertFalse(UserProfile.canOpen(role, R.id.nav_online_requests));
        }
    }
}
