package com.example.retailx.data.model;

import com.google.gson.annotations.SerializedName;

public final class InventoryModels {

    private InventoryModels() {
    }

    public static class InventoryResponse {
        @SerializedName("id")
        public String id;

        @SerializedName("store_id")
        public String storeId;

        @SerializedName("product_id")
        public String productId;

        @SerializedName("quantity_on_hand")
        public int quantityOnHand;

        @SerializedName("reserved_quantity")
        public int reservedQuantity;

        @SerializedName("available_quantity")
        public int availableQuantity;

        @SerializedName("reorder_threshold")
        public int reorderThreshold;

        @SerializedName("expiry_date")
        public String expiryDate;

        @SerializedName("aisle_location")
        public String aisleLocation;

        @SerializedName("version")
        public long version;

        @SerializedName("created_at")
        public String createdAt;

        @SerializedName("updated_at")
        public String updatedAt;
    }

    public static class CreateInventoryRequest {
        @SerializedName("store_id")
        public String storeId;

        @SerializedName("product_id")
        public String productId;

        @SerializedName("quantity_on_hand")
        public int quantityOnHand;

        @SerializedName("reserved_quantity")
        public Integer reservedQuantity;

        @SerializedName("reorder_threshold")
        public Integer reorderThreshold;

        @SerializedName("expiry_date")
        public String expiryDate;

        @SerializedName("aisle_location")
        public String aisleLocation;
    }
}
