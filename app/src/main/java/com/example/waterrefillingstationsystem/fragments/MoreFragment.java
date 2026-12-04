package com.example.waterrefillingstationsystem.fragments;

import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;

import com.example.waterrefillingstationsystem.R;
import com.example.waterrefillingstationsystem.activities.MainActivity;
import com.example.waterrefillingstationsystem.databinding.FragmentMoreBinding;

public final class MoreFragment extends Fragment {
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
                             @Nullable Bundle state) {
        FragmentMoreBinding binding = FragmentMoreBinding.inflate(inflater, container, false);
        MainActivity home = (MainActivity) requireActivity();
        binding.deliveries.setOnClickListener(view -> home.navigate(R.id.nav_deliveries));
        binding.sales.setOnClickListener(view -> home.navigate(R.id.nav_reports));
        binding.users.setOnClickListener(view -> home.navigate(R.id.nav_users));
        return binding.getRoot();
    }
}
