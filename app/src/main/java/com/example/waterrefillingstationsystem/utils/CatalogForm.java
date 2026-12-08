package com.example.waterrefillingstationsystem.utils;

import android.content.Context;
import android.text.Editable;
import android.text.InputFilter;
import android.text.InputType;
import android.text.TextWatcher;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.TextView;

import androidx.annotation.StringRes;
import androidx.core.widget.TextViewCompat;

import com.example.waterrefillingstationsystem.R;
import com.example.waterrefillingstationsystem.databinding.DialogCatalogFormBinding;
import com.example.waterrefillingstationsystem.databinding.ItemCatalogFieldBinding;

import java.util.function.Predicate;

public final class CatalogForm {
    private final DialogCatalogFormBinding binding;
    private final LayoutInflater inflater;

    public CatalogForm(Context context) {
        inflater = LayoutInflater.from(context);
        binding = DialogCatalogFormBinding.inflate(inflater);
    }

    public View view() {
        return binding.getRoot();
    }

    public void note(CharSequence message) {
        TextView note = new TextView(binding.getRoot().getContext());
        TextViewCompat.setTextAppearance(note, R.style.TextAppearance_WaterRefill_Body);
        note.setText(message);
        int spacing = Math.round(12 * note.getResources().getDisplayMetrics().density);
        note.setPadding(0, 0, 0, spacing);
        binding.formFields.addView(note);
    }

    public void add(View view) {
        binding.formFields.addView(view);
    }

    public Field field(@StringRes int label, String text, int inputType, int maxLength) {
        ItemCatalogFieldBinding field = ItemCatalogFieldBinding.inflate(inflater, binding.formFields, false);
        field.getRoot().setHint(field.getRoot().getResources().getText(label));
        field.fieldValue.setInputType(inputType);
        field.fieldValue.setFilters(new InputFilter[]{new InputFilter.LengthFilter(maxLength)});
        if ((inputType & InputType.TYPE_TEXT_FLAG_MULTI_LINE) != 0) {
            field.fieldValue.setMaxLines(4);
        } else {
            field.fieldValue.setSingleLine();
        }
        field.fieldValue.setText(text);
        // Clear field errors as the operator edits the value.
        field.fieldValue.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {}
            @Override public void afterTextChanged(Editable text) {
                field.getRoot().setError(null);
            }
        });
        binding.formFields.addView(field.getRoot());
        return new Field(field);
    }

    public static final class Field {
        private final ItemCatalogFieldBinding binding;

        private Field(ItemCatalogFieldBinding binding) {
            this.binding = binding;
        }

        public String value() {
            Editable text = binding.fieldValue.getText();
            return text == null ? "" : text.toString().trim();
        }

        public void setValue(String value) {
            binding.fieldValue.setText(value);
        }

        public void setEnabled(boolean enabled) {
            binding.getRoot().setEnabled(enabled);
        }

        public void setVisible(boolean visible) {
            binding.getRoot().setVisibility(visible ? View.VISIBLE : View.GONE);
        }

        public void onValueChanged(Runnable action) {
            binding.fieldValue.addTextChangedListener(new TextWatcher() {
                @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) { }
                @Override public void onTextChanged(CharSequence s, int start, int before, int count) { }
                @Override public void afterTextChanged(Editable text) { action.run(); }
            });
        }

        public boolean validate(Predicate<String> predicate, @StringRes int error) {
            if (predicate.test(value())) {
                return true;
            }
            binding.getRoot().setError(binding.getRoot().getContext().getString(error));
            return false;
        }
    }
}
