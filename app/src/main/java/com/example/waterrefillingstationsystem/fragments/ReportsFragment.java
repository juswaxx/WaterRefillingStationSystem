package com.example.waterrefillingstationsystem.fragments;

import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;
import androidx.core.util.Pair;
import androidx.fragment.app.Fragment;
import androidx.recyclerview.widget.ConcatAdapter;
import androidx.recyclerview.widget.LinearLayoutManager;

import com.example.waterrefillingstationsystem.R;
import com.example.waterrefillingstationsystem.adapters.ReportAdapter;
import com.example.waterrefillingstationsystem.adapters.ReportHeaderAdapter;
import com.example.waterrefillingstationsystem.databinding.FragmentReportsBinding;
import com.example.waterrefillingstationsystem.models.DateWindow;
import com.example.waterrefillingstationsystem.models.Sale;
import com.example.waterrefillingstationsystem.models.SalesSummary;
import com.example.waterrefillingstationsystem.repositories.AnalyticsRepository;
import com.example.waterrefillingstationsystem.utils.Display;
import com.example.waterrefillingstationsystem.utils.Ui;
import com.google.android.material.datepicker.MaterialDatePicker;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.firebase.firestore.DocumentSnapshot;
import com.google.firebase.firestore.ListenerRegistration;
import com.google.firebase.firestore.MetadataChanges;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public final class ReportsFragment extends Fragment {
    private FragmentReportsBinding binding;
    private AnalyticsRepository repository;
    private ReportAdapter adapter;
    private ReportHeaderAdapter header;
    private ListenerRegistration subscription;
    private AlertDialog dialog;
    private MaterialDatePicker<Pair<Long, Long>> datePicker;
    private DateWindow window = DateWindow.day(System.currentTimeMillis());
    private int request;

    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
                             @Nullable Bundle state) {
        binding = FragmentReportsBinding.inflate(inflater, container, false);
        adapter = new ReportAdapter(this::showSale);
        header = new ReportHeaderAdapter(this::choosePeriod, this::subscribe);
        repository = new AnalyticsRepository();
        binding.getRoot().setLayoutManager(new LinearLayoutManager(requireContext()));
        binding.getRoot().setAdapter(new ConcatAdapter(header, adapter));
        return binding.getRoot();
    }

    @Override public void onStart() {
        super.onStart();
        subscribe();
    }

    @Override public void onStop() {
        stopListening();
        if (dialog != null) {
            dialog.dismiss();
            dialog = null;
        }
        if (datePicker != null) {
            datePicker.dismissAllowingStateLoss();
            datePicker = null;
        }
        super.onStop();
    }

    @Override public void onDestroyView() {
        binding.getRoot().setAdapter(null);
        adapter = null;
        header = null;
        binding = null;
        super.onDestroyView();
    }

    private void choosePeriod() {
        String[] labels = {getString(R.string.report_daily), getString(R.string.report_weekly),
                getString(R.string.report_monthly), getString(R.string.report_custom)};
        showDialog(new MaterialAlertDialogBuilder(requireContext())
                .setTitle(R.string.report_period_title)
                .setItems(labels, (ignored, which) -> {
                    long now = System.currentTimeMillis();
                    switch (which) {
                        case 0: window = DateWindow.day(now); break;
                        case 1: window = DateWindow.week(now); break;
                        case 2: window = DateWindow.month(now); break;
                        default: chooseDateRange(); return;
                    }
                    subscribe();
                }));
    }

    private void chooseDateRange() {
        if (getChildFragmentManager().isStateSaved()) {
            return;
        }
        MaterialDatePicker<Pair<Long, Long>> picker = MaterialDatePicker.Builder.dateRangePicker()
                .setTitleText(R.string.report_custom_title).build();
        picker.addOnPositiveButtonClickListener(range -> {
            if (binding == null || range == null || range.first == null || range.second == null) return;
            window = DateWindow.pickerRange(range.first, range.second);
            subscribe();
        });
        picker.addOnDismissListener(ignored -> {
            if (datePicker == picker) {
                datePicker = null;
            }
        });
        datePicker = picker;
        picker.show(getChildFragmentManager(), "sales-date-range");
    }

    private void subscribe() {
        stopListening();
        int active = request;
        String period = window.label();
        header.render(period, null, null);
        adapter.submitList(Collections.emptyList());

        // Each filter selection replaces the old real-time query and its callback.
        subscription = repository.sales(window).addSnapshotListener(MetadataChanges.INCLUDE, (snapshots, error) -> {
            if (binding == null || active != request) return;
            if (error != null || snapshots == null || snapshots.getMetadata().isFromCache()) {
                String problem = error == null ? getString(R.string.report_offline)
                        : Ui.error(error, getString(R.string.report_load_error));
                header.render(period, null, problem);
                adapter.submitList(Collections.emptyList());
                return;
            }
            List<Sale> sales = new ArrayList<>();
            for (DocumentSnapshot snapshot : snapshots) {
                Sale sale = Sale.from(snapshot);
                if (sale != null) sales.add(sale);
            }
            header.render(period, SalesSummary.calculate(sales), null);
            adapter.submitList(sales);
        });
    }

    private void showSale(Sale sale) {
        StringBuilder detail = new StringBuilder(sale.customer)
                .append("\n").append(DateWindow.dateTime(sale.recordedAt)).append("\n")
                .append(Display.label(sale.method)).append("\n\n");
        for (Sale.Line item : sale.items) {
            detail.append(item.quantity).append(" × ").append(item.name)
                    .append("  ").append(Display.money(item.unitPriceCents)).append(" each\n");
        }
        detail.append("\nTotal ").append(Display.money(sale.totalCents));
        showDialog(new MaterialAlertDialogBuilder(requireContext()).setTitle("Transaction " + sale.id)
                .setMessage(detail).setPositiveButton(android.R.string.ok, null));
    }

    private void showDialog(MaterialAlertDialogBuilder builder) {
        AlertDialog shown = builder.show();
        dialog = shown;
        shown.setOnDismissListener(ignored -> {
            if (dialog == shown) {
                dialog = null;
            }
        });
    }

    private void stopListening() {
        request++;
        if (subscription != null) {
            subscription.remove();
            subscription = null;
        }
    }
}
