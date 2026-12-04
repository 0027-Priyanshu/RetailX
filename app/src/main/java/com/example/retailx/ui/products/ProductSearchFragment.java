package com.example.retailx.ui.products;

import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;
import androidx.recyclerview.widget.LinearLayoutManager;

import com.example.retailx.R;
import com.example.retailx.RetailhighApp;
import com.example.retailx.data.model.AuthModels.UserSummary;
import com.example.retailx.data.model.PagedResponse;
import com.example.retailx.data.model.ProductModels.ProductResponse;
import com.example.retailx.data.network.ApiErrorParser;
import com.example.retailx.databinding.FragmentProductSearchBinding;
import com.example.retailx.util.InventoryValidator;

import java.io.IOException;
import java.util.List;

import retrofit2.Response;

public class ProductSearchFragment extends Fragment {

    private FragmentProductSearchBinding binding;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private RetailhighApp app;
    private ProductAdapter adapter;
    private String nextCursor;
    private boolean isLoading = false;

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater,
                             @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        binding = FragmentProductSearchBinding.inflate(inflater, container, false);
        return binding.getRoot();
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        app = (RetailhighApp) requireActivity().getApplication();

        adapter = new ProductAdapter(this::openProductDetails);
        binding.productsRecycler.setLayoutManager(new LinearLayoutManager(requireContext()));
        binding.productsRecycler.setAdapter(adapter);

        UserSummary user = app.getTokenStorage().getUser();
        String role = user != null && user.role != null ? user.role : "CUSTOMER";
        boolean fixedStoreRole = "STAFF".equals(role) || "STORE_MANAGER".equals(role);
        if (fixedStoreRole) {
            binding.productStoreFilterLayout.setVisibility(View.GONE);
        } else {
            binding.productStoreFilterLayout.setVisibility(View.VISIBLE);
        }

        binding.searchButton.setOnClickListener(v -> fetchProducts(true));
        binding.searchQueryInput.setOnEditorActionListener((v, actionId, event) -> {
            if (actionId == EditorInfo.IME_ACTION_SEARCH) {
                fetchProducts(true);
                return true;
            }
            return false;
        });
        binding.productsSwipe.setOnRefreshListener(() -> fetchProducts(true));
        binding.productsLoadMoreButton.setOnClickListener(v -> fetchProducts(false));
        binding.modeChipGroup.setOnCheckedStateChangeListener((group, checkedIds) -> fetchProducts(true));
        binding.inStockOnlySwitch.setOnCheckedChangeListener((btn, checked) -> fetchProducts(true));

        fetchProducts(true);
    }

    private void openProductDetails(ProductResponse product) {
        Intent intent = new Intent(requireContext(), ProductDetailActivity.class);
        intent.putExtra(ProductDetailActivity.EXTRA_PRODUCT, product);
        String storeId = resolveRequestedStoreId();
        if (storeId != null) {
            intent.putExtra(ProductDetailActivity.EXTRA_STORE_ID, storeId);
        }
        startActivity(intent);
    }

    private String resolveRequestedStoreId() {
        if (binding.productStoreFilterLayout.getVisibility() != View.VISIBLE) {
            UserSummary user = app.getTokenStorage().getUser();
            return user != null ? user.storeId : null;
        }
        String raw = binding.productStoreIdInput.getText() != null
                ? binding.productStoreIdInput.getText().toString().trim()
                : "";
        return raw.isEmpty() ? null : raw;
    }

    private String selectedMode() {
        int checkedId = binding.modeChipGroup.getCheckedChipId();
        if (checkedId == R.id.chipModeExact) {
            return "exact";
        } else if (checkedId == R.id.chipModeFts) {
            return "fts";
        } else if (checkedId == R.id.chipModeFuzzy) {
            return "fuzzy";
        }
        return "auto";
    }

    private void fetchProducts(boolean reset) {
        if (isLoading || binding == null) {
            return;
        }
        if (!reset && nextCursor == null) {
            return;
        }

        String storeId = resolveRequestedStoreId();
        if (storeId != null && !InventoryValidator.isValidUuid(storeId)) {
            showProductState("Store ID filter must be a valid UUID.");
            binding.productsSwipe.setRefreshing(false);
            return;
        }

        boolean inStockOnly = binding.inStockOnlySwitch.isChecked();
        UserSummary user = app.getTokenStorage().getUser();
        String role = user != null && user.role != null ? user.role : "CUSTOMER";
        if (inStockOnly && ("ADMIN".equals(role) || "CUSTOMER".equals(role)) && storeId == null) {
            showProductState("Enter a Store ID (UUID) above to filter 'In stock' for " + role + ".");
            binding.productsSwipe.setRefreshing(false);
            return;
        }

        isLoading = true;
        binding.productsStateCard.setVisibility(View.GONE);
        if (!binding.productsSwipe.isRefreshing()) {
            binding.productsProgress.setVisibility(View.VISIBLE);
        }

        String q = binding.searchQueryInput.getText() != null
                ? binding.searchQueryInput.getText().toString().trim()
                : "";
        String queryParam = q.isEmpty() ? null : q;
        String mode = selectedMode();
        Boolean fuzzy = "fuzzy".equals(mode) ? Boolean.TRUE : null;
        String cursorParam = reset ? null : nextCursor;
        String storeParam = ("ADMIN".equals(role) || "CUSTOMER".equals(role)) ? storeId : null;

        app.getIoExecutor().execute(() -> {
            try {
                Response<PagedResponse<ProductResponse>> resp = app.getNetworkClient().getApi()
                        .searchProducts(
                                queryParam,
                                mode,
                                fuzzy,
                                null,
                                null,
                                storeParam,
                                inStockOnly ? Boolean.TRUE : null,
                                null,
                                20,
                                cursorParam
                        ).execute();

                mainHandler.post(() -> {
                    if (!isAdded() || binding == null) {
                        return;
                    }
                    isLoading = false;
                    binding.productsProgress.setVisibility(View.GONE);
                    binding.productsSwipe.setRefreshing(false);

                    if (resp.isSuccessful() && resp.body() != null) {
                        List<ProductResponse> items = resp.body().safeItems();
                        if (reset) {
                            adapter.replaceItems(items);
                        } else {
                            adapter.appendItems(items);
                        }
                        if (resp.body().hasNext && resp.body().nextCursor != null) {
                            nextCursor = resp.body().nextCursor;
                            binding.productsLoadMoreButton.setVisibility(View.VISIBLE);
                        } else {
                            nextCursor = null;
                            binding.productsLoadMoreButton.setVisibility(View.GONE);
                        }

                        if (adapter.getItemCount() == 0) {
                            showProductState("No matching products found.");
                        }
                    } else {
                        ApiErrorParser.ParsedError err = ApiErrorParser.parse(resp);
                        showProductState(err.displayMessage);
                    }
                });
            } catch (IOException ex) {
                mainHandler.post(() -> {
                    if (!isAdded() || binding == null) {
                        return;
                    }
                    isLoading = false;
                    binding.productsProgress.setVisibility(View.GONE);
                    binding.productsSwipe.setRefreshing(false);
                    showProductState("Network failure: " + ex.getMessage());
                });
            }
        });
    }

    private void showProductState(String message) {
        if (binding == null) {
            return;
        }
        binding.productsStateText.setText(message);
        binding.productsStateCard.setVisibility(View.VISIBLE);
    }

    @Override
    public void onDestroyView() {
        super.onDestroyView();
        binding = null;
    }
}
