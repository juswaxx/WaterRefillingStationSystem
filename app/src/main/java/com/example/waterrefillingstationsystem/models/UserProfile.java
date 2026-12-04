package com.example.waterrefillingstationsystem.models;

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
        String role = document.getString("role");
        if (!Boolean.TRUE.equals(document.getBoolean("active"))
                || !(ADMIN.equals(role) || STAFF.equals(role) || DELIVERY.equals(role))) {
            return null;
        }
        String name = document.getString("name");
        return new UserProfile(document.getId(),
                name == null || name.trim().isEmpty() ? "Team member" : name.trim(), role);
    }

    public String roleLabel() {
        switch (role) {
            case ADMIN: return "Administrator";
            case STAFF: return "Staff";
            default: return "Delivery personnel";
        }
    }
}
