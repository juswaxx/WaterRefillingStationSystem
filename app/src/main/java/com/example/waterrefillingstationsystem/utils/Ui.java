package com.example.waterrefillingstationsystem.utils;

import android.content.res.ColorStateList;
import android.view.View;
import android.widget.TextView;

import androidx.annotation.ColorRes;
import androidx.core.content.ContextCompat;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;

import com.example.waterrefillingstationsystem.R;
import com.google.firebase.FirebaseNetworkException;
import com.google.firebase.auth.FirebaseAuthInvalidCredentialsException;
import com.google.firebase.auth.FirebaseAuthInvalidUserException;
import com.google.firebase.auth.FirebaseAuthException;
import com.google.firebase.firestore.FirebaseFirestoreException;

public final class Ui {
    private Ui() { }

    public static void applyWindowInsets(View root) {
        int left = root.getPaddingLeft();
        int top = root.getPaddingTop();
        int right = root.getPaddingRight();
        int bottom = root.getPaddingBottom();
        ViewCompat.setOnApplyWindowInsetsListener(root, (view, insets) -> {
            Insets safe = insets.getInsets(WindowInsetsCompat.Type.systemBars()
                    | WindowInsetsCompat.Type.displayCutout() | WindowInsetsCompat.Type.ime());
            view.setPadding(left + safe.left, top + safe.top, right + safe.right, bottom + safe.bottom);
            return WindowInsetsCompat.CONSUMED;
        });
        ViewCompat.requestApplyInsets(root);
    }

    public static void setStatusColors(TextView badge, @ColorRes int background, @ColorRes int foreground) {
        badge.setBackgroundResource(R.drawable.bg_workflow_chip);
        badge.setBackgroundTintList(ColorStateList.valueOf(ContextCompat.getColor(badge.getContext(), background)));
        badge.setTextColor(ContextCompat.getColor(badge.getContext(), foreground));
    }

    public static String error(Exception error, String fallback) {
        if (error instanceof FirebaseNetworkException) {
            return "No network connection. Check your connection and try again.";
        }
        if (error instanceof FirebaseAuthInvalidUserException
                && "ERROR_USER_DISABLED".equals(((FirebaseAuthException) error).getErrorCode())) {
            return "This account is disabled. Contact your station administrator.";
        }
        if (error instanceof FirebaseAuthInvalidCredentialsException
                || error instanceof FirebaseAuthInvalidUserException) {
            return "The email address or password is incorrect.";
        }
        if (error instanceof FirebaseFirestoreException) {
            switch (((FirebaseFirestoreException) error).getCode()) {
                case UNAVAILABLE:
                case DEADLINE_EXCEEDED:
                    return "The station database is unreachable. Check your connection and try again.";
                case PERMISSION_DENIED:
                    return "Your account does not have access to this information.";
                default:
                    break;
            }
        }
        return fallback;
    }
}
