package com.example.retailx.ui.admin;

import android.view.LayoutInflater;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.core.content.ContextCompat;
import androidx.recyclerview.widget.RecyclerView;

import com.example.retailx.R;
import com.example.retailx.data.model.StoreModels.StoreResponse;
import com.example.retailx.databinding.ItemStoreBinding;

import java.util.ArrayList;
import java.util.List;

public class StoreAdapter extends RecyclerView.Adapter<StoreAdapter.StoreViewHolder> {

    public interface OnStoreClickListener {
        void onStoreClick(StoreResponse store);
    }

    private final List<StoreResponse> items = new ArrayList<>();
    private final OnStoreClickListener listener;

    public StoreAdapter(OnStoreClickListener listener) {
        this.listener = listener;
    }

    public void replaceItems(List<StoreResponse> newItems) {
        items.clear();
        if (newItems != null) {
            items.addAll(newItems);
        }
        notifyDataSetChanged();
    }

    public void appendItems(List<StoreResponse> moreItems) {
        if (moreItems == null || moreItems.isEmpty()) {
            return;
        }
        int start = items.size();
        items.addAll(moreItems);
        notifyItemRangeInserted(start, moreItems.size());
    }

    public void updateItem(StoreResponse updated) {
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
    public StoreViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        ItemStoreBinding binding = ItemStoreBinding.inflate(
                LayoutInflater.from(parent.getContext()), parent, false
        );
        return new StoreViewHolder(binding);
    }

    @Override
    public void onBindViewHolder(@NonNull StoreViewHolder holder, int position) {
        holder.bind(items.get(position), listener);
    }

    @Override
    public int getItemCount() {
        return items.size();
    }

    static class StoreViewHolder extends RecyclerView.ViewHolder {
        private final ItemStoreBinding binding;

        StoreViewHolder(ItemStoreBinding binding) {
            super(binding.getRoot());
            this.binding = binding;
        }

        void bind(StoreResponse store, OnStoreClickListener listener) {
            binding.itemStoreName.setText(store.name != null ? store.name : "-");
            binding.itemStoreCodeAndCity.setText(
                    (store.code != null ? store.code : "-")
                            + " • " + (store.city != null ? store.city : "-")
                            + ", " + (store.state != null ? store.state : "-")
            );

            if (store.isActive) {
                binding.itemStoreStatusBadge.setText("ACTIVE");
                binding.itemStoreStatusBadge.setTextColor(
                        ContextCompat.getColor(binding.getRoot().getContext(), R.color.status_success));
                binding.itemStoreStatusBadge.setBackgroundResource(R.drawable.bg_pill_success);
            } else {
                binding.itemStoreStatusBadge.setText("INACTIVE");
                binding.itemStoreStatusBadge.setTextColor(
                        ContextCompat.getColor(binding.getRoot().getContext(), R.color.status_error));
                binding.itemStoreStatusBadge.setBackgroundResource(R.drawable.bg_pill_error);
            }

            binding.itemStoreAddress.setText(
                    (store.addressLine1 != null ? store.addressLine1 : "")
                            + ", " + (store.locality != null ? store.locality : "")
                            + " - " + (store.pincode != null ? store.pincode : "")
            );
            String tz = store.timezone != null && !store.timezone.isEmpty() ? store.timezone : "Asia/Kolkata";
            binding.itemStoreContactAndId.setText(
                    (store.phone != null ? store.phone : "-")
                            + "  |  " + tz
                            + "  |  ID: " + (store.id != null ? store.id : "-")
            );

            binding.getRoot().setOnClickListener(v -> {
                if (listener != null) {
                    listener.onStoreClick(store);
                }
            });
        }
    }
}
