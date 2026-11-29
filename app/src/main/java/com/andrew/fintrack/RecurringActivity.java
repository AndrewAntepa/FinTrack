package com.andrew.fintrack;

import android.content.Intent;
import android.graphics.Typeface;
import android.os.Bundle;
import android.view.Gravity;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;

import com.google.android.material.appbar.MaterialToolbar;
import com.google.android.material.card.MaterialCardView;
import com.google.android.material.materialswitch.MaterialSwitch;
import com.google.android.material.textview.MaterialTextView;

import java.util.List;

public class RecurringActivity extends AppCompatActivity {
    private DB db;
    private TextView tvRecurringSummary;
    private LinearLayout recurringList;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_recurring);

        db = new DB(this);

        MaterialToolbar toolbar = findViewById(R.id.toolbar);
        toolbar.setNavigationOnClickListener(v -> finish());

        tvRecurringSummary = findViewById(R.id.tvRecurringSummary);
        recurringList = findViewById(R.id.recurringList);

        findViewById(R.id.btnAddRecurring).setOnClickListener(v ->
                startActivity(new Intent(this, AddEditRecurringActivity.class)));
    }

    @Override
    protected void onResume() {
        super.onResume();
        db.processDueRecurringTransactions();
        refresh();
    }

    private void refresh() {
        double monthlyTotal = db.getMonthlyRecurringExpenseTotal();
        tvRecurringSummary.setText(DB.money(monthlyTotal));

        recurringList.removeAllViews();
        List<RecurringTransaction> list = db.getAllRecurringTransactions();

        if (list.isEmpty()) {
            MaterialTextView emptyView = new MaterialTextView(this);
            emptyView.setText("Пока нет настроенных регулярных платежей.\nДобавьте подписки, аренду или регулярные переводы.");
            emptyView.setTextSize(14);
            emptyView.setGravity(Gravity.CENTER);
            emptyView.setPadding(0, 32, 0, 32);
            emptyView.setTextColor(ContextCompat.getColor(this, R.color.muted));
            recurringList.addView(emptyView);
        } else {
            for (RecurringTransaction rt : list) {
                MaterialCardView cardView = new MaterialCardView(this);
                LinearLayout.LayoutParams cardParams = new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT
                );
                cardParams.setMargins(0, 0, 0, 12);
                cardView.setLayoutParams(cardParams);
                cardView.setRadius(14f);
                cardView.setCardElevation(2f);
                cardView.setStrokeWidth(1);
                cardView.setStrokeColor(ContextCompat.getColor(this, R.color.line));

                LinearLayout rowLayout = new LinearLayout(this);
                rowLayout.setOrientation(LinearLayout.VERTICAL);
                rowLayout.setPadding(18, 16, 18, 16);

                // Top Header Row: Category / Note & Amount
                LinearLayout topRow = new LinearLayout(this);
                topRow.setOrientation(LinearLayout.HORIZONTAL);
                topRow.setGravity(Gravity.CENTER_VERTICAL);

                LinearLayout titleLayout = new LinearLayout(this);
                titleLayout.setOrientation(LinearLayout.VERTICAL);
                LinearLayout.LayoutParams titleParams = new LinearLayout.LayoutParams(
                        0, LinearLayout.LayoutParams.WRAP_CONTENT, 1.0f);
                titleLayout.setLayoutParams(titleParams);

                MaterialTextView categoryText = new MaterialTextView(this);
                String title = rt.getCategory() + ("expense".equalsIgnoreCase(rt.getType()) ? " (Расход)" : " (Доход)");
                if (rt.getNote() != null && !rt.getNote().trim().isEmpty()) {
                    title = rt.getNote() + " • " + rt.getCategory();
                }
                categoryText.setText(title);
                categoryText.setTextSize(16);
                categoryText.setTypeface(null, Typeface.BOLD);
                categoryText.setTextColor(ContextCompat.getColor(this, R.color.text));
                titleLayout.addView(categoryText);

                MaterialTextView subText = new MaterialTextView(this);
                subText.setText("Счёт: " + rt.getAccountName() + " • " + rt.getFrequency());
                subText.setTextSize(13);
                subText.setTextColor(ContextCompat.getColor(this, R.color.muted));
                titleLayout.addView(subText);

                topRow.addView(titleLayout);

                MaterialTextView amountText = new MaterialTextView(this);
                boolean isIncome = "income".equalsIgnoreCase(rt.getType());
                amountText.setText((isIncome ? "+ " : "− ") + DB.money(rt.getAmount()));
                amountText.setTextSize(16);
                amountText.setTypeface(null, Typeface.BOLD);
                amountText.setTextColor(ContextCompat.getColor(this, isIncome ? R.color.green : R.color.red));
                topRow.addView(amountText);

                rowLayout.addView(topRow);

                // Divider line
                LinearLayout.LayoutParams lineParams = new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT, 1);
                lineParams.setMargins(0, 12, 0, 12);
                LinearLayout line = new LinearLayout(this);
                line.setLayoutParams(lineParams);
                line.setBackgroundColor(ContextCompat.getColor(this, R.color.line));
                rowLayout.addView(line);

                // Bottom Row: Next Date & Switch Toggle
                LinearLayout bottomRow = new LinearLayout(this);
                bottomRow.setOrientation(LinearLayout.HORIZONTAL);
                bottomRow.setGravity(Gravity.CENTER_VERTICAL);

                MaterialTextView nextDateText = new MaterialTextView(this);
                LinearLayout.LayoutParams nextParams = new LinearLayout.LayoutParams(
                        0, LinearLayout.LayoutParams.WRAP_CONTENT, 1.0f);
                nextDateText.setLayoutParams(nextParams);
                nextDateText.setText("Следующий платёж: " + DB.date(rt.getNextDate()));
                nextDateText.setTextSize(13);
                nextDateText.setTextColor(ContextCompat.getColor(this, R.color.muted));
                bottomRow.addView(nextDateText);

                MaterialSwitch toggleSwitch = new MaterialSwitch(this);
                toggleSwitch.setChecked(rt.isActive());
                toggleSwitch.setOnCheckedChangeListener((buttonView, isChecked) -> {
                    db.setRecurringActive(rt.getId(), isChecked);
                    refresh();
                });
                bottomRow.addView(toggleSwitch);

                rowLayout.addView(bottomRow);

                cardView.addView(rowLayout);

                cardView.setOnClickListener(v -> {
                    Intent intent = new Intent(this, AddEditRecurringActivity.class);
                    intent.putExtra(AddEditRecurringActivity.EXTRA_RECURRING_ID, rt.getId());
                    startActivity(intent);
                });

                recurringList.addView(cardView);
            }
        }
    }
}
