package com.example.waterrefillingstationsystem.activities;

import android.content.Intent;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.util.Patterns;
import android.view.View;
import android.view.inputmethod.EditorInfo;

import androidx.activity.EdgeToEdge;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.splashscreen.SplashScreen;

import com.example.waterrefillingstationsystem.R;
import com.example.waterrefillingstationsystem.databinding.ActivityLoginBinding;
import com.example.waterrefillingstationsystem.repositories.SessionRepository;
import com.example.waterrefillingstationsystem.utils.Ui;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.firebase.FirebaseApp;
import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseAuthInvalidUserException;

public final class LoginActivity extends AppCompatActivity {
    private ActivityLoginBinding binding;
    private SessionRepository sessions;
    private FirebaseAuth.AuthStateListener authEvents;
    private boolean busy;
    private boolean navigating;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        SplashScreen.installSplashScreen(this);
        super.onCreate(savedInstanceState);
        EdgeToEdge.enable(this);
        binding = ActivityLoginBinding.inflate(getLayoutInflater());
        setContentView(binding.getRoot());
        Ui.applyWindowInsets(binding.getRoot());

        if (FirebaseApp.getApps(this).isEmpty()) {
            binding.form.setVisibility(View.GONE);
            showMessage(getString(R.string.firebase_setup_needed));
            return;
        }

        sessions = new SessionRepository();
        // Firebase emits this on process/session restoration and after a successful sign-in.
        authEvents = auth -> {
            if (auth.getCurrentUser() != null && !navigating && !isFinishing()) {
                navigating = true;
                startActivity(new Intent(this, MainActivity.class)
                        .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP));
                finish();
            }
        };

        binding.signIn.setOnClickListener(view -> signIn());
        binding.forgot.setOnClickListener(view -> reset());
        binding.password.setOnEditorActionListener((view, action, event) -> {
            if (action != EditorInfo.IME_ACTION_DONE) return false;
            signIn();
            return true;
        });

        // Editing either field clears its previous validation error.
        binding.email.addTextChangedListener(clearError(binding.emailField));
        binding.password.addTextChangedListener(clearError(binding.passwordField));
    }

    @Override
    protected void onStart() {
        super.onStart();
        if (sessions != null) sessions.auth().addAuthStateListener(authEvents);
    }

    @Override
    protected void onStop() {
        if (sessions != null) sessions.auth().removeAuthStateListener(authEvents);
        super.onStop();
    }

    private TextWatcher clearError(com.google.android.material.textfield.TextInputLayout field) {
        return new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) { }
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {
                field.setError(null);
                binding.message.setVisibility(View.GONE);
            }
            @Override public void afterTextChanged(Editable value) { }
        };
    }

    private String validatedEmail() {
        String email = binding.email.getText() == null ? "" : binding.email.getText().toString().trim();
        if (email.length() > 254 || !Patterns.EMAIL_ADDRESS.matcher(email).matches()) {
            binding.emailField.setError(getString(R.string.email_invalid));
            binding.email.requestFocus();
            return null;
        }
        return email;
    }

    private void signIn() {
        if (busy || navigating) return;
        String email = validatedEmail();
        if (email == null) return;
        String password = binding.password.getText() == null ? "" : binding.password.getText().toString();
        if (password.length() < 6) {
            binding.passwordField.setError(getString(R.string.password_invalid));
            binding.password.requestFocus();
            return;
        }
        setBusy(true);
        sessions.signIn(email, password).addOnCompleteListener(task -> {
            if (isDestroyed() || isFinishing()) return;
            setBusy(false);
            if (!task.isSuccessful()) {
                showMessage(Ui.error(task.getException(), getString(R.string.login_failed)));
            }
        });
    }

    private void reset() {
        if (busy || navigating) return;
        String email = validatedEmail();
        if (email == null) return;
        new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.reset_title)
                .setMessage(getString(R.string.reset_prompt, email))
                .setNegativeButton(android.R.string.cancel, null)
                // The positive button is the explicit confirmation event for the email request.
                .setPositiveButton(R.string.reset_send, (dialog, which) -> {
                    setBusy(true);
                    sessions.resetPassword(email).addOnCompleteListener(task -> {
                        if (isDestroyed() || isFinishing()) return;
                        setBusy(false);
                        if (task.isSuccessful() || task.getException() instanceof FirebaseAuthInvalidUserException) {
                            showMessage(getString(R.string.reset_success));
                        } else {
                            showMessage(Ui.error(task.getException(), getString(R.string.reset_failed)));
                        }
                    });
                })
                .show();
    }

    private void setBusy(boolean value) {
        busy = value;
        binding.signIn.setEnabled(!value);
        binding.forgot.setEnabled(!value);
        binding.progress.setVisibility(value ? View.VISIBLE : View.GONE);
        if (value) binding.message.setVisibility(View.GONE);
    }

    private void showMessage(String message) {
        binding.message.setText(message);
        binding.message.setVisibility(View.VISIBLE);
    }
}
