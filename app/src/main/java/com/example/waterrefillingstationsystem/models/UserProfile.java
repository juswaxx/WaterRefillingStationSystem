package com.example.waterrefillingstationsystem.models;

import com.example.waterrefillingstationsystem.R;
import com.google.firebase.firestore.DocumentSnapshot;

public final class UserProfile {
    public static final String ADMIN = "ADMIN";
    public static final String STAFF = "STAFF";
    public static final String DELIVERY = "DELIVERY";

    public final String uid;
    public final String name;
    public final String role;

    private UserProfile(String uid, String name, String role) {
        this.uid = uid;
        this.name = name;
        this.role = role;
    }

    public static UserProfile authorized(DocumentSnapshot document) {
        Object role = document.get("role");
        if (!Boolean.TRUE.equals(document.get("active"))
                || !(ADMIN.equals(role) || STAFF.equals(role) || DELIVERY.equals(role))) {
            return null;
        }
        String name = document.getString("name");
        return new UserProfile(document.getId(),
                name == null || name.trim().isEmpty() ? "Team member" : name.trim(), (String) role);
    }

    public static boolean canOpen(String role, int page) {
        boolean operator = ADMIN.equals(role) || STAFF.equals(role);
        if (page == R.id.nav_dashboard || page == R.id.nav_deliveries) {
            return operator || DELIVERY.equals(role);
        }
        if (page == R.id.nav_orders || page == R.id.nav_online_requests
                || page == R.id.nav_customers || page == R.id.nav_products) {
            return operator;
        }
        return ADMIN.equals(role)
                && (page == R.id.nav_reports || page == R.id.nav_users || page == R.id.nav_more);
    }

    public String roleLabel() {
        switch (role) {
            case ADMIN: return "Administrator";
            case STAFF: return "Staff";
            default: return "Delivery personnel";
        }
    }
}
