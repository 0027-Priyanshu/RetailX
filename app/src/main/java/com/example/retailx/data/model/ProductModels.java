package com.example.retailx.data.model;

import com.google.gson.annotations.SerializedName;

import java.io.Serializable;
import java.math.BigDecimal;
import java.util.Collections;
import java.util.List;

public final class ProductModels {

    private ProductModels() {
    }

    public static class StoreAvailabilitySummary implements Serializable {
        @SerializedName("store_id")
        public String storeId;

        @SerializedName("in_stock")
        public boolean inStock;

        @SerializedName("available_quantity")
        public int availableQuantity;

        @SerializedName("expiry_date")
        public String expiryDate;
    }

    public static class ProductResponse implements Serializable {
        @SerializedName("id")
        public String id;

        @SerializedName("sku")
        public String sku;

        @SerializedName("barcode")
        public String barcode;

        @SerializedName("name")
        public String name;

        @SerializedName("description")
        public String description;

        @SerializedName("brand_id")
        public String brandId;

        @SerializedName("brand_name")
        public String brandName;

        @SerializedName("category_id")
        public String categoryId;

        @SerializedName("category_name")
        public String categoryName;

        @SerializedName("mrp_paise")
        public int mrpPaise;

        @SerializedName("selling_price_paise")
        public int sellingPricePaise;

        @SerializedName("gst_bps")
        public int gstBps;

        @SerializedName("unit_label")
        public String unitLabel;

        @SerializedName("pack_size")
        public BigDecimal packSize;

        @SerializedName("is_active")
        public boolean isActive;

        @SerializedName("store_availability")
        public StoreAvailabilitySummary storeAvailability;

        @SerializedName("created_at")
        public String createdAt;

        @SerializedName("updated_at")
        public String updatedAt;
    }

    public static class BrandResponse {
        @SerializedName("id")
        public String id;

        @SerializedName("name")
        public String name;

        @SerializedName("slug")
        public String slug;

        @SerializedName("is_active")
        public boolean isActive;
    }

    public static class BrandListResponse {
        @SerializedName("items")
        public List<BrandResponse> items;

        public List<BrandResponse> safeItems() {
            return items != null ? items : Collections.emptyList();
        }
    }

    public static class CategoryResponse {
        @SerializedName("id")
        public String id;

        @SerializedName("name")
        public String name;

        @SerializedName("slug")
        public String slug;

        @SerializedName("parent_id")
        public String parentId;

        @SerializedName("is_active")
        public boolean isActive;
    }

    public static class CategoryListResponse {
        @SerializedName("items")
        public List<CategoryResponse> items;

        public List<CategoryResponse> safeItems() {
            return items != null ? items : Collections.emptyList();
        }
    }
}
