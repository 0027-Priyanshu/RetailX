package com.example.retailx.ui.inventory;

import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;
import androidx.fragment.app.Fragment;
import androidx.recyclerview.widget.LinearLayoutManager;

import com.example.retailx.R;
import com.example.retailx.RetailhighApp;
import com.example.retailx.data.model.AuthModels.UserSummary;
import com.example.retailx.data.model.InventoryModels.CreateInventoryRequest;
import com.example.retailx.data.model.InventoryModels.InventoryResponse;
import com.example.retailx.data.model.PagedResponse;
import com.example.retailx.data.model.ProductModels.ProductResponse;
import com.example.retailx.data.network.ApiErrorParser;
import com.example.retailx.databinding.DialogCreateInventoryBinding;
import com.example.retailx.databinding.DialogPatchInventoryBinding;
import com.example.retailx.databinding.FragmentInventoryBinding;
import com.example.retailx.util.CurrencyFormatter;
import com.example.retailx.util.IndiaLocaleFormatter;
import com.example.retailx.util.InventoryValidator;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.gson.JsonNull;
import com.google.gson.JsonObject;

import java.io.IOException;
import java.util.List;

import retrofit2.Response;

public class InventoryFragment extends Fragment {

    private FragmentInventoryBinding binding;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private RetailhighApp app;
    private InventoryAdapter adapter;
    private String nextCursor;
    private boolean isLoading = false;

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater,
                             @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        binding = FragmentInventoryBinding.inflate(inflater, container, false);
        return binding.getRoot();
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        app = (RetailhighApp) requireActivity().getApplication();

        adapter = new InventoryAdapter(this::showPatchInventoryDialog);
        binding.inventoryRecycler.setLayoutManager(new LinearLayoutManager(requireContext()));
        binding.inventoryRecycler.setAdapter(adapter);

        UserSummary user = app.getTokenStorage().getUser();
        String role = user != null && user.role != null ? user.role : "CUSTOMER";
        boolean isAdmin = "ADMIN".equals(role);

        binding.inventoryFilterRow.setVisibility(isAdmin ? View.VISIBLE : View.GONE);
        binding.inventoryApplyFilterButton.setOnClickListener(v -> fetchInventory(true));
        binding.inventorySwipe.setOnRefreshListener(() -> fetchInventory(true));
        binding.inventoryLoadMoreButton.setOnClickListener(v -> fetchInventory(false));
        binding.inventorySortGroup.setOnCheckedStateChangeListener((g, ids) -> fetchInventory(true));
        binding.lowStockOnlySwitch.setOnCheckedChangeListener((b, c) -> fetchInventory(true));
        binding.fabCreateInventory.setOnClickListener(v -> showCreateInventoryDialog());

        fetchInventory(true);
    }

    private String selectedSort() {
        int id = binding.inventorySortGroup.getCheckedChipId();
        if (id == R.id.chipSortExpiry) {
            return "expiry_asc";
        } else if (id == R.id.chipSortAvail) {
            return "available_asc";
        }
        return "id_asc";
    }

    private void fetchInventory(boolean reset) {
        if (isLoading || binding == null) {
            return;
        }
        if (!reset && nextCursor == null) {
            return;
        }

        UserSummary user = app.getTokenStorage().getUser();
        String role = user != null && user.role != null ? user.role : "CUSTOMER";
        String storeFilter = null;
        if ("ADMIN".equals(role) && binding.inventoryStoreFilterInput.getText() != null) {
            String raw = binding.inventoryStoreFilterInput.getText().toString().trim();
            if (!raw.isEmpty()) {
                if (!InventoryValidator.isValidUuid(raw)) {
                    showInventoryState("Store ID filter must be a valid UUID.");
                    binding.inventorySwipe.setRefreshing(false);
                    return;
                }
                storeFilter = raw;
            }
        }

        isLoading = true;
        binding.inventoryStateCard.setVisibility(View.GONE);
        if (!binding.inventorySwipe.isRefreshing()) {
            binding.inventoryProgress.setVisibility(View.VISIBLE);
        }

        boolean lowStockOnly = binding.lowStockOnlySwitch.isChecked();
        String sort = selectedSort();
        String cursorParam = reset ? null : nextCursor;
        String finalStore = storeFilter;

        app.getIoExecutor().execute(() -> {
            try {
                Response<PagedResponse<InventoryResponse>> resp = app.getNetworkClient().getApi()
                        .listInventory(
                                finalStore,
                                null,
                                lowStockOnly ? Boolean.TRUE : null,
                                sort,
                                20,
                                cursorParam
                        ).execute();

                mainHandler.post(() -> {
                    if (!isAdded() || binding == null) {
                        return;
                    }
                    isLoading = false;
                    binding.inventoryProgress.setVisibility(View.GONE);
                    binding.inventorySwipe.setRefreshing(false);

                    if (resp.isSuccessful() && resp.body() != null) {
                        List<InventoryResponse> items = resp.body().safeItems();
                        if (reset) {
                            adapter.replaceItems(items);
                        } else {
                            adapter.appendItems(items);
                        }
                        if (resp.body().hasNext && resp.body().nextCursor != null) {
                            nextCursor = resp.body().nextCursor;
                            binding.inventoryLoadMoreButton.setVisibility(View.VISIBLE);
                        } else {
                            nextCursor = null;
                            binding.inventoryLoadMoreButton.setVisibility(View.GONE);
                        }

                        if (adapter.getItemCount() == 0) {
                            showInventoryState("No inventory records match the current filter.");
                        }
                    } else {
                        ApiErrorParser.ParsedError err = ApiErrorParser.parse(resp);
                        showInventoryState(err.displayMessage);
                    }
                });
            } catch (IOException ex) {
                mainHandler.post(() -> {
                    if (!isAdded() || binding == null) {
                        return;
                    }
                    isLoading = false;
                    binding.inventoryProgress.setVisibility(View.GONE);
                    binding.inventorySwipe.setRefreshing(false);
                    showInventoryState("Network error: " + ex.getMessage());
                });
            }
        });
    }

    private void showInventoryState(String message) {
        if (binding == null) {
            return;
        }
        binding.inventoryStateText.setText(message);
        binding.inventoryStateCard.setVisibility(View.VISIBLE);
    }

    private void showCreateInventoryDialog() {
        DialogCreateInventoryBinding dlgBinding = DialogCreateInventoryBinding.inflate(getLayoutInflater());
        UserSummary user = app.getTokenStorage().getUser();
        String role = user != null && user.role != null ? user.role : "CUSTOMER";
        boolean isAdmin = "ADMIN".equals(role);

        if (isAdmin) {
            dlgBinding.createInvStoreLayout.setHint("Store UUID *");
            if (binding.inventoryStoreFilterInput.getText() != null) {
                dlgBinding.createInvStoreId.setText(binding.inventoryStoreFilterInput.getText().toString().trim());
            }
        } else {
            dlgBinding.createInvStoreLayout.setHint("Assigned Store UUID (auto-scoped)");
            dlgBinding.createInvStoreId.setText(user != null && user.storeId != null ? user.storeId : "");
            dlgBinding.createInvStoreId.setEnabled(false);
        }

        dlgBinding.btnPickInvProduct.setOnClickListener(v -> showProductPickerDialog(dlgBinding));

        AlertDialog dialog = new MaterialAlertDialogBuilder(requireContext())
                .setTitle("Create Store Inventory")
                .setView(dlgBinding.getRoot())
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Create", null)
                .create();

        dialog.setOnShowListener(d -> dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            String storeIdRaw = dlgBinding.createInvStoreId.getText() != null
                    ? dlgBinding.createInvStoreId.getText().toString().trim() : "";
            String productIdRaw = dlgBinding.createInvProductId.getText() != null
                    ? dlgBinding.createInvProductId.getText().toString().trim() : "";
            String qtyRaw = dlgBinding.createInvQtyOnHand.getText() != null
                    ? dlgBinding.createInvQtyOnHand.getText().toString().trim() : "";
            String resRaw = dlgBinding.createInvReserved.getText() != null
                    ? dlgBinding.createInvReserved.getText().toString().trim() : "";
            String reorderRaw = dlgBinding.createInvReorder.getText() != null
                    ? dlgBinding.createInvReorder.getText().toString().trim() : "";
            String expiryRaw = dlgBinding.createInvExpiry.getText() != null
                    ? dlgBinding.createInvExpiry.getText().toString().trim() : "";
            String aisleRaw = dlgBinding.createInvAisle.getText() != null
                    ? dlgBinding.createInvAisle.getText().toString().trim() : "";

            String validationError = InventoryValidator.validateCreate(
                    isAdmin, storeIdRaw, productIdRaw, qtyRaw, resRaw, reorderRaw, expiryRaw, aisleRaw
            );
            if (validationError != null) {
                Toast.makeText(requireContext(), validationError, Toast.LENGTH_LONG).show();
                return;
            }

            CreateInventoryRequest req = new CreateInventoryRequest();
            req.storeId = isAdmin ? storeIdRaw : null;
            req.productId = productIdRaw;
            req.quantityOnHand = Integer.parseInt(qtyRaw);
            req.reservedQuantity = InventoryValidator.isBlank(resRaw) ? null : Integer.parseInt(resRaw);
            req.reorderThreshold = InventoryValidator.isBlank(reorderRaw) ? null : Integer.parseInt(reorderRaw);
            req.expiryDate = InventoryValidator.isBlank(expiryRaw) ? null : expiryRaw;
            req.aisleLocation = InventoryValidator.isBlank(aisleRaw) ? null : aisleRaw;

            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setEnabled(false);
            app.getIoExecutor().execute(() -> {
                try {
                    Response<InventoryResponse> resp = app.getNetworkClient().getApi()
                            .createInventory(req)
                            .execute();
                    mainHandler.post(() -> {
                        if (!isAdded()) {
                            return;
                        }
                        if (resp.isSuccessful() && resp.body() != null) {
                            dialog.dismiss();
                            Toast.makeText(requireContext(), "Inventory record created.", Toast.LENGTH_SHORT).show();
                            fetchInventory(true);
                        } else {
                            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setEnabled(true);
                            ApiErrorParser.ParsedError err = ApiErrorParser.parse(resp);
                            Toast.makeText(requireContext(), err.displayMessage, Toast.LENGTH_LONG).show();
                        }
                    });
                } catch (IOException ex) {
                    mainHandler.post(() -> {
                        if (!isAdded()) {
                            return;
                        }
                        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setEnabled(true);
                        Toast.makeText(requireContext(), "Network error: " + ex.getMessage(), Toast.LENGTH_LONG).show();
                    });
                }
            });
        }));
        dialog.show();
    }

    private void showProductPickerDialog(DialogCreateInventoryBinding targetBinding) {
        app.getIoExecutor().execute(() -> {
            try {
                Response<PagedResponse<ProductResponse>> resp = app.getNetworkClient().getApi()
                        .searchProducts(null, "auto", null, null, null, null, null, null, 25, null)
                        .execute();
                mainHandler.post(() -> {
                    if (!isAdded()) {
                        return;
                    }
                    if (!resp.isSuccessful() || resp.body() == null || resp.body().safeItems().isEmpty()) {
                        Toast.makeText(requireContext(), "No products available to pick.", Toast.LENGTH_SHORT).show();
                        return;
                    }
                    List<ProductResponse> products = resp.body().safeItems();
                    String[] labels = new String[products.size()];
                    for (int i = 0; i < products.size(); i++) {
                        ProductResponse p = products.get(i);
                        labels[i] = p.name + " (" + p.sku + " • "
                                + CurrencyFormatter.formatPaise(p.sellingPricePaise) + ")";
                    }
                    new MaterialAlertDialogBuilder(requireContext())
                            .setTitle("Select Product")
                            .setItems(labels, (d, which) -> targetBinding.createInvProductId.setText(products.get(which).id))
                            .show();
                });
            } catch (IOException ex) {
                mainHandler.post(() -> {
                    if (isAdded()) {
                        Toast.makeText(requireContext(), "Failed to load products: " + ex.getMessage(), Toast.LENGTH_SHORT).show();
                    }
                });
            }
        });
    }

    private void showPatchInventoryDialog(InventoryResponse item) {
        DialogPatchInventoryBinding dlgBinding = DialogPatchInventoryBinding.inflate(getLayoutInflater());
        String expiryDisplay = item.expiryDate != null && !item.expiryDate.isEmpty()
                ? IndiaLocaleFormatter.formatIsoDate(item.expiryDate)
                : "None";
        String updatedDisplay = item.updatedAt != null && !item.updatedAt.isEmpty()
                ? ("\nUpdated: " + IndiaLocaleFormatter.formatIsoTimestampIst(item.updatedAt))
                : "";
        dlgBinding.patchInvCurrentSummary.setText(
                "Product: " + item.productId
                        + "\nOn Hand: " + IndiaLocaleFormatter.formatNumber(item.quantityOnHand)
                        + "  |  Reserved: " + IndiaLocaleFormatter.formatNumber(item.reservedQuantity)
                        + "  |  Available: " + IndiaLocaleFormatter.formatNumber(item.availableQuantity)
                        + "  |  Version: " + IndiaLocaleFormatter.formatNumber(item.version)
                        + "\nExpiry: " + expiryDisplay
                        + updatedDisplay
        );
        dlgBinding.patchInvReorder.setHint(
                "Reorder Threshold (current: " + IndiaLocaleFormatter.formatNumber(item.reorderThreshold) + ")");
        if (item.expiryDate != null) {
            dlgBinding.patchInvExpiry.setText(item.expiryDate);
        }
        if (item.aisleLocation != null) {
            dlgBinding.patchInvAisle.setText(item.aisleLocation);
        }

        dlgBinding.patchInvClearExpiry.setOnCheckedChangeListener((b, checked) -> dlgBinding.patchInvExpiry.setEnabled(!checked));
        dlgBinding.patchInvClearAisle.setOnCheckedChangeListener((b, checked) -> dlgBinding.patchInvAisle.setEnabled(!checked));

        AlertDialog dialog = new MaterialAlertDialogBuilder(requireContext())
                .setTitle("Adjust Inventory")
                .setView(dlgBinding.getRoot())
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Apply PATCH", null)
                .create();

        dialog.setOnShowListener(d -> dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            String qtyDeltaRaw = dlgBinding.patchInvQtyDelta.getText() != null
                    ? dlgBinding.patchInvQtyDelta.getText().toString().trim() : "";
            String resDeltaRaw = dlgBinding.patchInvReservedDelta.getText() != null
                    ? dlgBinding.patchInvReservedDelta.getText().toString().trim() : "";
            String reorderRaw = dlgBinding.patchInvReorder.getText() != null
                    ? dlgBinding.patchInvReorder.getText().toString().trim() : "";
            String expiryRaw = dlgBinding.patchInvExpiry.getText() != null
                    ? dlgBinding.patchInvExpiry.getText().toString().trim() : "";
            String aisleRaw = dlgBinding.patchInvAisle.getText() != null
                    ? dlgBinding.patchInvAisle.getText().toString().trim() : "";
            boolean clearExpiry = dlgBinding.patchInvClearExpiry.isChecked();
            boolean clearAisle = dlgBinding.patchInvClearAisle.isChecked();

            String validationError = InventoryValidator.validatePatch(
                    qtyDeltaRaw, resDeltaRaw, reorderRaw, expiryRaw, clearExpiry, aisleRaw, clearAisle
            );
            if (validationError != null) {
                Toast.makeText(requireContext(), validationError, Toast.LENGTH_LONG).show();
                return;
            }

            JsonObject body = new JsonObject();
            if (!InventoryValidator.isBlank(qtyDeltaRaw)) {
                body.addProperty("quantity_delta", Integer.parseInt(qtyDeltaRaw));
            }
            if (!InventoryValidator.isBlank(resDeltaRaw)) {
                body.addProperty("reserved_delta", Integer.parseInt(resDeltaRaw));
            }
            if (!InventoryValidator.isBlank(reorderRaw)) {
                body.addProperty("reorder_threshold", Integer.parseInt(reorderRaw));
            }
            if (clearExpiry) {
                body.add("expiry_date", JsonNull.INSTANCE);
            } else if (!InventoryValidator.isBlank(expiryRaw)) {
                body.addProperty("expiry_date", expiryRaw);
            }
            if (clearAisle) {
                body.add("aisle_location", JsonNull.INSTANCE);
            } else if (!InventoryValidator.isBlank(aisleRaw)) {
                body.addProperty("aisle_location", aisleRaw);
            }
            if (dlgBinding.patchInvUseExpectedVersion.isChecked()) {
                body.addProperty("expected_version", item.version);
            }

            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setEnabled(false);
            app.getIoExecutor().execute(() -> {
                try {
                    Response<InventoryResponse> resp = app.getNetworkClient().getApi()
                            .patchInventory(item.id, body)
                            .execute();
                    mainHandler.post(() -> {
                        if (!isAdded()) {
                            return;
                        }
                        if (resp.isSuccessful() && resp.body() != null) {
                            dialog.dismiss();
                            adapter.updateItem(resp.body());
                            Toast.makeText(requireContext(),
                                    "Updated! New on-hand: "
                                            + IndiaLocaleFormatter.formatNumber(resp.body().quantityOnHand)
                                            + ", available: "
                                            + IndiaLocaleFormatter.formatNumber(resp.body().availableQuantity),
                                    Toast.LENGTH_SHORT).show();
                        } else {
                            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setEnabled(true);
                            ApiErrorParser.ParsedError err = ApiErrorParser.parse(resp);
                            if (err.isVersionConflict()) {
                                dialog.dismiss();
                                showConflictReloadDialog(item.id, err.displayMessage);
                            } else {
                                Toast.makeText(requireContext(), err.displayMessage, Toast.LENGTH_LONG).show();
                            }
                        }
                    });
                } catch (IOException ex) {
                    mainHandler.post(() -> {
                        if (!isAdded()) {
                            return;
                        }
                        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setEnabled(true);
                        Toast.makeText(requireContext(), "Network error: " + ex.getMessage(), Toast.LENGTH_LONG).show();
                    });
                }
            });
        }));
        dialog.show();
    }

    private void showConflictReloadDialog(String inventoryId, String message) {
        new MaterialAlertDialogBuilder(requireContext())
                .setTitle("Version Conflict (409)")
                .setMessage(message)
                .setNegativeButton("Close", null)
                .setPositiveButton("Reload Item", (d, w) -> reloadSingleInventory(inventoryId))
                .show();
    }

    private void reloadSingleInventory(String inventoryId) {
        app.getIoExecutor().execute(() -> {
            try {
                Response<InventoryResponse> resp = app.getNetworkClient().getApi()
                        .getInventory(inventoryId)
                        .execute();
                mainHandler.post(() -> {
                    if (!isAdded()) {
                        return;
                    }
                    if (resp.isSuccessful() && resp.body() != null) {
                        adapter.updateItem(resp.body());
                        showPatchInventoryDialog(resp.body());
                    } else {
                        fetchInventory(true);
                    }
                });
            } catch (IOException ignored) {
                mainHandler.post(() -> {
                    if (isAdded()) {
                        fetchInventory(true);
                    }
                });
            }
        });
    }

    @Override
    public void onDestroyView() {
        super.onDestroyView();
        binding = null;
    }
}
