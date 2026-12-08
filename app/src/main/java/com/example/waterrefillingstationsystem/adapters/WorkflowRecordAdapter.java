package com.example.waterrefillingstationsystem.adapters;

import android.view.LayoutInflater;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.DiffUtil;
import androidx.recyclerview.widget.ListAdapter;
import androidx.recyclerview.widget.RecyclerView;

import com.example.waterrefillingstationsystem.R;
import com.example.waterrefillingstationsystem.databinding.ItemWorkflowRecordBinding;
import com.example.waterrefillingstationsystem.models.OrderState;
import com.example.waterrefillingstationsystem.repositories.OrderRepository;
import com.example.waterrefillingstationsystem.utils.Ui;
import com.example.waterrefillingstationsystem.utils.WorkflowUi;
import com.google.firebase.firestore.DocumentSnapshot;

import java.util.Objects;
import java.util.function.Consumer;

public final class WorkflowRecordAdapter extends
        ListAdapter<DocumentSnapshot, WorkflowRecordAdapter.Holder> {
    private static final DiffUtil.ItemCallback<DocumentSnapshot> RECORDS =
            new DiffUtil.ItemCallback<DocumentSnapshot>() {
                @Override
                public boolean areItemsTheSame(@NonNull DocumentSnapshot before,
                                               @NonNull DocumentSnapshot after) {
                    return before.getId().equals(after.getId());
                }

                @Override
                public boolean areContentsTheSame(@NonNull DocumentSnapshot before,
                                                  @NonNull DocumentSnapshot after) {
                    return Objects.equals(before.getData(), after.getData());
                }
            };
    private final Consumer<DocumentSnapshot> onRecord;
    private final boolean deliveries;

    public WorkflowRecordAdapter(boolean deliveries, Consumer<DocumentSnapshot> onRecord) {
        super(RECORDS);
        this.deliveries = deliveries;
        this.onRecord = onRecord;
        setStateRestorationPolicy(StateRestorationPolicy.PREVENT_WHEN_EMPTY);
    }

    @NonNull
    @Override
    public Holder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        ItemWorkflowRecordBinding binding = ItemWorkflowRecordBinding.inflate(
                LayoutInflater.from(parent.getContext()), parent, false);
        Holder holder = new Holder(binding);
        // Item click dispatches the selected record from the current adapter position.
        binding.getRoot().setOnClickListener(view -> {
            int position = holder.getBindingAdapterPosition();
            if (position != RecyclerView.NO_POSITION) onRecord.accept(getItem(position));
        });
        return holder;
    }

    @Override
    public void onBindViewHolder(@NonNull Holder holder, int position) {
        DocumentSnapshot doc = getItem(position);
        ItemWorkflowRecordBinding binding = holder.binding;
        binding.customerName.setText(OrderRepository.text(doc, "customerName"));
        binding.total.setText(WorkflowUi.money(OrderRepository.number(doc, "totalCents")));
        String status = OrderRepository.text(doc, "status");
        binding.status.setText(WorkflowUi.label(status)
                + " · " + WorkflowUi.label(OrderRepository.text(doc, "paymentStatus")));
        switch (status) {
            case OrderState.COMPLETED:
                Ui.setStatusColors(binding.status, R.color.wr_customer_confirmed_bg, R.color.wr_success);
                break;
            case OrderState.CANCELLED:
                Ui.setStatusColors(binding.status, R.color.wr_customer_declined_bg, R.color.wr_danger);
                break;
            case OrderState.PENDING:
                Ui.setStatusColors(binding.status, R.color.wr_warning_bg, R.color.wr_warning_text);
                break;
            default:
                Ui.setStatusColors(binding.status, R.color.wr_tint, R.color.wr_dark);
                break;
        }
        String date = WorkflowUi.date(doc);
        if (deliveries) {
            binding.detail.setText(OrderRepository.text(doc, "customerAddress") + "\n" + date);
        } else {
            binding.detail.setText(WorkflowUi.label(OrderRepository.text(doc, "type")) + " · " + date);
        }
    }

    static final class Holder extends RecyclerView.ViewHolder {
        private final ItemWorkflowRecordBinding binding;

        private Holder(ItemWorkflowRecordBinding binding) {
            super(binding.getRoot());
            this.binding = binding;
        }
    }
}
