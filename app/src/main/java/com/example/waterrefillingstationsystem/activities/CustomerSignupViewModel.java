package com.example.waterrefillingstationsystem.activities;

import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;
import androidx.lifecycle.ViewModel;

import com.example.waterrefillingstationsystem.repositories.CustomerOrderRepository;
import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseUser;

/** Keeps the credential and profile writes together across Activity recreation. */
public final class CustomerSignupViewModel extends ViewModel {
    public enum Phase {
        IDLE, CREATING_ACCOUNT, SAVING_PROFILE, ACCOUNT_FAILED, PROFILE_FAILED, COMPLETE
    }

    public static final class State {
        final Phase phase;
        final Exception error;

        State(Phase phase, Exception error) {
            this.phase = phase;
            this.error = error;
        }

        boolean busy() {
            return phase == Phase.CREATING_ACCOUNT || phase == Phase.SAVING_PROFILE;
        }
    }

    private final FirebaseAuth auth = FirebaseAuth.getInstance();
    private final CustomerOrderRepository customers = new CustomerOrderRepository();
    private final MutableLiveData<State> state = new MutableLiveData<>(new State(Phase.IDLE, null));
    private String pendingUid;

    LiveData<State> states() {
        return state;
    }

    boolean needsProfile() {
        return pendingUid != null;
    }

    boolean handlesSignIn() {
        State current = state.getValue();
        return needsProfile() || (current != null && current.phase == Phase.CREATING_ACCOUNT);
    }

    void createAccount(String email, String password, String name, String phone) {
        if (isBusy() || needsProfile()) return;

        publish(Phase.CREATING_ACCOUNT, null);
        auth.createUserWithEmailAndPassword(email, password).addOnCompleteListener(task -> {
            if (!task.isSuccessful()) {
                publish(Phase.ACCOUNT_FAILED, task.getException());
                return;
            }
            FirebaseUser user = task.getResult().getUser();
            if (user == null) {
                publish(Phase.ACCOUNT_FAILED, null);
                return;
            }
            pendingUid = user.getUid();
            saveProfile(name, phone);
        });
    }

    void retryProfile(String name, String phone) {
        if (needsProfile() && !isBusy()) saveProfile(name, phone);
    }

    void leaveSignup() {
        if (isBusy()) return;
        FirebaseUser current = auth.getCurrentUser();
        if (current != null && current.getUid().equals(pendingUid)) auth.signOut();
        pendingUid = null;
        publish(Phase.IDLE, null);
    }

    private boolean isBusy() {
        State current = state.getValue();
        return current != null && current.busy();
    }

    private void saveProfile(String name, String phone) {
        FirebaseUser current = auth.getCurrentUser();
        if (current == null || !current.getUid().equals(pendingUid)) {
            pendingUid = null;
            publish(Phase.ACCOUNT_FAILED, null);
            return;
        }
        publish(Phase.SAVING_PROFILE, null);
        customers.createAccount(current.getUid(), name, phone).addOnCompleteListener(task -> {
            if (task.isSuccessful()) {
                pendingUid = null;
                publish(Phase.COMPLETE, null);
            } else {
                publish(Phase.PROFILE_FAILED, task.getException());
            }
        });
    }

    private void publish(Phase phase, Exception error) {
        state.setValue(new State(phase, error));
    }
}
