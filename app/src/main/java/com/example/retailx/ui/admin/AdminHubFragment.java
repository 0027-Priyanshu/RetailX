package com.example.retailx.ui.admin;

import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;

import com.example.retailx.R;
import com.example.retailx.databinding.FragmentAdminHubBinding;
import com.google.android.material.tabs.TabLayout;

public class AdminHubFragment extends Fragment {

    private static final String ARG_INITIAL_TAB = "arg_initial_tab";
    private FragmentAdminHubBinding binding;

    public static AdminHubFragment newInstance(int initialTab) {
        AdminHubFragment fragment = new AdminHubFragment();
        Bundle args = new Bundle();
        args.putInt(ARG_INITIAL_TAB, initialTab);
        fragment.setArguments(args);
        return fragment;
    }

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater,
                             @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        binding = FragmentAdminHubBinding.inflate(inflater, container, false);
        return binding.getRoot();
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);

        int initialTab = getArguments() != null ? getArguments().getInt(ARG_INITIAL_TAB, 0) : 0;

        binding.adminTabLayout.addOnTabSelectedListener(new TabLayout.OnTabSelectedListener() {
            @Override
            public void onTabSelected(TabLayout.Tab tab) {
                showChildTab(tab.getPosition());
            }

            @Override
            public void onTabUnselected(TabLayout.Tab tab) {
            }

            @Override
            public void onTabReselected(TabLayout.Tab tab) {
            }
        });

        TabLayout.Tab selected = binding.adminTabLayout.getTabAt(initialTab);
        if (selected != null) {
            selected.select();
        }
        showChildTab(initialTab);
    }

    private void showChildTab(int position) {
        if (!isAdded()) {
            return;
        }
        Fragment child = position == 1 ? new UserManagementFragment() : new StoreManagementFragment();
        getChildFragmentManager()
                .beginTransaction()
                .replace(R.id.adminSubContainer, child)
                .commit();
    }

    @Override
    public void onDestroyView() {
        super.onDestroyView();
        binding = null;
    }
}
