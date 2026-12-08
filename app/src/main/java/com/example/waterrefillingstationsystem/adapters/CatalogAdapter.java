package com.example.waterrefillingstationsystem.adapters;

import android.view.LayoutInflater;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.DiffUtil;
import androidx.recyclerview.widget.ListAdapter;
import androidx.recyclerview.widget.RecyclerView;

import com.example.waterrefillingstationsystem.R;
import com.example.waterrefillingstationsystem.databinding.ItemCatalogBinding;
import com.example.waterrefillingstationsystem.models.CatalogRecord;
import com.example.waterrefillingstationsystem.utils.Ui;

import java.util.function.Consumer;

public final class CatalogAdapter extends ListAdapter<CatalogAdapter.Row, CatalogAdapter.Holder> {
    private final Consumer<CatalogRecord> onSelect;

    public CatalogAdapter(Consumer<CatalogRecord> onSelect) {
        super(new DiffUtil.ItemCallback<Row>() {
            @Override
            public boolean areItemsTheSame(@NonNull Row oldItem, @NonNull Row newItem) {
                return oldItem.record.id().equals(newItem.record.id());
            }

            @Override
            public boolean areContentsTheSame(@NonNull Row oldItem, @NonNull Row newItem) {
                return oldItem.detail.equals(newItem.detail) && oldItem.status.equals(newItem.status)
                        && oldItem.record.sameData(newItem.record);
            }
        });
        this.onSelect = onSelect;
    }

    @NonNull
    @Override
    public Holder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        return new Holder(ItemCatalogBinding.inflate(
                LayoutInflater.from(parent.getContext()), parent, false));
    }

    @Override
    public void onBindViewHolder(@NonNull Holder holder, int position) {
        Row row = getItem(position);
        holder.binding.rowTitle.setText(row.record.name());
        holder.binding.rowDetail.setText(row.detail);
        holder.binding.rowStatus.setText(row.status);
        boolean active = row.record.active();
        Ui.setStatusColors(holder.binding.rowStatus, active ? R.color.wr_tint : R.color.wr_surface_low,
                active ? R.color.wr_dark : R.color.wr_muted);
        // A row selection opens the record details. Editing is a separate permission-checked action.
        holder.itemView.setOnClickListener(view -> onSelect.accept(row.record));
    }

    public static final class Row {
        public final CatalogRecord record;
        public final String detail;
        public final String status;

        public Row(CatalogRecord record, String detail, String status) {
            this.record = record;
            this.detail = detail;
            this.status = status;
        }
    }

    static final class Holder extends RecyclerView.ViewHolder {
        final ItemCatalogBinding binding;

        Holder(ItemCatalogBinding binding) {
            super(binding.getRoot());
            this.binding = binding;
        }
    }
}
