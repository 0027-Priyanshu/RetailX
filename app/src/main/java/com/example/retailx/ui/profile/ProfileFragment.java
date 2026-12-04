package com.example.retailx.ui.profile;

import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;
import androidx.fragment.app.Fragment;

import com.example.retailx.MainActivity;
import com.example.retailx.R;
import com.example.retailx.RetailhighApp;
import com.example.retailx.data.model.AuthModels.LogoutRequest;
import com.example.retailx.data.model.AuthModels.UserSummary;
import com.example.retailx.data.model.UserModels.HealthResponse;
import com.example.retailx.data.network.ApiErrorParser;
import com.example.retailx.databinding.FragmentProfileBinding;
import com.example.retailx.util.IndiaLocaleFormatter;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import java.io.IOException;

import retrofit2.Response;

public class ProfileFragment extends Fragment {

    private FragmentProfileBinding binding;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private RetailhighApp app;

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater,
                             @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        binding = FragmentProfileBinding.inflate(inflater, container, false);
        return binding.getRoot();
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        app = (RetailhighApp) requireActivity().getApplication();

        bindAccountInfo();

        binding.btnCheckHealth.setOnClickListener(v -> checkHealth());
        binding.btnSignOutDevice.setOnClickListener(v -> performLogout(false));
        binding.btnSignOutAll.setOnClickListener(v -> new MaterialAlertDialogBuilder(requireContext())
                .setTitle("Sign Out All Devices?")
                .setMessage("This will revoke all active sessions and bump your token version across every device.")
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Sign Out All", (d, w) -> performLogout(true))
                .show());
    }

    private void bindAccountInfo() {
        UserSummary user = app.getTokenStorage().getUser();
        if (user != null) {
            binding.profileFullName.setText(user.fullName != null ? user.fullName : user.email);
            StringBuilder details = new StringBuilder();
            details.append("Email: ").append(user.email != null ? user.email : "-").append("\n");
            details.append("Role: ").append(user.role != null ? user.role : "-").append("\n");
            details.append("User ID: ").append(user.id != null ? user.id : "-").append("\n");
            details.append("Store ID: ").append(user.storeId != null && !user.storeId.isEmpty() ? user.storeId : "None");
            binding.profileDetails.setText(details.toString());
        }
        binding.profileServerUrl.setText("Base URL: " + app.getBaseUrlProvider().getBaseUrl());
    }

    private void checkHealth() {
        binding.profileHealthResult.setVisibility(View.GONE);
        binding.profileProgress.setVisibility(View.VISIBLE);
        app.getIoExecutor().execute(() -> {
            try {
                Response<HealthResponse> resp = app.getNetworkClient().getApi().health().execute();
                mainHandler.post(() -> {
                    if (!isAdded() || binding == null) return;
                    binding.profileProgress.setVisibility(View.GONE);
                    binding.profileHealthResult.setVisibility(View.VISIBLE);
                    if (resp.isSuccessful() && resp.body() != null) {
                        binding.profileHealthResult.setTextColor(
                                ContextCompat.getColor(requireContext(), R.color.status_success));
                        binding.profileHealthResult.setText(
                                "Status: " + resp.body().status
                                        + " • "
                                        + IndiaLocaleFormatter.formatIsoTimestampIst(resp.body().timestamp)
                        );
                    } else {
                        binding.profileHealthResult.setTextColor(
                                ContextCompat.getColor(requireContext(), R.color.status_error));
                        binding.profileHealthResult.setText(ApiErrorParser.parse(resp).displayMessage);
                    }
                });
            } catch (IOException ex) {
                mainHandler.post(() -> {
                    if (!isAdded() || binding == null) return;
                    binding.profileProgress.setVisibility(View.GONE);
                    binding.profileHealthResult.setVisibility(View.VISIBLE);
                    binding.profileHealthResult.setTextColor(
                            ContextCompat.getColor(requireContext(), R.color.status_error));
                    binding.profileHealthResult.setText("Health check failed: " + ex.getMessage());
                });
            }
        });
    }

    private void performLogout(boolean allSessions) {
        binding.profileProgress.setVisibility(View.VISIBLE);
        binding.btnSignOutDevice.setEnabled(false);
        binding.btnSignOutAll.setEnabled(false);

        String refreshToken = allSessions ? null : app.getTokenStorage().getRefreshToken();
        app.getIoExecutor().execute(() -> {
            try {
                app.getNetworkClient().getApi()
                        .logout(new LogoutRequest(refreshToken, allSessions))
                        .execute();
            } catch (IOException ignored) {
                // Always clear local session even if server is unreachable.
            }
            app.getTokenStorage().clearSession();
            mainHandler.post(() -> {
                if (!isAdded()) return;
                if (getActivity() instanceof MainActivity) {
                    ((MainActivity) getActivity()).redirectToLogin(
                            allSessions ? "Signed out from all devices." : "Signed out."
                    );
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
