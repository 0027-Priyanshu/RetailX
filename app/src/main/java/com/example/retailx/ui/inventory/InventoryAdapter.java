package com.example.retailx.ui.inventory;

import android.view.LayoutInflater;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.core.content.ContextCompat;
import androidx.recyclerview.widget.RecyclerView;

import com.example.retailx.R;
import com.example.retailx.data.model.InventoryModels.InventoryResponse;
import com.example.retailx.databinding.ItemInventoryBinding;
import com.example.retailx.util.IndiaLocaleFormatter;

import java.util.ArrayList;
import java.util.List;

public class InventoryAdapter extends RecyclerView.Adapter<InventoryAdapter.InventoryViewHolder> {

    public interface OnInventoryClickListener {
        void onInventoryClick(InventoryResponse item);
    }

    private final List<InventoryResponse> items = new ArrayList<>();
    private final OnInventoryClickListener listener;

    public InventoryAdapter(OnInventoryClickListener listener) {
        this.listener = listener;
    }

    public void replaceItems(List<InventoryResponse> newItems) {
        items.clear();
        if (newItems != null) {
            items.addAll(newItems);
        }
        notifyDataSetChanged();
    }

    public void appendItems(List<InventoryResponse> moreItems) {
        if (moreItems == null || moreItems.isEmpty()) {
            return;
        }
        int start = items.size();
        items.addAll(moreItems);
        notifyItemRangeInserted(start, moreItems.size());
    }

    public void updateItem(InventoryResponse updated) {
        if (updated == null || updated.id == null) {
            return;
        }
        for (int i = 0; i < items.size(); i++) {
            if (updated.id.equals(items.get(i).id)) {
                items.set(i, updated);
                notifyItemChanged(i);
                return;
            }
        }
    }

    @NonNull
    @Override
    public InventoryViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        ItemInventoryBinding binding = ItemInventoryBinding.inflate(
                LayoutInflater.from(parent.getContext()), parent, false
        );
        return new InventoryViewHolder(binding);
    }

    @Override
    public void onBindViewHolder(@NonNull InventoryViewHolder holder, int position) {
        holder.bind(items.get(position), listener);
    }

    @Override
    public int getItemCount() {
        return items.size();
    }

    static class InventoryViewHolder extends RecyclerView.ViewHolder {
        private final ItemInventoryBinding binding;

        InventoryViewHolder(ItemInventoryBinding binding) {
            super(binding.getRoot());
            this.binding = binding;
        }

        void bind(InventoryResponse inv, OnInventoryClickListener listener) {
            String prodShort = inv.productId != null ? inv.productId : "-";
            binding.itemInvTitle.setText("Product: " + prodShort);

            boolean lowStock = inv.availableQuantity <= inv.reorderThreshold;
            binding.itemInvAvailableBadge.setText(
                    "Avail: " + IndiaLocaleFormatter.formatNumber(inv.availableQuantity));
            if (inv.availableQuantity <= 0) {
                binding.itemInvAvailableBadge.setTextColor(
                        ContextCompat.getColor(binding.getRoot().getContext(), R.color.status_error));
                binding.itemInvAvailableBadge.setBackgroundResource(R.drawable.bg_pill_error);
            } else if (lowStock) {
                binding.itemInvAvailableBadge.setTextColor(
                        ContextCompat.getColor(binding.getRoot().getContext(), R.color.status_warning));
                binding.itemInvAvailableBadge.setBackgroundResource(R.drawable.bg_pill_warning);
            } else {
                binding.itemInvAvailableBadge.setTextColor(
                        ContextCompat.getColor(binding.getRoot().getContext(), R.color.status_success));
                binding.itemInvAvailableBadge.setBackgroundResource(R.drawable.bg_pill_success);
            }

            binding.itemInvQuantities.setText(
                    "On hand: " + IndiaLocaleFormatter.formatNumber(inv.quantityOnHand)
                            + "  |  Reserved: " + IndiaLocaleFormatter.formatNumber(inv.reservedQuantity)
                            + "  |  Reorder <= " + IndiaLocaleFormatter.formatNumber(inv.reorderThreshold)
                            + "  |  v" + IndiaLocaleFormatter.formatNumber(inv.version)
            );

            String aisle = inv.aisleLocation != null && !inv.aisleLocation.isEmpty()
                    ? inv.aisleLocation : "Unassigned";
            String expiry = inv.expiryDate != null && !inv.expiryDate.isEmpty()
                    ? IndiaLocaleFormatter.formatIsoDate(inv.expiryDate) : "None";
            String updated = inv.updatedAt != null && !inv.updatedAt.isEmpty()
                    ? ("\nUpdated: " + IndiaLocaleFormatter.formatIsoTimestampIst(inv.updatedAt))
                    : "";
            binding.itemInvMeta.setText(
                    "Store: " + inv.storeId + "\nAisle: " + aisle + "  •  Expiry: " + expiry + updated
            );

            binding.getRoot().setOnClickListener(v -> {
                if (listener != null) {
                    listener.onInventoryClick(inv);
                }
            });
        }
    }
}
