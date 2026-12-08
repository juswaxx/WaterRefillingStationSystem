package com.example.waterrefillingstationsystem.fragments;

import android.os.Bundle;
import android.text.InputType;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;
import androidx.fragment.app.Fragment;

import com.example.waterrefillingstationsystem.R;
import com.example.waterrefillingstationsystem.activities.MainActivity;
import com.example.waterrefillingstationsystem.databinding.FragmentMoreBinding;
import com.example.waterrefillingstationsystem.models.UserProfile;
import com.example.waterrefillingstationsystem.repositories.CatalogRepository;
import com.example.waterrefillingstationsystem.utils.CatalogForm;
import com.example.waterrefillingstationsystem.utils.Ui;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.snackbar.Snackbar;
import com.google.firebase.firestore.DocumentSnapshot;

import java.util.Objects;

public final class MoreFragment extends Fragment {
    private AlertDialog settingsDialog;

    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
                             @Nullable Bundle state) {
        FragmentMoreBinding binding = FragmentMoreBinding.inflate(inflater, container, false);
        MainActivity home = (MainActivity) requireActivity();
        binding.deliveries.setOnClickListener(view -> home.navigate(R.id.nav_deliveries));
        binding.sales.setOnClickListener(view -> home.navigate(R.id.nav_reports));
        binding.users.setOnClickListener(view -> home.navigate(R.id.nav_users));
        binding.stationSettings.setOnClickListener(view -> {
            if (!home.isSessionReady() || !UserProfile.ADMIN.equals(home.role())) return;
            CatalogRepository repository = new CatalogRepository();
            view.setEnabled(false);
            repository.stationSettings().addOnCompleteListener(task -> {
                view.setEnabled(true);
                if (getView() != binding.getRoot() || !isResumed()) return;
                if (task.isSuccessful()) {
                    editSettings(repository, task.getResult(), binding.getRoot());
                } else {
                    showError(binding.getRoot(), task.getException(), R.string.catalog_load_failed);
                }
            });
        });
        return binding.getRoot();
    }

    @Override
    public void onStop() {
        if (settingsDialog != null) settingsDialog.dismiss();
        super.onStop();
    }

    private void editSettings(CatalogRepository repository, DocumentSnapshot current, View anchor) {
        CatalogForm form = new CatalogForm(requireContext());
        CatalogForm.Field name = form.field(R.string.catalog_station_name,
                Objects.toString(current.getString("name"), getString(R.string.app_name)),
                InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_WORDS, 100);
        CatalogForm.Field phone = form.field(R.string.catalog_station_phone,
                Objects.toString(current.getString("contactPhone"), ""), InputType.TYPE_CLASS_PHONE, 25);

        AlertDialog dialog = new MaterialAlertDialogBuilder(requireContext())
                .setTitle(R.string.catalog_station_settings)
                .setView(form.view())
                .setNegativeButton(R.string.catalog_cancel, null)
                .setPositiveButton(R.string.catalog_save, null)
                .show();
        settingsDialog = dialog;
        dialog.setOnDismissListener(ignored -> settingsDialog = null);

        var save = dialog.getButton(AlertDialog.BUTTON_POSITIVE);
        save.setOnClickListener(view -> {
            boolean validName = name.validate(value -> value.length() >= 2, R.string.catalog_invalid_name);
            boolean validPhone = phone.validate(value -> value.isEmpty()
                    || value.matches("^[+]?(?:[() .-]*[0-9]){7,15}[() .-]*$"), R.string.catalog_invalid_phone);
            if (!validName || !validPhone) return;
            save.setEnabled(false);
            repository.saveStationSettings(name.value(), phone.value()).addOnCompleteListener(task -> {
                if (getView() != anchor || settingsDialog != dialog) return;
                if (task.isSuccessful()) {
                    dialog.dismiss();
                    Snackbar.make(anchor, R.string.catalog_changes_saved, Snackbar.LENGTH_SHORT).show();
                } else {
                    save.setEnabled(true);
                    showError(form.view(), task.getException(), R.string.catalog_change_failed);
                }
            });
        });
    }

    private void showError(View anchor, Exception error, int fallback) {
        Snackbar.make(anchor, Ui.error(error, getString(fallback)), Snackbar.LENGTH_LONG).show();
    }
}
