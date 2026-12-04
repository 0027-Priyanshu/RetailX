package com.example.retailx.ui.products;

import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.core.content.ContextCompat;
import androidx.recyclerview.widget.RecyclerView;

import com.example.retailx.R;
import com.example.retailx.data.model.ProductModels.ProductResponse;
import com.example.retailx.databinding.ItemProductBinding;
import com.example.retailx.util.CurrencyFormatter;
import com.example.retailx.util.IndiaLocaleFormatter;

import java.util.ArrayList;
import java.util.List;

public class ProductAdapter extends RecyclerView.Adapter<ProductAdapter.ProductViewHolder> {

    public interface OnProductClickListener {
        void onProductClick(ProductResponse product);
    }

    private final List<ProductResponse> items = new ArrayList<>();
    private final OnProductClickListener listener;

    public ProductAdapter(OnProductClickListener listener) {
        this.listener = listener;
    }

    public void replaceItems(List<ProductResponse> newItems) {
        items.clear();
        if (newItems != null) {
            items.addAll(newItems);
        }
        notifyDataSetChanged();
    }

    public void appendItems(List<ProductResponse> moreItems) {
        if (moreItems == null || moreItems.isEmpty()) {
            return;
        }
        int start = items.size();
        items.addAll(moreItems);
        notifyItemRangeInserted(start, moreItems.size());
    }

    @NonNull
    @Override
    public ProductViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        ItemProductBinding binding = ItemProductBinding.inflate(
                LayoutInflater.from(parent.getContext()), parent, false
        );
        return new ProductViewHolder(binding);
    }

    @Override
    public void onBindViewHolder(@NonNull ProductViewHolder holder, int position) {
        holder.bind(items.get(position), listener);
    }

    @Override
    public int getItemCount() {
        return items.size();
    }

    static class ProductViewHolder extends RecyclerView.ViewHolder {
        private final ItemProductBinding binding;

        ProductViewHolder(ItemProductBinding binding) {
            super(binding.getRoot());
            this.binding = binding;
        }

        void bind(ProductResponse product, OnProductClickListener listener) {
            binding.itemProductName.setText(product.name != null ? product.name : "Unnamed Product");
            binding.itemProductPrice.setText(CurrencyFormatter.formatPaise(product.sellingPricePaise));

            String brand = product.brandName != null ? product.brandName : "-";
            String category = product.categoryName != null ? product.categoryName : "-";
            String pack = (product.packSize != null ? product.packSize.stripTrailingZeros().toPlainString() : "")
                    + (product.unitLabel != null ? (" " + product.unitLabel) : "");
            binding.itemProductMeta.setText(brand + " • " + category + (pack.isEmpty() ? "" : (" • " + pack.trim())));

            String skuText = "SKU: " + (product.sku != null ? product.sku : "-");
            if (product.barcode != null && !product.barcode.isEmpty()) {
                skuText += " | Barcode: " + product.barcode;
            }
            binding.itemProductSku.setText(skuText);

            if (product.storeAvailability != null) {
                binding.itemProductStockBadge.setVisibility(View.VISIBLE);
                if (product.storeAvailability.inStock) {
                    binding.itemProductStockBadge.setText(
                            "In stock: " + IndiaLocaleFormatter.formatNumber(product.storeAvailability.availableQuantity));
                    binding.itemProductStockBadge.setTextColor(
                            ContextCompat.getColor(binding.getRoot().getContext(), R.color.status_success));
                    binding.itemProductStockBadge.setBackgroundResource(R.drawable.bg_pill_success);
                } else {
                    binding.itemProductStockBadge.setText("Out of stock");
                    binding.itemProductStockBadge.setTextColor(
                            ContextCompat.getColor(binding.getRoot().getContext(), R.color.status_error));
                    binding.itemProductStockBadge.setBackgroundResource(R.drawable.bg_pill_error);
                }
            } else {
                binding.itemProductStockBadge.setVisibility(View.GONE);
            }

            binding.getRoot().setOnClickListener(v -> {
                if (listener != null) {
                    listener.onProductClick(product);
                }
            });
        }
    }
}
