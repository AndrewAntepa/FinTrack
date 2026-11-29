package com.andrew.fintrack.v4.fragments;

import android.graphics.Typeface;
import android.os.Bundle;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;
import androidx.fragment.app.Fragment;

import com.andrew.fintrack.R;

/**
 * Skeleton tab content for the Olive 4.0 shell (stage 2a). It deliberately
 * contains no data access; real screens replace it in later stages.
 */
public final class PlaceholderFragment extends Fragment {
    private static final String ARG_TITLE = "title";

    public static PlaceholderFragment newInstance(String title) {
        PlaceholderFragment fragment = new PlaceholderFragment();
        Bundle arguments = new Bundle();
        arguments.putString(ARG_TITLE, title);
        fragment.setArguments(arguments);
        return fragment;
    }

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        String title = getArguments() == null ? "" : getArguments().getString(ARG_TITLE, "");

        LinearLayout layout = new LinearLayout(requireContext());
        layout.setOrientation(LinearLayout.VERTICAL);
        layout.setGravity(Gravity.CENTER);
        layout.setPadding(dp(24), dp(24), dp(24), dp(24));
        layout.setBackgroundColor(ContextCompat.getColor(requireContext(), R.color.bg));

        TextView heading = new TextView(requireContext());
        heading.setText(title);
        heading.setTextSize(24);
        heading.setTextColor(ContextCompat.getColor(requireContext(), R.color.text));
        heading.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        heading.setGravity(Gravity.CENTER);
        layout.addView(heading);

        TextView hint = new TextView(requireContext());
        hint.setText("Заглушка этапа 2a");
        hint.setTextSize(12.5f);
        hint.setTextColor(ContextCompat.getColor(requireContext(), R.color.muted));
        hint.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams hintParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        hintParams.topMargin = dp(8);
        layout.addView(hint, hintParams);

        return layout;
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}
