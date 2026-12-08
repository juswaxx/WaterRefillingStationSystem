package com.example.waterrefillingstationsystem.fragments;

import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.View;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.StringRes;
import androidx.appcompat.app.AlertDialog;
import androidx.fragment.app.Fragment;
import androidx.recyclerview.widget.LinearLayoutManager;

import com.example.waterrefillingstationsystem.R;
import com.example.waterrefillingstationsystem.activities.MainActivity;
import com.example.waterrefillingstationsystem.adapters.CatalogAdapter;
import com.example.waterrefillingstationsystem.databinding.FragmentCatalogBinding;
import com.example.waterrefillingstationsystem.models.CatalogRecord;
import com.example.waterrefillingstationsystem.repositories.CatalogRepository;
import com.google.android.gms.tasks.Task;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.snackbar.Snackbar;
import com.google.firebase.firestore.DocumentSnapshot;
import com.google.firebase.firestore.FirebaseFirestoreException;
import com.google.firebase.firestore.ListenerRegistration;
import com.google.firebase.firestore.MetadataChanges;

import java.text.DateFormat;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Date;
import java.util.List;
import java.util.Locale;

abstract class CatalogFragment extends Fragment {
    private FragmentCatalogBinding binding;
    private CatalogAdapter adapter;
    private ListenerRegistration registration;
    private AlertDialog openDialog;
    private CatalogRepository repository;
    private final List<CatalogRecord> records = new ArrayList<>();
    private boolean loaded;
    private int loadError;
    private int listenerVersion;
    private boolean offline;

    CatalogFragment() {
        super(R.layout.fragment_catalog);
    }

    abstract String collection();
    abstract @StringRes int description();
    abstract @StringRes int addLabel();
    abstract @StringRes int searchLabel();
    abstract @StringRes int emptyLabel();
    abstract CatalogAdapter.Row row(CatalogRecord record);
    abstract String searchText(CatalogRecord record);
    abstract void details(CatalogRecord record);
    abstract void addRecord();

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle state) {
        super.onViewCreated(view, state);
        binding = FragmentCatalogBinding.bind(view);
        repository = new CatalogRepository();
        binding.catalogDescription.setText(description());
        binding.catalogSearchBox.setHint(getString(searchLabel()));
        binding.catalogAdd.setText(addLabel());
        binding.catalogAdd.setVisibility(canEdit() ? View.VISIBLE : View.GONE);
        binding.catalogAdd.setOnClickListener(button -> addRecord());
        binding.catalogRetry.setOnClickListener(button -> observe());
        binding.catalogFilterActive.setVisibility(activeOnly() ? View.GONE : View.VISIBLE);
        binding.catalogFilterInactive.setVisibility(activeOnly() ? View.GONE : View.VISIBLE);
        binding.catalogFilterLow.setVisibility(hasLowStockFilter() ? View.VISIBLE : View.GONE);
        binding.catalogFilters.setOnCheckedStateChangeListener((group, checkedIds) -> renderRecords());

        // Each keystroke filters the last authorized snapshot without incurring network queries.
        binding.catalogSearch.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence text, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence text, int start, int before, int count) {
                renderRecords();
            }
            @Override public void afterTextChanged(Editable text) {}
        });

        adapter = new CatalogAdapter(this::details);
        binding.catalogList.setLayoutManager(new LinearLayoutManager(requireContext()));
        binding.catalogList.setAdapter(adapter);
    }

    @Override
    public void onStart() {
        super.onStart();
        observe();
    }

    @Override
    public void onStop() {
        // Dialog windows also close while station access is rechecked on return.
        if (openDialog != null) {
            openDialog.dismiss();
        }
        removeListener();
        super.onStop();
    }

    @Override
    public void onDestroyView() {
        binding.catalogList.setAdapter(null);
        records.clear();
        adapter = null;
        binding = null;
        super.onDestroyView();
    }

    boolean canEdit() {
        return "ADMIN".equals(role());
    }

    boolean activeOnly() {
        return false;
    }

    boolean hasLowStockFilter() {
        return false;
    }

    boolean isLowStock(CatalogRecord record) {
        return false;
    }

    final String role() {
        return ((MainActivity) requireActivity()).role();
    }

    final String uid() {
        return ((MainActivity) requireActivity()).uid();
    }

    final CatalogRepository repository() {
        return repository;
    }

    final String status(CatalogRecord record) {
        return getString(record.active() ? R.string.catalog_active : R.string.catalog_inactive);
    }

    final String date(Date date) {
        return date == null ? getString(R.string.catalog_unknown)
                : DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(date);
    }

    final MaterialAlertDialogBuilder dialogBuilder() {
        return new MaterialAlertDialogBuilder(requireContext());
    }

    final AlertDialog show(MaterialAlertDialogBuilder builder) {
        AlertDialog dialog = builder.show();
        openDialog = dialog;
        dialog.setOnDismissListener(ignored -> {
            if (openDialog == dialog) {
                openDialog = null;
            }
        });
        return dialog;
    }

    final AlertDialog showForm(int title, View form) {
        return show(dialogBuilder().setTitle(title).setView(form)
                .setNegativeButton(R.string.catalog_cancel, null)
                .setPositiveButton(R.string.catalog_save, null));
    }

    final void confirmStatus(CatalogRecord record, @StringRes int title, @StringRes int message) {
        AlertDialog confirm = show(dialogBuilder().setTitle(title).setMessage(message)
                .setNegativeButton(R.string.catalog_cancel, null)
                .setPositiveButton(R.string.catalog_confirm, null));
        // Confirmation is the write event. The snapshot listener refreshes the row after commit.
        confirm.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(view ->
                submit(confirm, repository().setActive(collection(), record.id(), !record.active())));
    }

    final void submit(AlertDialog dialog, Task<Void> operation) {
        var submitButton = dialog.getButton(AlertDialog.BUTTON_POSITIVE);
        CharSequence submitLabel = submitButton.getText();
        dialog.setCancelable(false);
        submitButton.setText(R.string.catalog_saving);
        submitButton.setEnabled(false);
        dialog.getButton(AlertDialog.BUTTON_NEGATIVE).setEnabled(false);
        operation.addOnCompleteListener(task -> {
            if (binding == null || openDialog != dialog) {
                return;
            }
            if (task.isSuccessful()) {
                dialog.dismiss();
                Snackbar.make(binding.getRoot(), R.string.catalog_changes_saved, Snackbar.LENGTH_SHORT).show();
            } else {
                dialog.setCancelable(true);
                submitButton.setText(submitLabel);
                submitButton.setEnabled(true);
                dialog.getButton(AlertDialog.BUTTON_NEGATIVE).setEnabled(true);
                Snackbar snackbar = Snackbar.make(dialog.findViewById(android.R.id.content) != null
                                ? dialog.findViewById(android.R.id.content) : binding.getRoot(),
                        errorMessage(task.getException(), R.string.catalog_change_failed), Snackbar.LENGTH_LONG);
                snackbar.show();
            }
        });
    }

    private void observe() {
        removeListener();
        loaded = false;
        loadError = 0;
        offline = false;
        records.clear();
        renderRecords();
        // Attach during onStart, detach during onStop, and keep each listener scoped to one directory.
        int version = listenerVersion;
        registration = repository().query(collection(), activeOnly())
                .addSnapshotListener(MetadataChanges.INCLUDE, (snapshot, error) -> {
                    if (binding == null || version != listenerVersion) {
                        return;
                    }
                    if (error != null) {
                        records.clear();
                        loadError = errorMessage(error, R.string.catalog_load_failed);
                        renderRecords();
                        return;
                    }
                    if (snapshot == null) {
                        return;
                    }
                    offline = snapshot.getMetadata().isFromCache();
                    // A previous session's cached documents must never appear before authorization.
                    if (!offline || loaded) {
                        loaded = true;
                        records.clear();
                        for (DocumentSnapshot document : snapshot.getDocuments()) {
                            records.add(new CatalogRecord(document));
                        }
                        records.sort(Comparator.comparing(CatalogRecord::name, String.CASE_INSENSITIVE_ORDER));
                    }
                    renderRecords();
                });
    }

    private void removeListener() {
        listenerVersion++;
        if (registration != null) {
            registration.remove();
            registration = null;
        }
    }

    private void renderRecords() {
        if (binding == null || adapter == null) {
            return;
        }
        int filter = binding.catalogFilters.getCheckedChipId();
        Editable search = binding.catalogSearch.getText();
        String needle = search == null ? "" : search.toString().trim().toLowerCase(Locale.ROOT);
        List<CatalogAdapter.Row> rows = new ArrayList<>();
        for (CatalogRecord record : records) {
            if (inFilter(record, filter) && searchText(record).toLowerCase(Locale.ROOT).contains(needle)) {
                rows.add(row(record));
            }
        }
        boolean failed = loadError != 0;
        boolean showRows = loaded && !failed && !rows.isEmpty();
        adapter.submitList(rows);
        binding.catalogAdd.setEnabled(loaded && !failed && !offline);
        binding.catalogProgress.setVisibility(!loaded && !failed && !offline ? View.VISIBLE : View.GONE);
        binding.catalogOfflineNotice.setVisibility(offline && loaded && !failed ? View.VISIBLE : View.GONE);
        binding.catalogList.setVisibility(showRows ? View.VISIBLE : View.GONE);
        binding.catalogMessagePanel.setVisibility(
                !showRows && (loaded || failed || offline) ? View.VISIBLE : View.GONE);
        binding.catalogRetry.setVisibility(failed || (!loaded && offline) ? View.VISIBLE : View.GONE);
        if (failed) {
            binding.catalogMessage.setText(loadError);
        } else if (offline && !loaded) {
            binding.catalogMessage.setText(R.string.catalog_network_error);
        } else {
            binding.catalogMessage.setText(records.isEmpty() ? emptyLabel() : R.string.catalog_no_matches);
        }
    }

    private boolean inFilter(CatalogRecord record, int filter) {
        if (filter == R.id.catalog_filter_active) {
            return record.active();
        }
        if (filter == R.id.catalog_filter_inactive) {
            return !record.active();
        }
        return filter != R.id.catalog_filter_low || isLowStock(record);
    }

    private int errorMessage(Exception error, @StringRes int fallback) {
        if (error instanceof com.google.firebase.auth.FirebaseAuthUserCollisionException) {
            return R.string.catalog_auth_email_exists;
        }
        if (!(error instanceof FirebaseFirestoreException)) {
            return fallback;
        }
        switch (((FirebaseFirestoreException) error).getCode()) {
            case PERMISSION_DENIED:
            case UNAUTHENTICATED:
                return R.string.catalog_permission_error;
            case UNAVAILABLE:
            case DEADLINE_EXCEEDED:
                return R.string.catalog_network_error;
            case ALREADY_EXISTS:
                return R.string.catalog_onboard_exists;
            case OUT_OF_RANGE:
                return R.string.catalog_stock_out_of_range;
            case NOT_FOUND:
                return R.string.catalog_record_missing;
            default:
                return fallback;
        }
    }
}
