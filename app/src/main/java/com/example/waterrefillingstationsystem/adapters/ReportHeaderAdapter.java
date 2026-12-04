package com.example.waterrefillingstationsystem.adapters;

import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.recyclerview.widget.RecyclerView;

import com.example.waterrefillingstationsystem.R;
import com.example.waterrefillingstationsystem.databinding.ItemDashboardLineBinding;
import com.example.waterrefillingstationsystem.databinding.ItemReportHeaderBinding;
import com.example.waterrefillingstationsystem.models.SalesSummary;
import com.example.waterrefillingstationsystem.utils.Display;

/** Keeps the report controls and summary in the transaction list's scroll area. */
public final class ReportHeaderAdapter extends RecyclerView.Adapter<ReportHeaderAdapter.Holder> {
    private static final int TOP_PRODUCTS = 5;
    private final Runnable choosePeriod;
    private final Runnable retry;
    private String period = "";
    private SalesSummary summary;
    private String problem;

    public ReportHeaderAdapter(Runnable choosePeriod, Runnable retry) {
        this.choosePeriod = choosePeriod;
        this.retry = retry;
    }

    public void render(String period, @Nullable SalesSummary summary, @Nullable String problem) {
        this.period = period;
        this.summary = summary;
        this.problem = problem;
        notifyItemChanged(0);
    }

    @Override
    public int getItemCount() {
        return 1;
    }

    @NonNull
    @Override
    public Holder onCreateViewHolder(@NonNull ViewGroup parent, int type) {
        ItemReportHeaderBinding binding = ItemReportHeaderBinding.inflate(
                LayoutInflater.from(parent.getContext()), parent, false);
        binding.period.setOnClickListener(view -> choosePeriod.run());
        binding.retry.setOnClickListener(view -> retry.run());
        return new Holder(binding);
    }

    @Override
    public void onBindViewHolder(@NonNull Holder holder, int position) {
        ItemReportHeaderBinding binding = holder.binding;
        binding.period.setText(period);
        binding.revenue.setText(summary == null ? "—" : Display.money(summary.revenueCents));
        binding.transactionCount.setText(summary == null ? "—" : String.valueOf(summary.count));
        binding.progress.setVisibility(summary == null && problem == null ? View.VISIBLE : View.GONE);
        binding.retry.setVisibility(problem == null ? View.GONE : View.VISIBLE);
        if (problem != null) {
            binding.message.setText(problem);
            binding.message.setVisibility(View.VISIBLE);
        } else if (summary != null && summary.count == 0) {
            binding.message.setText(R.string.report_empty_period);
            binding.message.setVisibility(View.VISIBLE);
        } else {
            binding.message.setVisibility(View.GONE);
        }
        bindProducts(binding);
    }

    private void bindProducts(ItemReportHeaderBinding binding) {
        binding.products.removeAllViews();
        boolean hasProducts = summary != null && !summary.products.isEmpty();
        binding.productsTitle.setVisibility(hasProducts ? View.VISIBLE : View.GONE);
        binding.products.setVisibility(hasProducts ? View.VISIBLE : View.GONE);
        if (!hasProducts) {
            return;
        }
        LayoutInflater inflater = LayoutInflater.from(binding.getRoot().getContext());
        for (SalesSummary.ProductTotal product
                : summary.products.subList(0, Math.min(TOP_PRODUCTS, summary.products.size()))) {
            ItemDashboardLineBinding row = ItemDashboardLineBinding.inflate(inflater, binding.products, true);
            row.lineTitle.setText(product.name);
            row.lineSubtitle.setText(row.getRoot().getResources().getQuantityString(
                    R.plurals.report_product_units, product.units() == 1 ? 1 : 2, product.units()));
            row.lineValue.setText(Display.money(product.revenueCents()));
        }
    }

    static final class Holder extends RecyclerView.ViewHolder {
        final ItemReportHeaderBinding binding;

        Holder(ItemReportHeaderBinding binding) {
            super(binding.getRoot());
            this.binding = binding;
        }
    }
}
