package com.andrew.fintrack;

import android.graphics.Typeface;
import android.os.Bundle;
import android.view.Gravity;
import android.widget.LinearLayout;

import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;

import com.google.android.material.appbar.MaterialToolbar;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.card.MaterialCardView;
import com.google.android.material.materialswitch.MaterialSwitch;
import com.google.android.material.textview.MaterialTextView;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public class CustomizeDashboardActivity extends AppCompatActivity {
    private LinearLayout widgetItemsContainer;
    private List<String> currentOrder = new ArrayList<>();

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_customize_dashboard);

        MaterialToolbar toolbar = findViewById(R.id.toolbar);
        toolbar.setNavigationOnClickListener(v -> finish());

        widgetItemsContainer = findViewById(R.id.widgetItemsContainer);

        findViewById(R.id.btnResetWidgets).setOnClickListener(v -> {
            currentOrder = new ArrayList<>(DashboardWidgetManager.ALL_WIDGETS);
            for (String w : currentOrder) {
                DashboardWidgetManager.setWidgetVisible(this, w, true);
            }
            DashboardWidgetManager.saveWidgetOrder(this, currentOrder);
            renderList();
        });

        currentOrder = DashboardWidgetManager.getWidgetOrder(this);
        renderList();
    }

    private void renderList() {
        widgetItemsContainer.removeAllViews();

        for (int i = 0; i < currentOrder.size(); i++) {
            final int index = i;
            String widgetId = currentOrder.get(index);
            boolean isVisible = DashboardWidgetManager.isWidgetVisible(this, widgetId);

            MaterialCardView cardView = new MaterialCardView(this);
            LinearLayout.LayoutParams cardParams = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
            );
            cardParams.setMargins(0, 0, 0, 10);
            cardView.setLayoutParams(cardParams);
            cardView.setRadius(12f);
            cardView.setCardElevation(1f);
            cardView.setStrokeWidth(1);
            cardView.setStrokeColor(ContextCompat.getColor(this, R.color.line));

            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setPadding(16, 12, 16, 12);
            row.setGravity(Gravity.CENTER_VERTICAL);

            MaterialTextView titleText = new MaterialTextView(this);
            titleText.setText(DashboardWidgetManager.getWidgetTitle(widgetId));
            titleText.setTextSize(15);
            titleText.setTypeface(null, Typeface.BOLD);
            titleText.setTextColor(ContextCompat.getColor(this, R.color.text));
            LinearLayout.LayoutParams titleParams = new LinearLayout.LayoutParams(
                    0, LinearLayout.LayoutParams.WRAP_CONTENT, 1.0f);
            titleText.setLayoutParams(titleParams);
            row.addView(titleText);

            // Visibility Switch
            MaterialSwitch visSwitch = new MaterialSwitch(this);
            visSwitch.setChecked(isVisible);
            visSwitch.setOnCheckedChangeListener((buttonView, isChecked) ->
                    DashboardWidgetManager.setWidgetVisible(this, widgetId, isChecked));
            row.addView(visSwitch);

            // Up Button
            if (index > 0) {
                MaterialButton upBtn = new MaterialButton(this);
                LinearLayout.LayoutParams btnParams = new LinearLayout.LayoutParams(
                        (int) (40 * getResources().getDisplayMetrics().density),
                        (int) (40 * getResources().getDisplayMetrics().density)
                );
                btnParams.setMargins((int) (6 * getResources().getDisplayMetrics().density), 0, 0, 0);
                upBtn.setLayoutParams(btnParams);
                upBtn.setIconResource(R.drawable.ic_arrow_up);
                upBtn.setIconPadding(0);
                upBtn.setPadding(0, 0, 0, 0);
                upBtn.setOnClickListener(v -> {
                    Collections.swap(currentOrder, index, index - 1);
                    DashboardWidgetManager.saveWidgetOrder(this, currentOrder);
                    renderList();
                });
                row.addView(upBtn);
            }

            // Down Button
            if (index < currentOrder.size() - 1) {
                MaterialButton downBtn = new MaterialButton(this);
                LinearLayout.LayoutParams btnParams = new LinearLayout.LayoutParams(
                        (int) (40 * getResources().getDisplayMetrics().density),
                        (int) (40 * getResources().getDisplayMetrics().density)
                );
                btnParams.setMargins((int) (4 * getResources().getDisplayMetrics().density), 0, 0, 0);
                downBtn.setLayoutParams(btnParams);
                downBtn.setIconResource(R.drawable.ic_arrow_down);
                downBtn.setIconPadding(0);
                downBtn.setPadding(0, 0, 0, 0);
                downBtn.setOnClickListener(v -> {
                    Collections.swap(currentOrder, index, index + 1);
                    DashboardWidgetManager.saveWidgetOrder(this, currentOrder);
                    renderList();
                });
                row.addView(downBtn);
            }

            cardView.addView(row);
            widgetItemsContainer.addView(cardView);
        }
    }
}
