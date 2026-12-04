package com.example.retailx.ui.admin;

import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.Patterns;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import android.widget.EditText;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;
import androidx.fragment.app.Fragment;

import com.example.retailx.R;
import com.example.retailx.RetailhighApp;
import com.example.retailx.data.model.PagedResponse;
import com.example.retailx.data.model.StoreModels.StoreResponse;
import com.example.retailx.data.model.UserModels.CreateUserRequest;
import com.example.retailx.data.model.UserModels.UserResponse;
import com.example.retailx.data.network.ApiErrorParser;
import com.example.retailx.databinding.FragmentUserManagementBinding;
import com.example.retailx.util.IndiaLocaleFormatter;
import com.example.retailx.util.InventoryValidator;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.gson.JsonNull;
import com.google.gson.JsonObject;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

import retrofit2.Response;

public class UserManagementFragment extends Fragment {

    private static final String[] ROLES = {"STAFF", "STORE_MANAGER", "CUSTOMER", "ADMIN"};
    private static final String[] UPDATE_ROLES = {"(Keep current)", "STAFF", "STORE_MANAGER", "CUSTOMER", "ADMIN"};
    private static final String[] ACTIVE_OPTIONS = {"(Keep current)", "Active (true)", "Inactive (false)"};
    private static final List<UserResponse> SESSION_RECENT_USERS = new ArrayList<>();

    private FragmentUserManagementBinding binding;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private RetailhighApp app;

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater,
                             @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        binding = FragmentUserManagementBinding.inflate(inflater, container, false);
        return binding.getRoot();
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        app = (RetailhighApp) requireActivity().getApplication();

        binding.createUserRoleDropdown.setAdapter(new ArrayAdapter<>(
                requireContext(), android.R.layout.simple_list_item_1, ROLES));
        binding.createUserRoleDropdown.setText(ROLES[0], false);

        binding.updateUserRoleDropdown.setAdapter(new ArrayAdapter<>(
                requireContext(), android.R.layout.simple_list_item_1, UPDATE_ROLES));
        binding.updateUserRoleDropdown.setText(UPDATE_ROLES[0], false);

        binding.updateUserActiveDropdown.setAdapter(new ArrayAdapter<>(
                requireContext(), android.R.layout.simple_list_item_1, ACTIVE_OPTIONS));
        binding.updateUserActiveDropdown.setText(ACTIVE_OPTIONS[0], false);

        binding.btnPickCreateUserStore.setOnClickListener(v -> showStorePicker(binding.createUserStoreId));
        binding.btnPickUpdateUserStore.setOnClickListener(v -> showStorePicker(binding.updateUserStoreId));
        binding.btnPickRecentUser.setOnClickListener(v -> showRecentUsersPicker());

        binding.updateUserClearStoreCheck.setOnCheckedChangeListener(
                (b, checked) -> binding.updateUserStoreId.setEnabled(!checked)
        );

        binding.btnCreateUser.setOnClickListener(v -> attemptCreateUser());
        binding.btnUpdateUser.setOnClickListener(v -> attemptUpdateUser());
    }

    private void showStorePicker(EditText targetInput) {
        app.getIoExecutor().execute(() -> {
            try {
                Response<PagedResponse<StoreResponse>> resp = app.getNetworkClient().getApi()
                        .listStores(Boolean.TRUE, null, null, "name_asc", 50, null)
                        .execute();
                mainHandler.post(() -> {
                    if (!isAdded()) return;
                    if (!resp.isSuccessful() || resp.body() == null || resp.body().safeItems().isEmpty()) {
                        Toast.makeText(requireContext(), "No active stores found.", Toast.LENGTH_SHORT).show();
                        return;
                    }
                    List<StoreResponse> stores = resp.body().safeItems();
                    String[] labels = new String[stores.size()];
                    for (int i = 0; i < stores.size(); i++) {
                        StoreResponse s = stores.get(i);
                        labels[i] = s.code + " — " + s.name + " (" + s.city + ")";
                    }
                    new MaterialAlertDialogBuilder(requireContext())
                            .setTitle("Select Store")
                            .setItems(labels, (d, which) -> targetInput.setText(stores.get(which).id))
                            .show();
                });
            } catch (IOException ex) {
                mainHandler.post(() -> {
                    if (isAdded()) {
                        Toast.makeText(requireContext(), "Failed to load stores: " + ex.getMessage(), Toast.LENGTH_SHORT).show();
                    }
                });
            }
        });
    }

    private void showRecentUsersPicker() {
        if (SESSION_RECENT_USERS.isEmpty()) {
            Toast.makeText(requireContext(), "No users created or updated in this session yet.", Toast.LENGTH_SHORT).show();
            return;
        }
        String[] labels = new String[SESSION_RECENT_USERS.size()];
        for (int i = 0; i < SESSION_RECENT_USERS.size(); i++) {
            UserResponse u = SESSION_RECENT_USERS.get(i);
            labels[i] = u.fullName + " (" + u.role + ")\n" + u.email;
        }
        new MaterialAlertDialogBuilder(requireContext())
                .setTitle("Session Users")
                .setItems(labels, (d, which) -> {
                    UserResponse picked = SESSION_RECENT_USERS.get(which);
                    binding.updateUserIdInput.setText(picked.id);
                    binding.updateUserFullName.setText(picked.fullName);
                })
                .show();
    }

    private void attemptCreateUser() {
        String email = textOf(binding.createUserEmail);
        String fullName = textOf(binding.createUserFullName);
        String password = binding.createUserPassword.getText() != null
                ? binding.createUserPassword.getText().toString() : "";
        String role = binding.createUserRoleDropdown.getText().toString().trim();
        String storeId = textOf(binding.createUserStoreId);

        if (email.isEmpty() || !Patterns.EMAIL_ADDRESS.matcher(email).matches()) {
            showStatus(false, "Enter a valid email address.");
            return;
        }
        if (fullName.isEmpty()) {
            showStatus(false, "Full name is required.");
            return;
        }
        if (password.length() < 10 || password.length() > 128) {
            showStatus(false, "Password must be between 10 and 128 characters.");
            return;
        }

        boolean needsStore = "STAFF".equals(role) || "STORE_MANAGER".equals(role);
        if (needsStore && !InventoryValidator.isValidUuid(storeId)) {
            showStatus(false, role + " requires a valid store UUID.");
            return;
        }
        if (!needsStore && !storeId.isEmpty()) {
            showStatus(false, role + " accounts should not have a store_id.");
            return;
        }

        CreateUserRequest req = new CreateUserRequest();
        req.email = email;
        req.fullName = fullName;
        req.password = password;
        req.role = role;
        req.storeId = needsStore ? storeId : null;

        setBusy(true);
        app.getIoExecutor().execute(() -> {
            try {
                Response<UserResponse> resp = app.getNetworkClient().getApi().createUser(req).execute();
                mainHandler.post(() -> {
                    if (!isAdded() || binding == null) return;
                    setBusy(false);
                    if (resp.isSuccessful() && resp.body() != null) {
                        rememberSessionUser(resp.body());
                        binding.updateUserIdInput.setText(resp.body().id);
                        binding.createUserEmail.setText("");
                        binding.createUserFullName.setText("");
                        binding.createUserPassword.setText("");
                        String updatedIst = resp.body().updatedAt != null
                                ? ("\nUpdated: " + IndiaLocaleFormatter.formatIsoTimestampIst(resp.body().updatedAt))
                                : "";
                        showStatus(true, "Created user " + resp.body().email
                                + " (" + resp.body().role + ")\nID: " + resp.body().id + updatedIst);
                    } else {
                        showStatus(false, ApiErrorParser.parse(resp).displayMessage);
                    }
                });
            } catch (IOException ex) {
                mainHandler.post(() -> {
                    if (!isAdded() || binding == null) return;
                    setBusy(false);
                    showStatus(false, "Network error: " + ex.getMessage());
                });
            }
        });
    }

    private void attemptUpdateUser() {
        String userId = textOf(binding.updateUserIdInput);
        if (!InventoryValidator.isValidUuid(userId)) {
            showStatus(false, "Target User UUID must be a valid UUID.");
            return;
        }

        String fullName = textOf(binding.updateUserFullName);
        String roleChoice = binding.updateUserRoleDropdown.getText().toString().trim();
        String storeId = textOf(binding.updateUserStoreId);
        boolean clearStore = binding.updateUserClearStoreCheck.isChecked();
        String activeChoice = binding.updateUserActiveDropdown.getText().toString().trim();

        JsonObject patch = new JsonObject();
        if (!fullName.isEmpty()) {
            patch.addProperty("full_name", fullName);
        }
        if (!UPDATE_ROLES[0].equals(roleChoice) && !roleChoice.isEmpty()) {
            patch.addProperty("role", roleChoice);
        }
        if (clearStore) {
            patch.add("store_id", JsonNull.INSTANCE);
        } else if (!storeId.isEmpty()) {
            if (!InventoryValidator.isValidUuid(storeId)) {
                showStatus(false, "Store UUID must be a valid UUID.");
                return;
            }
            patch.addProperty("store_id", storeId);
        }

        boolean deactivating = ACTIVE_OPTIONS[2].equals(activeChoice);
        if (ACTIVE_OPTIONS[1].equals(activeChoice)) {
            patch.addProperty("is_active", true);
        } else if (deactivating) {
            patch.addProperty("is_active", false);
        }

        if (patch.size() == 0) {
            showStatus(false, "Provide at least one field to update.");
            return;
        }

        if (deactivating) {
            new MaterialAlertDialogBuilder(requireContext())
                    .setTitle("Deactivate User?")
                    .setMessage("Setting is_active=false will immediately revoke this user's sessions. Continue?")
                    .setNegativeButton("Cancel", null)
                    .setPositiveButton("Deactivate", (d, w) -> submitUpdateUser(userId, patch))
                    .show();
        } else {
            submitUpdateUser(userId, patch);
        }
    }

    private void submitUpdateUser(String userId, JsonObject patch) {
        setBusy(true);
        app.getIoExecutor().execute(() -> {
            try {
                Response<UserResponse> resp = app.getNetworkClient().getApi()
                        .updateUser(userId, patch)
                        .execute();
                mainHandler.post(() -> {
                    if (!isAdded() || binding == null) return;
                    setBusy(false);
                    if (resp.isSuccessful() && resp.body() != null) {
                        rememberSessionUser(resp.body());
                        String updatedIst = resp.body().updatedAt != null
                                ? ("\nUpdated: " + IndiaLocaleFormatter.formatIsoTimestampIst(resp.body().updatedAt))
                                : "";
                        showStatus(true, "Updated user " + resp.body().email
                                + " | role=" + resp.body().role
                                + " | active=" + resp.body().isActive
                                + updatedIst);
                    } else {
                        showStatus(false, ApiErrorParser.parse(resp).displayMessage);
                    }
                });
            } catch (IOException ex) {
                mainHandler.post(() -> {
                    if (!isAdded() || binding == null) return;
                    setBusy(false);
                    showStatus(false, "Network error: " + ex.getMessage());
                });
            }
        });
    }

    private void rememberSessionUser(UserResponse user) {
        for (int i = 0; i < SESSION_RECENT_USERS.size(); i++) {
            if (user.id.equals(SESSION_RECENT_USERS.get(i).id)) {
                SESSION_RECENT_USERS.set(i, user);
                return;
            }
        }
        SESSION_RECENT_USERS.add(0, user);
    }

    private void setBusy(boolean busy) {
        binding.userMgmtProgress.setVisibility(busy ? View.VISIBLE : View.GONE);
        binding.btnCreateUser.setEnabled(!busy);
        binding.btnUpdateUser.setEnabled(!busy);
    }

    private void showStatus(boolean success, String message) {
        binding.userMgmtStatusCard.setVisibility(View.VISIBLE);
        binding.userMgmtStatusCard.setCardBackgroundColor(ContextCompat.getColor(
                requireContext(), success ? R.color.status_success_bg : R.color.status_error_bg
        ));
        binding.userMgmtStatusText.setTextColor(ContextCompat.getColor(
                requireContext(), success ? R.color.status_success : R.color.status_error
        ));
        binding.userMgmtStatusText.setText(message);
    }

    private static String textOf(EditText et) {
        return et.getText() != null ? et.getText().toString().trim() : "";
    }

    @Override
    public void onDestroyView() {
        super.onDestroyView();
        binding = null;
    }
}
