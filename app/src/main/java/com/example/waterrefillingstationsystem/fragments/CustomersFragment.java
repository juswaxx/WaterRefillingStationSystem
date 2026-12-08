package com.example.waterrefillingstationsystem.fragments;

import android.text.InputType;

import androidx.appcompat.app.AlertDialog;

import com.example.waterrefillingstationsystem.R;
import com.example.waterrefillingstationsystem.adapters.CatalogAdapter;
import com.example.waterrefillingstationsystem.models.CatalogRecord;
import com.example.waterrefillingstationsystem.utils.CatalogForm;

public final class CustomersFragment extends CatalogFragment {
    @Override String collection() { return "customers"; }
    @Override int description() { return R.string.wr_customers_intro; }
    @Override int addLabel() { return R.string.catalog_customer_add; }
    @Override int searchLabel() { return R.string.catalog_customer_search; }
    @Override int emptyLabel() { return R.string.catalog_customer_empty; }

    @Override
    boolean canEdit() {
        return super.canEdit() || "STAFF".equals(role());
    }

    @Override
    CatalogAdapter.Row row(CatalogRecord record) {
        return new CatalogAdapter.Row(record, getString(R.string.catalog_customer_summary,
                record.text("phone"), record.text("address")), status(record));
    }

    @Override
    String searchText(CatalogRecord record) {
        return String.join(" ", record.name(), record.text("phone"), record.text("address"), record.id());
    }

    @Override
    void details(CatalogRecord record) {
        String message = getString(R.string.catalog_customer_details, record.id(), record.text("phone"),
                record.text("address"), date(record.date("createdAt")), status(record));
        boolean active = record.active();
        var builder = dialogBuilder().setTitle(record.name()).setMessage(message)
                .setNegativeButton(R.string.catalog_close, null);
        if (canEdit()) {
            builder.setPositiveButton(R.string.catalog_edit, (dialog, which) -> edit(record))
                    .setNeutralButton(active ? R.string.catalog_deactivate : R.string.catalog_reactivate,
                            (dialog, which) -> confirmStatus(record,
                                    active ? R.string.catalog_customer_deactivate : R.string.catalog_customer_reactivate,
                                    active ? R.string.catalog_customer_deactivate_explain
                                            : R.string.catalog_customer_reactivate_explain));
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
        CatalogForm.Field name = form.field(R.string.catalog_name, create ? "" : original.name(),
                InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_WORDS, 100);
        CatalogForm.Field phone = form.field(R.string.catalog_phone, create ? "" : original.text("phone"),
                InputType.TYPE_CLASS_PHONE, 25);
        CatalogForm.Field address = form.field(R.string.catalog_address,
                create ? "" : original.text("address"),
                InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
                        | InputType.TYPE_TEXT_FLAG_MULTI_LINE, 500);

        AlertDialog dialog = showForm(create ? R.string.catalog_customer_add : R.string.catalog_customer_edit, form.view());
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(button -> {
            boolean nameValid = name.validate(value -> value.length() >= 2, R.string.catalog_invalid_name);
            boolean phoneValid = phone.validate(CustomersFragment::validPhone, R.string.catalog_invalid_phone);
            boolean addressValid = address.validate(value -> value.length() >= 5, R.string.catalog_invalid_address);
            if (nameValid && phoneValid && addressValid) {
                submit(dialog, repository().saveCustomer(create ? null : original.id(),
                        name.value(), phone.value(), address.value()));
            }
        });
    }

    private static boolean validPhone(String phone) {
        return phone.matches("[+]?(?:[() .-]*[0-9]){7,15}[() .-]*");
    }
}
