package com.example.retailx.ui.products;

import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.View;

import androidx.appcompat.app.AppCompatActivity;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.core.view.WindowInsetsControllerCompat;

import com.example.retailx.RetailhighApp;
import com.example.retailx.data.model.AuthModels.UserSummary;
import com.example.retailx.data.model.ProductModels.ProductResponse;
import com.example.retailx.data.network.ApiErrorParser;
import com.example.retailx.databinding.ActivityProductDetailBinding;
import com.example.retailx.util.CurrencyFormatter;
import com.example.retailx.util.IndiaLocaleFormatter;

import java.io.IOException;

import retrofit2.Response;

public class ProductDetailActivity extends AppCompatActivity {

    public static final String EXTRA_PRODUCT = "extra_product";
    public static final String EXTRA_STORE_ID = "extra_store_id";

    private ActivityProductDetailBinding binding;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private RetailhighApp app;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        app = (RetailhighApp) getApplication();

        WindowCompat.enableEdgeToEdge(getWindow());
        binding = ActivityProductDetailBinding.inflate(getLayoutInflater());
        setContentView(binding.getRoot());

        WindowInsetsControllerCompat insetsController =
                WindowCompat.getInsetsController(getWindow(), binding.getRoot());
        insetsController.setAppearanceLightStatusBars(true);
        insetsController.setAppearanceLightNavigationBars(true);

        ViewCompat.setOnApplyWindowInsetsListener(binding.productDetailRoot, (v, insets) -> {
            Insets systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars());
            v.setPadding(systemBars.left, systemBars.top, systemBars.right, systemBars.bottom);
            return insets;
        });

        binding.detailToolbar.setNavigationOnClickListener(v -> finish());

        ProductResponse initial = (ProductResponse) getIntent().getSerializableExtra(EXTRA_PRODUCT);
        String requestedStoreId = getIntent().getStringExtra(EXTRA_STORE_ID);
        if (initial != null) {
            renderProduct(initial);
            refreshProductFromApi(initial.id, requestedStoreId);
        } else {
            finish();
        }
    }

    private void refreshProductFromApi(String productId, String requestedStoreId) {
        if (productId == null) {
            return;
        }
        UserSummary user = app.getTokenStorage().getUser();
        String role = user != null && user.role != null ? user.role : "CUSTOMER";
        String storeQuery = ("ADMIN".equals(role) || "CUSTOMER".equals(role)) ? requestedStoreId : null;

        binding.detailProgress.setVisibility(View.VISIBLE);
        app.getIoExecutor().execute(() -> {
            try {
                Response<ProductResponse> resp = app.getNetworkClient().getApi()
                        .getProduct(productId, storeQuery)
                        .execute();

                mainHandler.post(() -> {
                    if (isFinishing() || isDestroyed()) {
                        return;
                    }
                    binding.detailProgress.setVisibility(View.GONE);
                    if (resp.isSuccessful() && resp.body() != null) {
                        binding.detailErrorCard.setVisibility(View.GONE);
                        renderProduct(resp.body());
                    } else {
                        ApiErrorParser.ParsedError err = ApiErrorParser.parse(resp);
                        binding.detailErrorText.setText(err.displayMessage);
                        binding.detailErrorCard.setVisibility(View.VISIBLE);
                    }
                });
            } catch (IOException ex) {
                mainHandler.post(() -> {
                    if (isFinishing() || isDestroyed()) {
                        return;
                    }
                    binding.detailProgress.setVisibility(View.GONE);
                    binding.detailErrorText.setText("Could not refresh product details: " + ex.getMessage());
                    binding.detailErrorCard.setVisibility(View.VISIBLE);
                });
            }
        });
    }

    private void renderProduct(ProductResponse p) {
        binding.detailName.setText(p.name != null ? p.name : "-");
        String brand = p.brandName != null ? p.brandName : "-";
        String category = p.categoryName != null ? p.categoryName : "-";
        binding.detailBrandCategory.setText(brand + " • " + category);

        binding.detailSellingPrice.setText(CurrencyFormatter.formatPaise(p.sellingPricePaise));
        binding.detailMrp.setText("MRP " + CurrencyFormatter.formatPaise(p.mrpPaise));
        binding.detailGst.setText(CurrencyFormatter.formatGstBps(p.gstBps));

        String pack = (p.packSize != null ? p.packSize.stripTrailingZeros().toPlainString() : "-")
                + (p.unitLabel != null ? (" " + p.unitLabel) : "");

        StringBuilder meta = new StringBuilder();
        meta.append("Product ID: ").append(p.id != null ? p.id : "-").append("\n");
        meta.append("SKU: ").append(p.sku != null ? p.sku : "-").append("\n");
        meta.append("Barcode: ").append(p.barcode != null && !p.barcode.isEmpty() ? p.barcode : "None").append("\n");
        meta.append("Pack Size: ").append(pack).append("\n");
        meta.append("Status: ").append(p.isActive ? "Active" : "Inactive");
        if (p.updatedAt != null && !p.updatedAt.isEmpty()) {
            meta.append("\nUpdated: ").append(IndiaLocaleFormatter.formatIsoTimestampIst(p.updatedAt));
        }
        binding.detailMetadata.setText(meta.toString());

        binding.detailDescription.setText(
                p.description != null && !p.description.isEmpty()
                        ? p.description
                        : "No description provided."
        );

        if (p.storeAvailability != null) {
            StringBuilder avail = new StringBuilder();
            avail.append("Store ID: ").append(p.storeAvailability.storeId).append("\n");
            avail.append("In Stock: ").append(p.storeAvailability.inStock ? "Yes" : "No").append("\n");
            avail.append("Available Quantity: ")
                    .append(IndiaLocaleFormatter.formatNumber(p.storeAvailability.availableQuantity));
            if (p.storeAvailability.expiryDate != null && !p.storeAvailability.expiryDate.isEmpty()) {
                avail.append("\nNearest Expiry: ")
                        .append(IndiaLocaleFormatter.formatIsoDate(p.storeAvailability.expiryDate));
            }
            binding.detailAvailabilityText.setText(avail.toString());
        } else {
            binding.detailAvailabilityText.setText(
                    "Store-specific availability is not included for this query. "
                            + "Provide a Store ID filter in Product Search (for ADMIN/CUSTOMER) or view store-scoped Inventory."
            );
        }
    }
}
