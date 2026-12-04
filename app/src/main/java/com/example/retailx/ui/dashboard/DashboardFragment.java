package com.example.retailx.ui.dashboard;

import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;

import com.example.retailx.MainActivity;
import com.example.retailx.R;
import com.example.retailx.RetailhighApp;
import com.example.retailx.data.model.AuthModels.UserSummary;
import com.example.retailx.data.model.InventoryModels.InventoryResponse;
import com.example.retailx.data.model.PagedResponse;
import com.example.retailx.data.model.ProductModels.BrandListResponse;
import com.example.retailx.data.model.ProductModels.CategoryListResponse;
import com.example.retailx.data.network.ApiErrorParser;
import com.example.retailx.data.network.RetailhighApi;
import com.example.retailx.databinding.FragmentDashboardBinding;
import com.example.retailx.util.IndiaLocaleFormatter;

import java.io.IOException;

import retrofit2.Response;

public class DashboardFragment extends Fragment {

    private FragmentDashboardBinding binding;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private RetailhighApp app;

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater,
                             @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        binding = FragmentDashboardBinding.inflate(inflater, container, false);
        return binding.getRoot();
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        app = (RetailhighApp) requireActivity().getApplication();

        bindUserHeader();
        setupQuickActions();
        binding.dashboardSwipe.setOnRefreshListener(this::loadDashboardSummary);

        loadDashboardSummary();
    }

    private void bindUserHeader() {
        UserSummary user = app.getTokenStorage().getUser();
        if (user == null) {
            return;
        }
        String role = user.role != null ? user.role : "CUSTOMER";
        binding.dashRoleBadge.setText(role);
        binding.dashWelcomeName.setText(user.fullName != null ? user.fullName : user.email);
        String storeInfo = user.storeId != null && !user.storeId.isEmpty()
                ? ("Assigned Store: " + user.storeId)
                : "No fixed store assigned";
        binding.dashUserMeta.setText(user.email + "\n" + storeInfo);
    }

    private void setupQuickActions() {
        UserSummary user = app.getTokenStorage().getUser();
        String role = user != null && user.role != null ? user.role : "CUSTOMER";
        boolean canManageInventory = "ADMIN".equals(role)
                || "STORE_MANAGER".equals(role)
                || "STAFF".equals(role);
        boolean isAdmin = "ADMIN".equals(role);

        binding.btnQuickInventory.setVisibility(canManageInventory ? View.VISIBLE : View.GONE);
        binding.btnQuickStores.setVisibility(isAdmin ? View.VISIBLE : View.GONE);
        binding.btnQuickUsers.setVisibility(isAdmin ? View.VISIBLE : View.GONE);

        binding.btnQuickProducts.setOnClickListener(v -> openMainTab(R.id.nav_products, 0));
        binding.btnQuickInventory.setOnClickListener(v -> openMainTab(R.id.nav_inventory, 0));
        binding.btnQuickStores.setOnClickListener(v -> openMainTab(R.id.nav_admin, 0));
        binding.btnQuickUsers.setOnClickListener(v -> openMainTab(R.id.nav_admin, 1));
    }

    private void openMainTab(int navId, int adminSubTab) {
        if (getActivity() instanceof MainActivity) {
            ((MainActivity) getActivity()).navigateToTab(navId, adminSubTab);
        }
    }

    private void loadDashboardSummary() {
        if (binding == null) {
            return;
        }
        binding.dashErrorCard.setVisibility(View.GONE);
        if (!binding.dashboardSwipe.isRefreshing()) {
            binding.dashProgress.setVisibility(View.VISIBLE);
        }

        UserSummary user = app.getTokenStorage().getUser();
        String role = user != null && user.role != null ? user.role : "CUSTOMER";
        boolean canInspectInventory = "ADMIN".equals(role)
                || "STORE_MANAGER".equals(role)
                || "STAFF".equals(role);
        String storeIdForInv = "ADMIN".equals(role) ? null : (user != null ? user.storeId : null);

        app.getIoExecutor().execute(() -> {
            RetailhighApi api = app.getNetworkClient().getApi();
            String brandCountStr = "--";
            String catCountStr = "--";
            String inventoryText = null;
            String errorText = null;

            try {
                Response<BrandListResponse> brandsResp = api.listBrands(true, null).execute();
                if (brandsResp.isSuccessful() && brandsResp.body() != null) {
                    brandCountStr = IndiaLocaleFormatter.formatNumber(brandsResp.body().safeItems().size());
                } else {
                    errorText = ApiErrorParser.parse(brandsResp).displayMessage;
                }

                Response<CategoryListResponse> catsResp = api.listCategories(null, true).execute();
                if (catsResp.isSuccessful() && catsResp.body() != null) {
                    catCountStr = IndiaLocaleFormatter.formatNumber(catsResp.body().safeItems().size());
                } else if (errorText == null) {
                    errorText = ApiErrorParser.parse(catsResp).displayMessage;
                }

                if (canInspectInventory) {
                    Response<PagedResponse<InventoryResponse>> lowStockResp = api.listInventory(
                            storeIdForInv, null, true, "available_asc", 20, null
                    ).execute();
                    if (lowStockResp.isSuccessful() && lowStockResp.body() != null) {
                        int count = lowStockResp.body().safeItems().size();
                        boolean hasMore = lowStockResp.body().hasNext;
                        inventoryText = "Low-stock records visible: "
                                + IndiaLocaleFormatter.formatNumber(count)
                                + (hasMore ? "+" : "")
                                + (storeIdForInv != null ? " (scoped to your store)" : " (all stores)");
                    } else if (lowStockResp.code() != 401) {
                        inventoryText = ApiErrorParser.parse(lowStockResp).displayMessage;
                    }
                }
            } catch (IOException ex) {
                errorText = "Unable to connect to backend: " + ex.getMessage();
            }

            final String finalBrands = brandCountStr;
            final String finalCats = catCountStr;
            final String finalInvText = inventoryText;
            final String finalErr = errorText;

            mainHandler.post(() -> {
                if (!isAdded() || binding == null) {
                    return;
                }
                binding.dashProgress.setVisibility(View.GONE);
                binding.dashboardSwipe.setRefreshing(false);
                binding.dashBrandsCount.setText(finalBrands);
                binding.dashCategoriesCount.setText(finalCats);

                if (finalInvText != null) {
                    binding.dashInventorySummaryCard.setVisibility(View.VISIBLE);
                    binding.dashInventorySummaryText.setText(finalInvText);
                } else {
                    binding.dashInventorySummaryCard.setVisibility(View.GONE);
                }

                if (finalErr != null) {
                    binding.dashErrorText.setText(finalErr);
                    binding.dashErrorCard.setVisibility(View.VISIBLE);
                }
            });
        });
    }

    @Override
    public void onDestroyView() {
        super.onDestroyView();
        binding = null;
    }
}
