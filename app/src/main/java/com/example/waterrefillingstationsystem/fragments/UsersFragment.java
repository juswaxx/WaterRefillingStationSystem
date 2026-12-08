package com.example.waterrefillingstationsystem.fragments;

import android.text.InputType;
import android.util.Patterns;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;

import androidx.appcompat.app.AlertDialog;

import com.example.waterrefillingstationsystem.R;
import com.example.waterrefillingstationsystem.adapters.CatalogAdapter;
import com.example.waterrefillingstationsystem.databinding.ItemCatalogRoleBinding;
import com.example.waterrefillingstationsystem.models.CatalogRecord;
import com.example.waterrefillingstationsystem.repositories.CatalogRepository;
import com.example.waterrefillingstationsystem.repositories.SessionRepository;
import com.example.waterrefillingstationsystem.utils.CatalogForm;

public final class UsersFragment extends CatalogFragment {
    private static final String[] ROLES = {"", "ADMIN", "STAFF", "DELIVERY"};
    private static final int[] ROLE_LABELS = {
            R.string.catalog_select_role, R.string.catalog_role_admin,
            R.string.catalog_role_staff, R.string.catalog_role_delivery
    };

    @Override String collection() { return "users"; }
    @Override int description() { return R.string.wr_team_intro; }
    @Override int addLabel() { return R.string.catalog_user_add; }
    @Override int searchLabel() { return R.string.catalog_user_search; }
    @Override int emptyLabel() { return R.string.catalog_user_empty; }

    @Override
    CatalogAdapter.Row row(CatalogRecord record) {
        return new CatalogAdapter.Row(record, record.text("email"),
                getString(R.string.catalog_user_role_status, roleName(record.text("role")), status(record)));
    }

    @Override
    String searchText(CatalogRecord record) {
        return String.join(" ", record.name(), record.text("email"), roleName(record.text("role")), record.id());
    }

    @Override
    void details(CatalogRecord record) {
        String message = getString(R.string.catalog_user_details, record.id(), record.text("email"),
                roleName(record.text("role")), status(record));
        var builder = dialogBuilder().setTitle(record.name()).setMessage(message)
                .setNegativeButton(R.string.catalog_close, null);
        if (canEdit() && !record.id().equals(uid())) {
            boolean active = record.active();
            builder.setPositiveButton(R.string.catalog_edit, (dialog, which) -> edit(record))
                    .setNeutralButton(active ? R.string.catalog_deactivate : R.string.catalog_reactivate,
                            (dialog, which) -> confirmStatus(record,
                                    active ? R.string.catalog_user_disable : R.string.catalog_user_enable,
                                    active ? R.string.catalog_user_disable_explain : R.string.catalog_user_enable_explain));
        }
        show(builder);
    }

    @Override
    void addRecord() {
        edit(null);
    }

    private void edit(CatalogRecord original) {
        boolean create = original == null;
        CatalogForm form = new CatalogForm(requireContext());
        if (create) {
            form.note(getString(R.string.catalog_user_onboard_hint));
        }
        CatalogForm.Field userId = create ? form.field(R.string.catalog_user_optional_uid, "",
                InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS, 128) : null;
        CatalogForm.Field name = form.field(R.string.catalog_name, create ? "" : original.name(),
                InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_WORDS, 100);
        CatalogForm.Field email = form.field(R.string.catalog_user_email, create ? "" : original.text("email"),
                InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS, 254);

        ItemCatalogRoleBinding choice = ItemCatalogRoleBinding.inflate(LayoutInflater.from(requireContext()));
        String[] labels = new String[ROLE_LABELS.length];
        for (int i = 0; i < labels.length; i++) {
            labels[i] = getString(ROLE_LABELS[i]);
        }
        ArrayAdapter<String> roles = new ArrayAdapter<>(requireContext(),
                android.R.layout.simple_spinner_item, labels);
        roles.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        choice.catalogRoleSpinner.setAdapter(roles);
        choice.catalogRoleSpinner.setSelection(create ? 0 : roleIndex(original.text("role")));
        // The spinner selection clears the validation message once a role is chosen.
        choice.catalogRoleSpinner.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override public void onItemSelected(AdapterView<?> parent, View view, int position, long id) {
                if (position > 0) {
                    choice.catalogRoleError.setVisibility(View.GONE);
                }
            }
            @Override public void onNothingSelected(AdapterView<?> parent) {}
        });
        form.add(choice.getRoot());

        AlertDialog dialog = showForm(create ? R.string.catalog_user_add : R.string.catalog_user_edit, form.view());
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(button -> {
            boolean uidValid = userId == null || userId.validate(value ->
                    value.isEmpty() || (!value.equals(uid()) && value.matches("[A-Za-z0-9_-]{1,128}")),
                    R.string.catalog_invalid_uid);
            boolean nameValid = name.validate(value -> value.length() >= 2, R.string.catalog_invalid_name);
            boolean emailValid = email.validate(value -> Patterns.EMAIL_ADDRESS.matcher(value).matches(),
                    R.string.catalog_invalid_email);
            int selected = choice.catalogRoleSpinner.getSelectedItemPosition();
            choice.catalogRoleError.setVisibility(selected > 0 ? View.GONE : View.VISIBLE);
            if (uidValid && nameValid && emailValid && selected > 0) {
                CatalogRepository catalog = repository();
                String displayName = name.value();
                String accountEmail = email.value();
                String role = ROLES[selected];
                if (create && userId.value().isEmpty()) {
                    submit(dialog, new SessionRepository().createEmployeeIdentity(requireContext(), accountEmail)
                            .onSuccessTask(id -> {
                                // Retain the UID if the profile write needs to be retried.
                                userId.setValue(id);
                                userId.setEnabled(false);
                                email.setValue(accountEmail);
                                email.setEnabled(false);
                                return catalog.saveUser(id, displayName, accountEmail, role, true);
                            }));
                } else {
                    submit(dialog, catalog.saveUser(create ? userId.value() : original.id(),
                            displayName, accountEmail, role, create));
                }
            }
        });
    }

    private String roleName(String role) {
        int index = roleIndex(role);
        return getString(index == 0 ? R.string.catalog_unknown : ROLE_LABELS[index]);
    }

    private static int roleIndex(String role) {
        for (int i = 1; i < ROLES.length; i++) {
            if (ROLES[i].equals(role)) {
                return i;
            }
        }
        return 0;
    }
}
