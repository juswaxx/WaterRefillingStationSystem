package com.example.waterrefillingstationsystem.repositories;

import android.content.Context;

import com.google.android.gms.tasks.Task;
import com.google.firebase.FirebaseApp;
import com.google.firebase.auth.AuthResult;
import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.firestore.DocumentReference;
import com.google.firebase.firestore.FirebaseFirestore;

import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.CancellationException;

public final class SessionRepository {
    private final FirebaseAuth auth = FirebaseAuth.getInstance();

    public FirebaseAuth auth() {
        return auth;
    }

    public Task<AuthResult> signIn(String email, String password) {
        return auth.signInWithEmailAndPassword(email, password);
    }

    public Task<String> createEmployeeIdentity(Context context, String email) {
        // A separate Firebase app keeps the administrator's Auth session intact.
        FirebaseApp enrollmentApp = FirebaseApp.initializeApp(context.getApplicationContext(),
                FirebaseApp.getInstance().getOptions(), "employee-" + UUID.randomUUID());
        FirebaseAuth enrollmentAuth = FirebaseAuth.getInstance(enrollmentApp);
        String initialPassword = UUID.randomUUID() + "Aa!7";

        return enrollmentAuth.createUserWithEmailAndPassword(email, initialPassword).continueWith(task -> {
            try {
                if (task.isCanceled()) throw new CancellationException();
                if (!task.isSuccessful()) throw Objects.requireNonNull(task.getException());
                return Objects.requireNonNull(task.getResult().getUser()).getUid();
            } finally {
                enrollmentAuth.signOut();
                enrollmentApp.delete();
            }
        });
    }

    public Task<Void> resetPassword(String email) {
        return auth.sendPasswordResetEmail(email);
    }

    public DocumentReference profile(String uid) {
        return FirebaseFirestore.getInstance().collection("users").document(uid);
    }
}
