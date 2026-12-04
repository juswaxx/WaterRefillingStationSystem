package com.example.waterrefillingstationsystem.repositories;

import com.google.android.gms.tasks.Task;
import com.google.firebase.auth.AuthResult;
import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.firestore.DocumentReference;
import com.google.firebase.firestore.FirebaseFirestore;

public final class SessionRepository {
    private final FirebaseAuth auth = FirebaseAuth.getInstance();

    public FirebaseAuth auth() {
        return auth;
    }

    public Task<AuthResult> signIn(String email, String password) {
        return auth.signInWithEmailAndPassword(email, password);
    }

    public Task<Void> resetPassword(String email) {
        return auth.sendPasswordResetEmail(email);
    }

    public DocumentReference profile(String uid) {
        return FirebaseFirestore.getInstance().collection("users").document(uid);
    }
}
