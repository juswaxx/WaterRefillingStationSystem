package com.example.waterrefillingstationsystem.adapters;

import android.view.LayoutInflater;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.DiffUtil;
import androidx.recyclerview.widget.ListAdapter;
import androidx.recyclerview.widget.RecyclerView;

import com.example.waterrefillingstationsystem.databinding.ItemReportSaleBinding;
import com.example.waterrefillingstationsystem.models.DateWindow;
import com.example.waterrefillingstationsystem.models.Sale;
import com.example.waterrefillingstationsystem.utils.Display;

import java.util.function.Consumer;

public final class ReportAdapter extends ListAdapter<Sale, ReportAdapter.Holder> {
    private final Consumer<Sale> selected;

    public ReportAdapter(Consumer<Sale> selected) {
        super(new DiffUtil.ItemCallback<Sale>() {
            @Override public boolean areItemsTheSame(@NonNull Sale a, @NonNull Sale b) {
                return a.id.equals(b.id);
            }
            @Override public boolean areContentsTheSame(@NonNull Sale a, @NonNull Sale b) {
                return a.recordedAt == b.recordedAt && a.totalCents == b.totalCents
                        && a.customer.equals(b.customer) && a.method.equals(b.method);
            }
        });
        this.selected = selected;
    }

    @NonNull @Override
    public Holder onCreateViewHolder(@NonNull ViewGroup parent, int type) {
        return new Holder(ItemReportSaleBinding.inflate(LayoutInflater.from(parent.getContext()), parent, false));
    }

    @Override
    public void onBindViewHolder(@NonNull Holder holder, int position) {
        Sale sale = getItem(position);
        holder.binding.saleName.setText(sale.customer);
        holder.binding.saleValue.setText(Display.money(sale.totalCents));
        holder.binding.saleCaption.setText(DateWindow.dateTime(sale.recordedAt) + " · " + Display.label(sale.method));
        holder.binding.getRoot().setOnClickListener(view -> selected.accept(sale));
    }

    static final class Holder extends RecyclerView.ViewHolder {
        final ItemReportSaleBinding binding;

        Holder(ItemReportSaleBinding binding) {
            super(binding.getRoot());
            this.binding = binding;
        }
    }
}
