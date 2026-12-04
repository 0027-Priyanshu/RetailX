package com.example.retailx.ui.admin;

import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;
import androidx.fragment.app.Fragment;
import androidx.recyclerview.widget.LinearLayoutManager;

import com.example.retailx.RetailhighApp;
import com.example.retailx.data.model.PagedResponse;
import com.example.retailx.data.model.StoreModels.CreateStoreRequest;
import com.example.retailx.data.model.StoreModels.StoreResponse;
import com.example.retailx.data.network.ApiErrorParser;
import com.example.retailx.databinding.DialogStoreFormBinding;
import com.example.retailx.databinding.FragmentStoreManagementBinding;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.gson.JsonNull;
import com.google.gson.JsonObject;

import java.io.IOException;
import java.util.List;
import java.util.regex.Pattern;

import retrofit2.Response;

public class StoreManagementFragment extends Fragment {

    private static final Pattern PINCODE_PATTERN = Pattern.compile("^[1-9][0-9]{5}$");

    private FragmentStoreManagementBinding binding;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private RetailhighApp app;
    private StoreAdapter adapter;
    private String nextCursor;
    private boolean isLoading = false;

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater,
                             @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        binding = FragmentStoreManagementBinding.inflate(inflater, container, false);
        return binding.getRoot();
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        app = (RetailhighApp) requireActivity().getApplication();

        adapter = new StoreAdapter(store -> showStoreFormDialog(store));
        binding.storesRecycler.setLayoutManager(new LinearLayoutManager(requireContext()));
        binding.storesRecycler.setAdapter(adapter);

        binding.storeSearchButton.setOnClickListener(v -> fetchStores(true));
        binding.storeSearchInput.setOnEditorActionListener((v, actionId, event) -> {
            if (actionId == EditorInfo.IME_ACTION_SEARCH) {
                fetchStores(true);
                return true;
            }
            return false;
        });
        binding.storeActiveOnlySwitch.setOnCheckedChangeListener((b, c) -> fetchStores(true));
        binding.storesSwipe.setOnRefreshListener(() -> fetchStores(true));
        binding.storesLoadMoreButton.setOnClickListener(v -> fetchStores(false));
        binding.fabCreateStore.setOnClickListener(v -> showStoreFormDialog(null));

        fetchStores(true);
    }

    private void fetchStores(boolean reset) {
        if (isLoading || binding == null) {
            return;
        }
        if (!reset && nextCursor == null) {
            return;
        }

        isLoading = true;
        binding.storesStateCard.setVisibility(View.GONE);
        if (!binding.storesSwipe.isRefreshing()) {
            binding.storesProgress.setVisibility(View.VISIBLE);
        }

        String q = binding.storeSearchInput.getText() != null
                ? binding.storeSearchInput.getText().toString().trim()
                : "";
        String qParam = q.isEmpty() ? null : q;
        Boolean activeOnly = binding.storeActiveOnlySwitch.isChecked() ? Boolean.TRUE : null;
        String cursorParam = reset ? null : nextCursor;

        app.getIoExecutor().execute(() -> {
            try {
                Response<PagedResponse<StoreResponse>> resp = app.getNetworkClient().getApi()
                        .listStores(activeOnly, null, qParam, "name_asc", 20, cursorParam)
                        .execute();

                mainHandler.post(() -> {
                    if (!isAdded() || binding == null) {
                        return;
                    }
                    isLoading = false;
                    binding.storesProgress.setVisibility(View.GONE);
                    binding.storesSwipe.setRefreshing(false);

                    if (resp.isSuccessful() && resp.body() != null) {
                        List<StoreResponse> items = resp.body().safeItems();
                        if (reset) {
                            adapter.replaceItems(items);
                        } else {
                            adapter.appendItems(items);
                        }
                        if (resp.body().hasNext && resp.body().nextCursor != null) {
                            nextCursor = resp.body().nextCursor;
                            binding.storesLoadMoreButton.setVisibility(View.VISIBLE);
                        } else {
                            nextCursor = null;
                            binding.storesLoadMoreButton.setVisibility(View.GONE);
                        }
                        if (adapter.getItemCount() == 0) {
                            showStoresState("No stores found.");
                        }
                    } else {
                        ApiErrorParser.ParsedError err = ApiErrorParser.parse(resp);
                        showStoresState(err.displayMessage);
                    }
                });
            } catch (IOException ex) {
                mainHandler.post(() -> {
                    if (!isAdded() || binding == null) {
                        return;
                    }
                    isLoading = false;
                    binding.storesProgress.setVisibility(View.GONE);
                    binding.storesSwipe.setRefreshing(false);
                    showStoresState("Network error: " + ex.getMessage());
                });
            }
        });
    }

    private void showStoresState(String message) {
        if (binding == null) {
            return;
        }
        binding.storesStateText.setText(message);
        binding.storesStateCard.setVisibility(View.VISIBLE);
    }

    private void showStoreFormDialog(@Nullable StoreResponse existing) {
        DialogStoreFormBinding form = DialogStoreFormBinding.inflate(getLayoutInflater());
        boolean isEdit = existing != null;

        if (isEdit) {
            form.storeFormCode.setText(existing.code);
            form.storeFormName.setText(existing.name);
            form.storeFormPhone.setText(existing.phone);
            form.storeFormEmail.setText(existing.email != null ? existing.email : "");
            form.storeFormAddress1.setText(existing.addressLine1);
            form.storeFormAddress2.setText(existing.addressLine2 != null ? existing.addressLine2 : "");
            form.storeFormLandmark.setText(existing.landmark != null ? existing.landmark : "");
            form.storeFormLocality.setText(existing.locality);
            form.storeFormCity.setText(existing.city);
            form.storeFormDistrict.setText(existing.district);
            form.storeFormState.setText(existing.state);
            form.storeFormPincode.setText(existing.pincode);
            form.storeFormTimezone.setText(existing.timezone != null ? existing.timezone : "Asia/Kolkata");
            form.storeFormActive.setChecked(existing.isActive);
        }

        AlertDialog dialog = new MaterialAlertDialogBuilder(requireContext())
                .setTitle(isEdit ? "Edit Store" : "Create Store")
                .setView(form.getRoot())
                .setNegativeButton("Cancel", null)
                .setPositiveButton(isEdit ? "Save Changes" : "Create", null)
                .create();

        dialog.setOnShowListener(d -> dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            String code = textOf(form.storeFormCode);
            String name = textOf(form.storeFormName);
            String phone = textOf(form.storeFormPhone);
            String email = textOf(form.storeFormEmail);
            String addr1 = textOf(form.storeFormAddress1);
            String addr2 = textOf(form.storeFormAddress2);
            String landmark = textOf(form.storeFormLandmark);
            String locality = textOf(form.storeFormLocality);
            String city = textOf(form.storeFormCity);
            String district = textOf(form.storeFormDistrict);
            String state = textOf(form.storeFormState);
            String pincode = textOf(form.storeFormPincode);
            String timezone = textOf(form.storeFormTimezone);
            boolean active = form.storeFormActive.isChecked();

            if (code.isEmpty() || name.isEmpty() || phone.isEmpty() || addr1.isEmpty()
                    || locality.isEmpty() || city.isEmpty() || district.isEmpty() || state.isEmpty()) {
                Toast.makeText(requireContext(), "Please fill all required (*) fields.", Toast.LENGTH_LONG).show();
                return;
            }
            if (!PINCODE_PATTERN.matcher(pincode).matches()) {
                Toast.makeText(requireContext(), "Pincode must be a valid 6-digit Indian pincode.", Toast.LENGTH_LONG).show();
                return;
            }

            if (!isEdit) {
                CreateStoreRequest req = new CreateStoreRequest();
                req.code = code;
                req.name = name;
                req.phone = phone;
                req.email = email.isEmpty() ? null : email;
                req.addressLine1 = addr1;
                req.addressLine2 = addr2.isEmpty() ? null : addr2;
                req.landmark = landmark.isEmpty() ? null : landmark;
                req.locality = locality;
                req.city = city;
                req.district = district;
                req.state = state;
                req.pincode = pincode;
                req.timezone = timezone.isEmpty() ? "Asia/Kolkata" : timezone;
                req.isActive = active;
                submitCreateStore(dialog, req);
            } else {
                JsonObject patch = buildStorePatch(
                        existing, code, name, phone, email, addr1, addr2, landmark,
                        locality, city, district, state, pincode, timezone, active
                );
                if (patch.size() == 0) {
                    Toast.makeText(requireContext(), "No changes detected.", Toast.LENGTH_SHORT).show();
                    return;
                }
                if (existing.isActive && !active) {
                    new MaterialAlertDialogBuilder(requireContext())
                            .setTitle("Deactivate Store?")
                            .setMessage("Deactivating '" + existing.name + "' will block inventory operations for this store. Continue?")
                            .setNegativeButton("Keep Active", null)
                            .setPositiveButton("Deactivate", (cd, cw) -> submitUpdateStore(dialog, existing.id, patch))
                            .show();
                } else {
                    submitUpdateStore(dialog, existing.id, patch);
                }
            }
        }));
        dialog.show();
    }

    private JsonObject buildStorePatch(
            StoreResponse existing,
            String code,
            String name,
            String phone,
            String email,
            String addr1,
            String addr2,
            String landmark,
            String locality,
            String city,
            String district,
            String state,
            String pincode,
            String timezone,
            boolean active
    ) {
        JsonObject patch = new JsonObject();
        if (!code.equals(safe(existing.code))) patch.addProperty("code", code);
        if (!name.equals(safe(existing.name))) patch.addProperty("name", name);
        if (!phone.equals(safe(existing.phone))) patch.addProperty("phone", phone);
        addNullableStringDiff(patch, "email", existing.email, email);
        if (!addr1.equals(safe(existing.addressLine1))) patch.addProperty("address_line1", addr1);
        addNullableStringDiff(patch, "address_line2", existing.addressLine2, addr2);
        addNullableStringDiff(patch, "landmark", existing.landmark, landmark);
        if (!locality.equals(safe(existing.locality))) patch.addProperty("locality", locality);
        if (!city.equals(safe(existing.city))) patch.addProperty("city", city);
        if (!district.equals(safe(existing.district))) patch.addProperty("district", district);
        if (!state.equals(safe(existing.state))) patch.addProperty("state", state);
        if (!pincode.equals(safe(existing.pincode))) patch.addProperty("pincode", pincode);
        if (!timezone.isEmpty() && !timezone.equals(safe(existing.timezone))) {
            patch.addProperty("timezone", timezone);
        }
        if (active != existing.isActive) patch.addProperty("is_active", active);
        return patch;
    }

    private static void addNullableStringDiff(JsonObject patch, String key, String oldVal, String newVal) {
        String oldSafe = safe(oldVal);
        if (!newVal.equals(oldSafe)) {
            if (newVal.isEmpty()) {
                patch.add(key, JsonNull.INSTANCE);
            } else {
                patch.addProperty(key, newVal);
            }
        }
    }

    private void submitCreateStore(AlertDialog dialog, CreateStoreRequest req) {
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setEnabled(false);
        app.getIoExecutor().execute(() -> {
            try {
                Response<StoreResponse> resp = app.getNetworkClient().getApi().createStore(req).execute();
                mainHandler.post(() -> {
                    if (!isAdded()) return;
                    if (resp.isSuccessful() && resp.body() != null) {
                        dialog.dismiss();
                        Toast.makeText(requireContext(), "Store created.", Toast.LENGTH_SHORT).show();
                        fetchStores(true);
                    } else {
                        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setEnabled(true);
                        Toast.makeText(requireContext(), ApiErrorParser.parse(resp).displayMessage, Toast.LENGTH_LONG).show();
                    }
                });
            } catch (IOException ex) {
                mainHandler.post(() -> {
                    if (!isAdded()) return;
                    dialog.getButton(AlertDialog.BUTTON_POSITIVE).setEnabled(true);
                    Toast.makeText(requireContext(), "Network error: " + ex.getMessage(), Toast.LENGTH_LONG).show();
                });
            }
        });
    }

    private void submitUpdateStore(AlertDialog dialog, String storeId, JsonObject patch) {
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setEnabled(false);
        app.getIoExecutor().execute(() -> {
            try {
                Response<StoreResponse> resp = app.getNetworkClient().getApi()
                        .updateStore(storeId, patch)
                        .execute();
                mainHandler.post(() -> {
                    if (!isAdded()) return;
                    if (resp.isSuccessful() && resp.body() != null) {
                        dialog.dismiss();
                        adapter.updateItem(resp.body());
                        Toast.makeText(requireContext(), "Store updated.", Toast.LENGTH_SHORT).show();
                    } else {
                        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setEnabled(true);
                        Toast.makeText(requireContext(), ApiErrorParser.parse(resp).displayMessage, Toast.LENGTH_LONG).show();
                    }
                });
            } catch (IOException ex) {
                mainHandler.post(() -> {
                    if (!isAdded()) return;
                    dialog.getButton(AlertDialog.BUTTON_POSITIVE).setEnabled(true);
                    Toast.makeText(requireContext(), "Network error: " + ex.getMessage(), Toast.LENGTH_LONG).show();
                });
            }
        });
    }

    private static String textOf(android.widget.EditText et) {
        return et.getText() != null ? et.getText().toString().trim() : "";
    }

    private static String safe(String s) {
        return s != null ? s : "";
    }

    @Override
    public void onDestroyView() {
        super.onDestroyView();
        binding = null;
    }
}
