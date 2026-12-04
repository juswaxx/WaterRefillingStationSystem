package com.example.waterrefillingstationsystem.utils;

import android.content.Context;
import android.widget.ArrayAdapter;

import com.google.firebase.firestore.DocumentSnapshot;
import com.google.firebase.firestore.FirebaseFirestoreException;
import com.example.waterrefillingstationsystem.models.OrderState;

import java.math.BigDecimal;
import java.text.DateFormat;
import java.text.NumberFormat;
import java.util.Currency;
import java.util.Date;
import java.util.List;
import java.util.Locale;

public final class WorkflowUi {
    private WorkflowUi() {}

    public static ArrayAdapter<String> choices(Context context, List<String> labels) {
        ArrayAdapter<String> adapter = new ArrayAdapter<>(context,
                android.R.layout.simple_spinner_item, labels);
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        return adapter;
    }

    public static String money(long cents) {
        NumberFormat format = NumberFormat.getCurrencyInstance(Locale.forLanguageTag("en-PH"));
        format.setCurrency(Currency.getInstance("PHP"));
        return format.format(BigDecimal.valueOf(cents, 2));
    }

    public static String date(DocumentSnapshot snapshot) {
        Date value = snapshot.getDate("createdAt", DocumentSnapshot.ServerTimestampBehavior.ESTIMATE);
        return value == null ? "" : DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT)
                .format(value);
    }

    public static String label(String value) {
        return value == null || value.isEmpty() ? "" : OrderState.label(value);
    }

    public static String error(Exception error) {
        if (error instanceof FirebaseFirestoreException) {
            FirebaseFirestoreException firestore = (FirebaseFirestoreException) error;
            switch (firestore.getCode()) {
                case PERMISSION_DENIED:
                case UNAUTHENTICATED:
                    return "Your account does not have access to this operation.";
                case UNAVAILABLE:
                case DEADLINE_EXCEEDED:
                    return "Could not connect. Check your internet connection and try again.";
                case FAILED_PRECONDITION:
                    String message = firestore.getMessage();
                    if (message != null && !message.contains("http") && !message.contains("index")) {
                        return message;
                    }
                    return "The records are temporarily unavailable. Check the Firebase setup.";
                case ABORTED:
                    return "Another update is in progress. Reopen the record and try again.";
                default:
                    break;
            }
        }
        return "The operation could not be completed. Try again.";
    }
}
