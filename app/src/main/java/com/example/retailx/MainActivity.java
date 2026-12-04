package com.example.retailx;

import android.content.Intent;
import android.os.Bundle;
import android.view.MenuItem;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.core.view.WindowInsetsControllerCompat;
import androidx.fragment.app.Fragment;

import com.example.retailx.data.model.AuthModels.UserSummary;
import com.example.retailx.databinding.ActivityMainBinding;
import com.example.retailx.ui.admin.AdminHubFragment;
import com.example.retailx.ui.dashboard.DashboardFragment;
import com.example.retailx.ui.inventory.InventoryFragment;
import com.example.retailx.ui.login.LoginActivity;
import com.example.retailx.ui.products.ProductSearchFragment;
import com.example.retailx.ui.profile.ProfileFragment;

public class MainActivity extends AppCompatActivity {

    private ActivityMainBinding binding;
    private RetailhighApp app;
    private int pendingAdminTab = 0;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        app = (RetailhighApp) getApplication();

        if (!app.getTokenStorage().isLoggedIn()) {
            redirectToLogin(null);
            return;
        }

        WindowCompat.enableEdgeToEdge(getWindow());
        binding = ActivityMainBinding.inflate(getLayoutInflater());
        setContentView(binding.getRoot());

        WindowInsetsControllerCompat insetsController =
                WindowCompat.getInsetsController(getWindow(), binding.getRoot());
        insetsController.setAppearanceLightStatusBars(true);
        insetsController.setAppearanceLightNavigationBars(true);

        ViewCompat.setOnApplyWindowInsetsListener(binding.main, (v, insets) -> {
            Insets systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars());
            v.setPadding(systemBars.left, systemBars.top, systemBars.right, systemBars.bottom);
            return insets;
        });

        configureRoleBasedNavigation();
        observeSessionExpiration();

        binding.bottomNavigation.setOnItemSelectedListener(this::onNavItemSelected);

        if (savedInstanceState == null) {
            binding.bottomNavigation.setSelectedItemId(R.id.nav_dashboard);
        }
    }

    private void configureRoleBasedNavigation() {
        UserSummary user = app.getTokenStorage().getUser();
        String role = user != null && user.role != null ? user.role : "CUSTOMER";

        boolean canManageInventory = "ADMIN".equals(role)
                || "STORE_MANAGER".equals(role)
                || "STAFF".equals(role);
        boolean isAdmin = "ADMIN".equals(role);

        MenuItem inventoryItem = binding.bottomNavigation.getMenu().findItem(R.id.nav_inventory);
        if (inventoryItem != null) {
            inventoryItem.setVisible(canManageInventory);
        }
        MenuItem adminItem = binding.bottomNavigation.getMenu().findItem(R.id.nav_admin);
        if (adminItem != null) {
            adminItem.setVisible(isAdmin);
        }

        if (user != null) {
            binding.topAppBar.setSubtitle(user.fullName + " (" + role + ")");
        }
    }

    private void observeSessionExpiration() {
        app.getSessionManager().getSessionExpiredEvent().observe(this, event -> {
            if (event != null) {
                app.getSessionManager().clearSessionExpiredEvent();
                app.getTokenStorage().clearSession();
                redirectToLogin(event.message);
            }
        });
    }

    private boolean onNavItemSelected(@NonNull MenuItem item) {
        int id = item.getItemId();
        Fragment fragment;
        if (id == R.id.nav_dashboard) {
            binding.topAppBar.setTitle("Dashboard");
            fragment = new DashboardFragment();
        } else if (id == R.id.nav_products) {
            binding.topAppBar.setTitle("Product Search");
            fragment = new ProductSearchFragment();
        } else if (id == R.id.nav_inventory) {
            binding.topAppBar.setTitle("Store Inventory");
            fragment = new InventoryFragment();
        } else if (id == R.id.nav_admin) {
            binding.topAppBar.setTitle("Administration");
            fragment = AdminHubFragment.newInstance(pendingAdminTab);
            pendingAdminTab = 0;
        } else if (id == R.id.nav_profile) {
            binding.topAppBar.setTitle("Account & Session");
            fragment = new ProfileFragment();
        } else {
            return false;
        }

        getSupportFragmentManager()
                .beginTransaction()
                .replace(R.id.fragmentContainer, fragment)
                .commit();
        return true;
    }

    public void navigateToTab(int navItemId, int adminSubTab) {
        pendingAdminTab = adminSubTab;
        if (binding != null) {
            binding.bottomNavigation.setSelectedItemId(navItemId);
        }
    }

    public void redirectToLogin(String message) {
        Intent intent = new Intent(this, LoginActivity.class);
        if (message != null && !message.isEmpty()) {
            intent.putExtra(LoginActivity.EXTRA_SESSION_MESSAGE, message);
        }
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
        startActivity(intent);
        finish();
    }
}
