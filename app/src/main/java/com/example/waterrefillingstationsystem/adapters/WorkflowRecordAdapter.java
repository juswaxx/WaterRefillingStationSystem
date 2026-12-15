package com.example.waterrefillingstationsystem.adapters;

import android.view.LayoutInflater;
import android.view.View;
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
    private final Consumer<DocumentSnapshot> onQuickAction;
    private final boolean deliveries;

    public WorkflowRecordAdapter(boolean deliveries, Consumer<DocumentSnapshot> onRecord) {
        this(deliveries, onRecord, null);
    }

    public WorkflowRecordAdapter(boolean deliveries, Consumer<DocumentSnapshot> onRecord, Consumer<DocumentSnapshot> onQuickAction) {
        super(RECORDS);
        this.deliveries = deliveries;
        this.onRecord = onRecord;
        this.onQuickAction = onQuickAction;
        setStateRestorationPolicy(StateRestorationPolicy.PREVENT_WHEN_EMPTY);
    }

    @NonNull
    @Override
    public Holder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        ItemWorkflowRecordBinding binding = ItemWorkflowRecordBinding.inflate(
                LayoutInflater.from(parent.getContext()), parent, false);
        Holder holder = new Holder(binding);

        binding.getRoot().setOnClickListener(view -> {
            int position = holder.getBindingAdapterPosition();
            if (position != RecyclerView.NO_POSITION) onRecord.accept(getItem(position));
        });

        binding.btnAction.setOnClickListener(view -> {
            int position = holder.getBindingAdapterPosition();
            if (position != RecyclerView.NO_POSITION && onQuickAction != null) {
                onQuickAction.accept(getItem(position));
            }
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
        String payment = OrderRepository.text(doc, "paymentStatus");

        if (deliveries) {
            boolean online = Boolean.TRUE.equals(doc.getBoolean("online"));
            binding.btnAction.setVisibility(View.GONE);
            switch (status) {
                case OrderState.OUT:
                    binding.status.setText((online ? "Out for Delivery · Awaiting Receipt" : "Out for Delivery")
                            + " · " + WorkflowUi.label(payment));
                    Ui.setStatusColors(binding.status, R.color.wr_tint, R.color.wr_dark);
                    if (!online && onQuickAction != null) {
                        binding.btnAction.setText("Finish delivery");
                        binding.btnAction.setVisibility(View.VISIBLE);
                    }
                    break;
                case OrderState.RECEIVED:
                    binding.status.setText(WorkflowUi.label(status) + " · " + WorkflowUi.label(payment));
                    Ui.setStatusColors(binding.status, R.color.wr_customer_confirmed_bg, R.color.wr_success);
                    binding.btnAction.setText("Finish delivery");
                    binding.btnAction.setVisibility(onQuickAction != null ? View.VISIBLE : View.GONE);
                    break;
                case OrderState.COMPLETED:
                    binding.status.setText("Delivered · " + WorkflowUi.label(payment));
                    Ui.setStatusColors(binding.status, R.color.wr_customer_confirmed_bg, R.color.wr_success);
                    binding.btnAction.setVisibility(View.GONE);
                    break;
                case OrderState.CANCELLED:
                    binding.status.setText("❌ Cancelled");
                    Ui.setStatusColors(binding.status, R.color.wr_customer_declined_bg, R.color.wr_danger);
                    binding.btnAction.setVisibility(View.GONE);
                    break;
                case OrderState.PROCESSING:
                case OrderState.PENDING:
                    binding.status.setText("Ready for Dispatch · " + WorkflowUi.label(payment));
                    Ui.setStatusColors(binding.status, R.color.wr_warning_bg, R.color.wr_warning_text);
                    binding.btnAction.setText("Start delivery");
                    binding.btnAction.setVisibility(onQuickAction != null ? View.VISIBLE : View.GONE);
                    break;
                default:
                    binding.status.setText(WorkflowUi.label(status) + " · " + WorkflowUi.label(payment));
                    Ui.setStatusColors(binding.status, R.color.wr_tint, R.color.wr_dark);
                    break;
            }
            String address = OrderRepository.text(doc, "customerAddress");
            String phone = OrderRepository.text(doc, "customerPhone");
            String date = WorkflowUi.date(doc);
            StringBuilder detailText = new StringBuilder();
            if (!phone.isEmpty()) detailText.append("📞 ").append(phone).append("\n");
            if (!address.isEmpty()) detailText.append("📍 ").append(address).append("\n");
            detailText.append(date);
            binding.detail.setText(detailText.toString());
        } else {
            binding.status.setText(WorkflowUi.label(status) + " · " + WorkflowUi.label(payment));
            binding.btnAction.setVisibility(View.GONE);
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
            binding.detail.setText(WorkflowUi.label(OrderRepository.text(doc, "type")) + " · " + WorkflowUi.date(doc));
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
