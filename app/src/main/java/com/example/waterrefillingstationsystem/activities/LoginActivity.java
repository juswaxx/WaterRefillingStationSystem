package com.example.waterrefillingstationsystem.activities;

import android.content.Intent;
import android.os.Build;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.util.Patterns;
import android.view.View;
import android.view.inputmethod.EditorInfo;

import androidx.activity.EdgeToEdge;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.splashscreen.SplashScreen;
import androidx.core.view.ViewCompat;
import androidx.lifecycle.ViewModelProvider;

import com.example.waterrefillingstationsystem.R;
import com.example.waterrefillingstationsystem.databinding.ActivityLoginBinding;
import com.example.waterrefillingstationsystem.repositories.SessionRepository;
import com.example.waterrefillingstationsystem.utils.CustomerSignupInput;
import com.example.waterrefillingstationsystem.utils.Ui;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.textfield.TextInputEditText;
import com.google.android.material.textfield.TextInputLayout;
import com.google.firebase.FirebaseApp;
import com.google.firebase.FirebaseNetworkException;
import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseAuthInvalidUserException;
import com.google.firebase.auth.FirebaseAuthWeakPasswordException;
import com.google.firebase.firestore.FirebaseFirestoreException;

public final class LoginActivity extends AppCompatActivity {
    private static final String SIGNUP_FORM = "customerSignupForm";
    private ActivityLoginBinding binding;
    private SessionRepository sessions;
    private CustomerSignupViewModel signup;
    private FirebaseAuth.AuthStateListener authEvents;
    private boolean registrationForm;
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
        signup = new ViewModelProvider(this).get(CustomerSignupViewModel.class);
        registrationForm = signup.handlesSignIn()
                || (savedInstanceState != null && savedInstanceState.getBoolean(SIGNUP_FORM));
        ViewCompat.setAccessibilityHeading(binding.loginTitle, true);
        authEvents = auth -> {
            if (auth.getCurrentUser() != null && !signup.handlesSignIn()) openHome();
        };

        binding.signIn.setOnClickListener(view -> submitForm());
        binding.customerRegister.setOnClickListener(view -> switchForm());
        binding.forgot.setOnClickListener(view -> reset());
        binding.password.setOnEditorActionListener((view, action, event) -> {
            if (registrationForm && action == EditorInfo.IME_ACTION_NEXT) {
                binding.confirmPassword.requestFocus();
                return true;
            }
            if (action != EditorInfo.IME_ACTION_DONE || registrationForm) return false;
            signIn();
            return true;
        });
        binding.confirmPassword.setOnEditorActionListener((view, action, event) -> {
            if (action != EditorInfo.IME_ACTION_DONE) return false;
            registerCustomer();
            return true;
        });

        binding.email.addTextChangedListener(clearError(binding.emailField));
        binding.password.addTextChangedListener(clearError(binding.passwordField, binding.confirmPasswordField));
        binding.confirmPassword.addTextChangedListener(clearError(binding.confirmPasswordField));
        binding.customerName.addTextChangedListener(clearError(binding.customerNameField));
        binding.customerPhone.addTextChangedListener(clearError(binding.customerPhoneField));
        renderForm();
        signup.states().observe(this, this::showSignupState);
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

    @Override
    protected void onSaveInstanceState(Bundle outState) {
        outState.putBoolean(SIGNUP_FORM, registrationForm);
        super.onSaveInstanceState(outState);
    }

    private void openHome() {
        if (navigating || isFinishing() || isDestroyed()) return;
        navigating = true;
        startActivity(new Intent(this, MainActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP));
        finish();
    }

    private TextWatcher clearError(TextInputLayout... fields) {
        return new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) { }
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {
                for (TextInputLayout field : fields) field.setError(null);
                binding.message.setVisibility(View.GONE);
            }
            @Override public void afterTextChanged(Editable value) { }
        };
    }

    private String validatedEmail() {
        String email = input(binding.email).trim();
        if (email.length() > 254 || !Patterns.EMAIL_ADDRESS.matcher(email).matches()) {
            binding.emailField.setError(getString(R.string.email_invalid));
            binding.email.requestFocus();
            return null;
        }
        return email;
    }

    private void submitForm() {
        if (registrationForm) registerCustomer();
        else signIn();
    }

    private void switchForm() {
        if (busy || navigating) return;
        registrationForm = !registrationForm;
        if (!registrationForm) signup.leaveSignup();
        binding.password.setText(null);
        binding.confirmPassword.setText(null);
        binding.emailField.setError(null);
        binding.customerNameField.setError(null);
        binding.customerPhoneField.setError(null);
        binding.message.setVisibility(View.GONE);
        renderForm();
        if (registrationForm) binding.customerName.requestFocus();
        else binding.email.requestFocus();
    }

    private void signIn() {
        if (busy || navigating) return;
        String email = validatedEmail();
        if (email == null) return;
        String password = input(binding.password);
        if (password.length() < 6) {
            fieldError(binding.passwordField, binding.password, R.string.password_invalid);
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

    private void registerCustomer() {
        if (busy || navigating || !registrationForm) return;
        String name = input(binding.customerName).trim();
        String phone = input(binding.customerPhone).trim();
        if (!CustomerSignupInput.validName(name)) {
            fieldError(binding.customerNameField, binding.customerName, R.string.catalog_invalid_name);
            return;
        }
        if (!CustomerSignupInput.validPhone(phone)) {
            fieldError(binding.customerPhoneField, binding.customerPhone, R.string.catalog_invalid_phone);
            return;
        }

        if (signup.needsProfile()) {
            signup.retryProfile(name, phone);
            return;
        }
        String email = validatedEmail();
        if (email == null) return;
        String password = input(binding.password);
        int passwordError = CustomerSignupInput.passwordError(password, input(binding.confirmPassword));
        if (passwordError != 0) {
            if (passwordError == R.string.customer_password_mismatch) {
                fieldError(binding.confirmPasswordField, binding.confirmPassword, passwordError);
            } else {
                fieldError(binding.passwordField, binding.password, passwordError);
            }
            return;
        }
        signup.createAccount(email, password, name, phone);
    }

    private void showSignupState(CustomerSignupViewModel.State state) {
        if (!registrationForm || state.phase == CustomerSignupViewModel.Phase.IDLE) return;
        setBusy(state.busy());
        switch (state.phase) {
            case CREATING_ACCOUNT:
                binding.signIn.setText(R.string.customer_creating_account);
                break;
            case SAVING_PROFILE:
                binding.signIn.setText(R.string.customer_saving_profile);
                binding.password.setText(null);
                binding.confirmPassword.setText(null);
                break;
            case ACCOUNT_FAILED:
                int fallback = state.error instanceof FirebaseAuthWeakPasswordException
                        ? R.string.customer_password_weak : R.string.customer_register_failed;
                showMessage(state.error instanceof FirebaseNetworkException
                        ? Ui.error(state.error, getString(fallback)) : getString(fallback));
                break;
            case PROFILE_FAILED:
                boolean unavailable = state.error instanceof FirebaseFirestoreException
                        && ((FirebaseFirestoreException) state.error).getCode()
                        == FirebaseFirestoreException.Code.PERMISSION_DENIED;
                showMessage(getString(unavailable ? R.string.customer_signup_profile_unavailable
                        : R.string.customer_signup_profile_failed));
                break;
            case COMPLETE:
                openHome();
                break;
            default:
                break;
        }
    }

    private static String input(TextInputEditText field) {
        Editable content = field.getText();
        return content == null ? "" : content.toString();
    }

    private void fieldError(TextInputLayout layout, TextInputEditText field, int message) {
        layout.setError(getString(message));
        field.requestFocus();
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
        renderForm();
        if (value) binding.message.setVisibility(View.GONE);
    }

    private void renderForm() {
        boolean profileOnly = registrationForm && signup.needsProfile();
        binding.loginTitle.setText(profileOnly ? R.string.customer_complete_profile
                : registrationForm ? R.string.customer_register : R.string.login_title);
        binding.loginDescription.setText(profileOnly ? R.string.customer_profile_help
                : registrationForm ? R.string.customer_signup_description : R.string.wr_login_description);
        binding.customerNameField.setVisibility(registrationForm ? View.VISIBLE : View.GONE);
        binding.customerPhoneField.setVisibility(registrationForm ? View.VISIBLE : View.GONE);
        binding.emailField.setEnabled(!busy && !profileOnly);
        binding.passwordField.setVisibility(profileOnly ? View.GONE : View.VISIBLE);
        binding.confirmPasswordField.setVisibility(registrationForm && !profileOnly ? View.VISIBLE : View.GONE);
        binding.password.setImeOptions(registrationForm ? EditorInfo.IME_ACTION_NEXT : EditorInfo.IME_ACTION_DONE);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            binding.password.setAutofillHints(registrationForm ? "newPassword" : "password");
        }
        binding.forgot.setVisibility(registrationForm ? View.GONE : View.VISIBLE);
        binding.forgot.setEnabled(!busy);
        binding.signIn.setText(profileOnly ? R.string.customer_retry_profile
                : registrationForm ? R.string.customer_register : R.string.sign_in);
        binding.customerRegister.setText(profileOnly ? R.string.customer_switch_account
                : registrationForm ? R.string.customer_existing_account : R.string.customer_register);
        binding.customerNameField.setEnabled(!busy);
        binding.customerPhoneField.setEnabled(!busy);
        binding.passwordField.setEnabled(!busy);
        binding.confirmPasswordField.setEnabled(!busy);
        binding.signIn.setEnabled(!busy);
        binding.customerRegister.setEnabled(!busy);
        binding.progress.setVisibility(busy ? View.VISIBLE : View.GONE);
    }

    private void showMessage(String message) {
        binding.message.setText(message);
        binding.message.setVisibility(View.VISIBLE);
    }
}
