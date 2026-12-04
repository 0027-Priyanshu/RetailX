package com.example.retailx.data.network;

import com.example.retailx.data.model.AuthModels.AuthTokenResponse;
import com.example.retailx.data.model.AuthModels.LoginRequest;
import com.example.retailx.data.model.AuthModels.LogoutRequest;
import com.example.retailx.data.model.AuthModels.RefreshRequest;
import com.example.retailx.data.model.InventoryModels.CreateInventoryRequest;
import com.example.retailx.data.model.InventoryModels.InventoryResponse;
import com.example.retailx.data.model.PagedResponse;
import com.example.retailx.data.model.ProductModels.BrandListResponse;
import com.example.retailx.data.model.ProductModels.CategoryListResponse;
import com.example.retailx.data.model.ProductModels.ProductResponse;
import com.example.retailx.data.model.StoreModels.CreateStoreRequest;
import com.example.retailx.data.model.StoreModels.StoreResponse;
import com.example.retailx.data.model.UserModels.CreateUserRequest;
import com.example.retailx.data.model.UserModels.HealthResponse;
import com.example.retailx.data.model.UserModels.UserResponse;
import com.google.gson.JsonObject;

import retrofit2.Call;
import retrofit2.http.Body;
import retrofit2.http.GET;
import retrofit2.http.PATCH;
import retrofit2.http.POST;
import retrofit2.http.Path;
import retrofit2.http.Query;

public interface RetailhighApi {

    @GET("api/v1/health")
    Call<HealthResponse> health();

    @POST("api/v1/auth/login")
    Call<AuthTokenResponse> login(@Body LoginRequest request);

    @POST("api/v1/auth/refresh")
    Call<AuthTokenResponse> refresh(@Body RefreshRequest request);

    @POST("api/v1/auth/logout")
    Call<Void> logout(@Body LogoutRequest request);

    @GET("api/v1/brands")
    Call<BrandListResponse> listBrands(
            @Query("active_only") Boolean activeOnly,
            @Query("q") String q
    );

    @GET("api/v1/categories")
    Call<CategoryListResponse> listCategories(
            @Query("parent_id") String parentId,
            @Query("active_only") Boolean activeOnly
    );

    @GET("api/v1/products")
    Call<PagedResponse<ProductResponse>> searchProducts(
            @Query("q") String q,
            @Query("mode") String mode,
            @Query("fuzzy") Boolean fuzzy,
            @Query("category_id") String categoryId,
            @Query("brand_id") String brandId,
            @Query("store_id") String storeId,
            @Query("in_stock_only") Boolean inStockOnly,
            @Query("sort") String sort,
            @Query("limit") Integer limit,
            @Query("cursor") String cursor
    );

    @GET("api/v1/products/{productId}")
    Call<ProductResponse> getProduct(
            @Path("productId") String productId,
            @Query("store_id") String storeId
    );

    @GET("api/v1/inventory")
    Call<PagedResponse<InventoryResponse>> listInventory(
            @Query("store_id") String storeId,
            @Query("product_id") String productId,
            @Query("low_stock_only") Boolean lowStockOnly,
            @Query("sort") String sort,
            @Query("limit") Integer limit,
            @Query("cursor") String cursor
    );

    @GET("api/v1/inventory/{inventoryId}")
    Call<InventoryResponse> getInventory(@Path("inventoryId") String inventoryId);

    @POST("api/v1/inventory")
    Call<InventoryResponse> createInventory(@Body CreateInventoryRequest request);

    @PATCH("api/v1/inventory/{inventoryId}")
    Call<InventoryResponse> patchInventory(
            @Path("inventoryId") String inventoryId,
            @Body JsonObject patchBody
    );

    @GET("api/v1/stores")
    Call<PagedResponse<StoreResponse>> listStores(
            @Query("active_only") Boolean activeOnly,
            @Query("city") String city,
            @Query("q") String q,
            @Query("sort") String sort,
            @Query("limit") Integer limit,
            @Query("cursor") String cursor
    );

    @POST("api/v1/stores")
    Call<StoreResponse> createStore(@Body CreateStoreRequest request);

    @PATCH("api/v1/stores/{storeId}")
    Call<StoreResponse> updateStore(
            @Path("storeId") String storeId,
            @Body JsonObject patchBody
    );

    @POST("api/v1/admin/users")
    Call<UserResponse> createUser(@Body CreateUserRequest request);

    @PATCH("api/v1/admin/users/{userId}")
    Call<UserResponse> updateUser(
            @Path("userId") String userId,
            @Body JsonObject patchBody
    );
}
