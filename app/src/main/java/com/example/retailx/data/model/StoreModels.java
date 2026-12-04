package com.example.retailx.data.model;

import com.google.gson.annotations.SerializedName;

public final class StoreModels {

    private StoreModels() {
    }

    public static class StoreResponse {
        @SerializedName("id")
        public String id;

        @SerializedName("code")
        public String code;

        @SerializedName("name")
        public String name;

        @SerializedName("phone")
        public String phone;

        @SerializedName("email")
        public String email;

        @SerializedName("address_line1")
        public String addressLine1;

        @SerializedName("address_line2")
        public String addressLine2;

        @SerializedName("landmark")
        public String landmark;

        @SerializedName("locality")
        public String locality;

        @SerializedName("city")
        public String city;

        @SerializedName("district")
        public String district;

        @SerializedName("state")
        public String state;

        @SerializedName("pincode")
        public String pincode;

        @SerializedName("timezone")
        public String timezone;

        @SerializedName("is_active")
        public boolean isActive;

        @SerializedName("created_at")
        public String createdAt;

        @SerializedName("updated_at")
        public String updatedAt;
    }

    public static class CreateStoreRequest {
        @SerializedName("code")
        public String code;

        @SerializedName("name")
        public String name;

        @SerializedName("phone")
        public String phone;

        @SerializedName("email")
        public String email;

        @SerializedName("address_line1")
        public String addressLine1;

        @SerializedName("address_line2")
        public String addressLine2;

        @SerializedName("landmark")
        public String landmark;

        @SerializedName("locality")
        public String locality;

        @SerializedName("city")
        public String city;

        @SerializedName("district")
        public String district;

        @SerializedName("state")
        public String state;

        @SerializedName("pincode")
        public String pincode;

        @SerializedName("timezone")
        public String timezone;

        @SerializedName("is_active")
        public Boolean isActive;
    }
}
