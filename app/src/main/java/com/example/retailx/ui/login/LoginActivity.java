package com.example.retailx.ui.login;

import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.util.Patterns;
import android.view.View;
import android.view.inputmethod.EditorInfo;

import androidx.appcompat.app.AppCompatActivity;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.core.view.WindowInsetsControllerCompat;

import com.example.retailx.BuildConfig;
import com.example.retailx.MainActivity;
import com.example.retailx.RetailhighApp;
import com.example.retailx.data.auth.TokenStorage;
import com.example.retailx.data.model.AuthModels.AuthTokenResponse;
import com.example.retailx.data.model.AuthModels.LoginRequest;
import com.example.retailx.data.network.ApiErrorParser;
import com.example.retailx.data.network.BaseUrlProvider;
import com.example.retailx.data.network.NetworkClient;
import com.example.retailx.databinding.ActivityLoginBinding;

import java.io.IOException;

import retrofit2.Response;

public class LoginActivity extends AppCompatActivity {

    public static final String EXTRA_SESSION_MESSAGE = "extra_session_message";

    private ActivityLoginBinding binding;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private RetailhighApp app;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        app = (RetailhighApp) getApplication();

        if (app.getTokenStorage().isLoggedIn()) {
            navigateToMain();
            return;
        }

        WindowCompat.enableEdgeToEdge(getWindow());
        binding = ActivityLoginBinding.inflate(getLayoutInflater());
        setContentView(binding.getRoot());

        WindowInsetsControllerCompat insetsController =
                WindowCompat.getInsetsController(getWindow(), binding.getRoot());
        insetsController.setAppearanceLightStatusBars(true);
        insetsController.setAppearanceLightNavigationBars(true);

        ViewCompat.setOnApplyWindowInsetsListener(binding.loginRoot, (v, insets) -> {
            Insets systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars());
            v.setPadding(systemBars.left, systemBars.top, systemBars.right, systemBars.bottom);
            return insets;
        });

        setupViews();

        String sessionMsg = getIntent().getStringExtra(EXTRA_SESSION_MESSAGE);
        if (!TextUtils.isEmpty(sessionMsg)) {
            showError(sessionMsg);
        }
    }

    private void setupViews() {
        if (BuildConfig.DEBUG) {
            binding.debugServerSection.setVisibility(View.VISIBLE);
            binding.baseUrlInput.setText(app.getBaseUrlProvider().getBaseUrl());
        } else {
            binding.debugServerSection.setVisibility(View.GONE);
        }

        binding.passwordInput.setOnEditorActionListener((v, actionId, event) -> {
            if (actionId == EditorInfo.IME_ACTION_DONE) {
                attemptLogin();
                return true;
            }
            return false;
        });

        binding.loginButton.setOnClickListener(v -> attemptLogin());
    }

    private void attemptLogin() {
        hideError();
        binding.emailLayout.setError(null);
        binding.passwordLayout.setError(null);

        String email = binding.emailInput.getText() != null
                ? binding.emailInput.getText().toString().trim()
                : "";
        String password = binding.passwordInput.getText() != null
                ? binding.passwordInput.getText().toString()
                : "";

        boolean valid = true;
        if (TextUtils.isEmpty(email) || !Patterns.EMAIL_ADDRESS.matcher(email).matches()) {
            binding.emailLayout.setError("Enter a valid email address");
            valid = false;
        }
        if (TextUtils.isEmpty(password)) {
            binding.passwordLayout.setError("Enter your password");
            valid = false;
        }
        if (!valid) {
            return;
        }

        if (BuildConfig.DEBUG && binding.baseUrlInput.getText() != null) {
            String rawUrl = binding.baseUrlInput.getText().toString().trim();
            BaseUrlProvider provider = app.getBaseUrlProvider();
            if (!provider.setDebugBaseUrl(rawUrl)) {
                showError("Invalid debug backend URL. Must start with http:// or https://");
                return;
            }
            app.getNetworkClient().resetClient();
        }

        setLoading(true);
        final TokenStorage storage = app.getTokenStorage();
        final NetworkClient networkClient = app.getNetworkClient();

        app.getIoExecutor().execute(() -> {
            try {
                Response<AuthTokenResponse> response = networkClient.getApi()
                        .login(new LoginRequest(email, password))
                        .execute();

                mainHandler.post(() -> {
                    if (isFinishing() || isDestroyed()) {
                        return;
                    }
                    setLoading(false);
                    if (response.isSuccessful() && response.body() != null
                            && response.body().accessToken != null
                            && response.body().user != null) {
                        storage.saveSession(response.body());
                        app.getSessionManager().clearSessionExpiredEvent();
                        navigateToMain();
                    } else {
                        ApiErrorParser.ParsedError err = ApiErrorParser.parse(response);
                        showError(err.displayMessage);
                    }
                });
            } catch (IOException ex) {
                mainHandler.post(() -> {
                    if (isFinishing() || isDestroyed()) {
                        return;
                    }
                    setLoading(false);
                    showError("Cannot reach backend at "
                            + app.getBaseUrlProvider().getBaseUrl()
                            + ". Check that the server is running.\n(" + ex.getMessage() + ")");
                });
            }
        });
    }

    private void setLoading(boolean loading) {
        binding.loginButton.setEnabled(!loading);
        binding.emailInput.setEnabled(!loading);
        binding.passwordInput.setEnabled(!loading);
        binding.loginProgress.setVisibility(loading ? View.VISIBLE : View.GONE);
    }

    private void showError(String message) {
        binding.errorText.setText(message);
        binding.errorCard.setVisibility(View.VISIBLE);
    }

    private void hideError() {
        binding.errorCard.setVisibility(View.GONE);
    }

    private void navigateToMain() {
        Intent intent = new Intent(this, MainActivity.class);
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
        startActivity(intent);
        finish();
    }
}
