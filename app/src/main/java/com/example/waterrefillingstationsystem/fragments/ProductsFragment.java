package com.example.waterrefillingstationsystem.fragments;

import android.text.InputType;

import androidx.appcompat.app.AlertDialog;

import com.example.waterrefillingstationsystem.R;
import com.example.waterrefillingstationsystem.adapters.CatalogAdapter;
import com.example.waterrefillingstationsystem.models.CatalogRecord;
import com.example.waterrefillingstationsystem.repositories.CatalogRepository;
import com.example.waterrefillingstationsystem.utils.CatalogForm;

import java.math.BigDecimal;
import java.text.NumberFormat;
import java.util.Locale;

public final class ProductsFragment extends CatalogFragment {
    @Override String collection() { return "products"; }
    @Override int description() { return R.string.wr_inventory_intro; }
    @Override int addLabel() { return R.string.catalog_product_add; }
    @Override int searchLabel() { return R.string.catalog_product_search; }
    @Override int emptyLabel() { return canEdit() ? R.string.catalog_product_empty : R.string.catalog_product_empty_staff; }
    @Override boolean activeOnly() { return !canEdit(); }
    @Override boolean hasLowStockFilter() { return true; }

    @Override
    boolean isLowStock(CatalogRecord record) {
        return record.active() && record.number("quantity") <= record.number("lowStockThreshold");
    }

    @Override
    CatalogAdapter.Row row(CatalogRecord record) {
        int stockLabel = !record.active() ? R.string.catalog_product_inactive_stock
                : isLowStock(record) ? R.string.catalog_product_low : R.string.catalog_product_in_stock;
        String subtitle = getString(R.string.catalog_product_subtitle, record.text("containerSize"),
                money(record.number("priceCents")));
        return new CatalogAdapter.Row(record, subtitle, getString(stockLabel, record.number("quantity")));
    }

    @Override
    String searchText(CatalogRecord record) {
        return String.join(" ", record.name(), record.text("containerSize"), record.text("description"), record.id());
    }

    @Override
    void details(CatalogRecord record) {
        String message = getString(R.string.catalog_product_details, record.id(), record.text("containerSize"),
                money(record.number("priceCents")), record.number("quantity"), record.number("lowStockThreshold"),
                status(record), record.text("description"));
        var builder = dialogBuilder().setTitle(record.name()).setMessage(message)
                .setNegativeButton(R.string.catalog_close, null);
        if (canEdit()) {
            builder.setPositiveButton(R.string.catalog_edit, (dialog, which) -> edit(record))
                    .setNeutralButton(R.string.catalog_product_action, (dialog, which) -> actions(record));
        }
        show(builder);
    }

    private void actions(CatalogRecord record) {
        boolean active = record.active();
        String[] options = {
                getString(R.string.catalog_stock_adjust),
                getString(active ? R.string.catalog_deactivate : R.string.catalog_reactivate)
        };
        show(dialogBuilder().setTitle(record.name()).setItems(options, (dialog, which) -> {
            if (which == 0) {
                adjust(record);
            } else {
                confirmStatus(record, active ? R.string.catalog_product_deactivate : R.string.catalog_product_reactivate,
                        active ? R.string.catalog_product_deactivate_explain : R.string.catalog_product_reactivate_explain);
            }
        }).setNegativeButton(R.string.catalog_cancel, null));
    }

    @Override
    void addRecord() {
        edit(null);
    }

    private void edit(CatalogRecord original) {
        boolean create = original == null;
        CatalogForm form = new CatalogForm(requireContext());
        CatalogForm.Field name = form.field(R.string.catalog_product_name, create ? "" : original.name(),
                InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_WORDS, 100);
        CatalogForm.Field size = form.field(R.string.catalog_container_size,
                create ? "" : original.text("containerSize"), InputType.TYPE_CLASS_TEXT, 60);
        CatalogForm.Field price = form.field(R.string.catalog_price,
                create ? "" : BigDecimal.valueOf(original.number("priceCents"), 2).toPlainString(),
                InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_DECIMAL, 10);
        CatalogForm.Field threshold = form.field(R.string.catalog_stock_threshold,
                create ? "0" : String.valueOf(original.number("lowStockThreshold")), InputType.TYPE_CLASS_NUMBER, 7);
        CatalogForm.Field opening = create
                ? form.field(R.string.catalog_initial_stock, "0", InputType.TYPE_CLASS_NUMBER, 7) : null;
        CatalogForm.Field description = form.field(R.string.catalog_description,
                create ? "" : original.text("description"),
                InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
                        | InputType.TYPE_TEXT_FLAG_MULTI_LINE, 1000);

        AlertDialog dialog = showForm(create ? R.string.catalog_product_add : R.string.catalog_product_edit, form.view());
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(button -> {
            boolean nameValid = name.validate(value -> value.length() >= 2, R.string.catalog_invalid_name);
            boolean sizeValid = size.validate(value -> !value.isEmpty(), R.string.catalog_invalid_size);
            boolean priceValid = price.validate(ProductsFragment::validPrice, R.string.catalog_invalid_price);
            boolean thresholdValid = threshold.validate(ProductsFragment::validQuantity, R.string.catalog_invalid_quantity);
            boolean openingValid = opening == null
                    || opening.validate(ProductsFragment::validQuantity, R.string.catalog_invalid_quantity);
            if (nameValid && sizeValid && priceValid && thresholdValid && openingValid) {
                long openingStock = opening == null ? 0 : Long.parseLong(opening.value());
                submit(dialog, repository().saveProduct(create ? null : original.id(), name.value(),
                        description.value(), size.value(), cents(price.value()), openingStock,
                        Long.parseLong(threshold.value()), uid()));
            }
        });
    }

    private void adjust(CatalogRecord record) {
        CatalogForm form = new CatalogForm(requireContext());
        form.note(getString(R.string.catalog_stock_adjust_help, record.number("quantity")));
        CatalogForm.Field delta = form.field(R.string.catalog_stock_delta, "",
                InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_SIGNED, 8);
        String eventId = repository().newStockEventId();
        AlertDialog dialog = showForm(R.string.catalog_stock_adjust, form.view());
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(button -> {
            if (delta.validate(ProductsFragment::validDelta, R.string.catalog_invalid_adjustment)) {
                submit(dialog, repository().adjustStock(
                        record.id(), Long.parseLong(delta.value()), uid(), eventId));
            }
        });
    }

    private static boolean validPrice(String value) {
        if (!value.matches("[0-9]{1,7}(\\.[0-9]{1,2})?")) {
            return false;
        }
        long cents = cents(value);
        return cents > 0 && cents <= CatalogRepository.MAX_PRICE_CENTS;
    }

    private static long cents(String value) {
        return new BigDecimal(value).movePointRight(2).longValueExact();
    }

    private static boolean validQuantity(String value) {
        return value.matches("[0-9]{1,7}") && Long.parseLong(value) <= CatalogRepository.MAX_QUANTITY;
    }

    private static boolean validDelta(String value) {
        if (!value.matches("[+-]?[0-9]{1,7}")) {
            return false;
        }
        long delta = Long.parseLong(value);
        return delta != 0 && Math.abs(delta) <= CatalogRepository.MAX_QUANTITY;
    }

    private static String money(long cents) {
        NumberFormat currency = NumberFormat.getCurrencyInstance(new Locale("en", "PH"));
        return currency.format(BigDecimal.valueOf(cents, 2));
    }
}
