package com.andrew.fintrack;

import android.content.Intent;
import android.database.Cursor;
import android.graphics.Typeface;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;

import com.google.android.material.appbar.MaterialToolbar;
import com.google.android.material.card.MaterialCardView;
import com.google.android.material.textview.MaterialTextView;

import java.text.SimpleDateFormat;
import java.util.Calendar;
import java.util.Date;
import java.util.Locale;
import java.util.Set;

public class CalendarActivity extends AppCompatActivity {
    private DB db;
    private Calendar currentCalendar;
    private int selectedDay;

    private TextView tvMonthTitle, tvSelectedDateTitle, tvDayIncome, tvDayExpense, tvDayNet;
    private LinearLayout calendarGrid, dayTransactionsList;

    private final SimpleDateFormat monthFormat = new SimpleDateFormat("LLLL yyyy", Locale.getDefault());
    private final SimpleDateFormat dateFormat = new SimpleDateFormat("d MMMM yyyy г.", Locale.getDefault());

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_calendar);

        db = new DB(this);
        currentCalendar = Calendar.getInstance();
        selectedDay = currentCalendar.get(Calendar.DAY_OF_MONTH);

        MaterialToolbar toolbar = findViewById(R.id.toolbar);
        toolbar.setNavigationOnClickListener(v -> finish());

        tvMonthTitle = findViewById(R.id.tvMonthTitle);
        tvSelectedDateTitle = findViewById(R.id.tvSelectedDateTitle);
        tvDayIncome = findViewById(R.id.tvDayIncome);
        tvDayExpense = findViewById(R.id.tvDayExpense);
        tvDayNet = findViewById(R.id.tvDayNet);
        calendarGrid = findViewById(R.id.calendarGrid);
        dayTransactionsList = findViewById(R.id.dayTransactionsList);

        findViewById(R.id.btnPrevMonth).setOnClickListener(v -> {
            currentCalendar.add(Calendar.MONTH, -1);
            selectedDay = 1;
            renderCalendar();
        });

        findViewById(R.id.btnNextMonth).setOnClickListener(v -> {
            currentCalendar.add(Calendar.MONTH, 1);
            selectedDay = 1;
            renderCalendar();
        });
    }

    @Override
    protected void onResume() {
        super.onResume();
        renderCalendar();
    }

    private void renderCalendar() {
        int year = currentCalendar.get(Calendar.YEAR);
        int month = currentCalendar.get(Calendar.MONTH);

        String monthName = monthFormat.format(currentCalendar.getTime());
        tvMonthTitle.setText(monthName.substring(0, 1).toUpperCase(Locale.getDefault()) + monthName.substring(1));

        Set<Integer> daysWithTx = db.getDaysWithTransactionsForMonth(year, month);

        calendarGrid.removeAllViews();

        Calendar tempCal = Calendar.getInstance();
        tempCal.set(Calendar.YEAR, year);
        tempCal.set(Calendar.MONTH, month);
        tempCal.set(Calendar.DAY_OF_MONTH, 1);

        int daysInMonth = tempCal.getActualMaximum(Calendar.DAY_OF_MONTH);
        int firstDayOfWeek = tempCal.get(Calendar.DAY_OF_WEEK); // Sunday=1, Monday=2
        int offset = (firstDayOfWeek + 5) % 7; // Monday=0, Sunday=6

        if (selectedDay > daysInMonth) {
            selectedDay = daysInMonth;
        }

        int currentDayCounter = 1 - offset;

        for (int row = 0; row < 6; row++) {
            if (currentDayCounter > daysInMonth) break;

            LinearLayout weekRow = new LinearLayout(this);
            weekRow.setOrientation(LinearLayout.HORIZONTAL);

            for (int col = 0; col < 7; col++) {
                int dayNumber = currentDayCounter;

                LinearLayout dayCell = new LinearLayout(this);
                dayCell.setOrientation(LinearLayout.VERTICAL);
                dayCell.setGravity(Gravity.CENTER);
                LinearLayout.LayoutParams cellParams = new LinearLayout.LayoutParams(
                        0, (int) (48 * getResources().getDisplayMetrics().density), 1.0f);
                cellParams.setMargins(2, 2, 2, 2);
                dayCell.setLayoutParams(cellParams);

                if (dayNumber >= 1 && dayNumber <= daysInMonth) {
                    MaterialTextView dayText = new MaterialTextView(this);
                    dayText.setText(String.valueOf(dayNumber));
                    dayText.setTextSize(14);
                    dayText.setGravity(Gravity.CENTER);

                    boolean isSelected = (dayNumber == selectedDay);

                    if (isSelected) {
                        dayCell.setBackgroundResource(R.drawable.bg_income_badge);
                        dayText.setTypeface(null, Typeface.BOLD);
                        dayText.setTextColor(ContextCompat.getColor(this, R.color.primary));
                    } else {
                        dayText.setTextColor(ContextCompat.getColor(this, R.color.text));
                    }

                    dayCell.addView(dayText);

                    // Indicator dot for days with transactions
                    if (daysWithTx.contains(dayNumber)) {
                        View dot = new View(this);
                        LinearLayout.LayoutParams dotParams = new LinearLayout.LayoutParams(6, 6);
                        dotParams.setMargins(0, 3, 0, 0);
                        dot.setLayoutParams(dotParams);
                        dot.setBackgroundResource(R.drawable.bg_income_badge);
                        dayCell.addView(dot);
                    }

                    final int finalDay = dayNumber;
                    dayCell.setOnClickListener(v -> {
                        selectedDay = finalDay;
                        renderCalendar();
                    });
                }

                weekRow.addView(dayCell);
                currentDayCounter++;
            }

            calendarGrid.addView(weekRow);
        }

        renderSelectedDayTransactions(year, month, selectedDay);
    }

    private void renderSelectedDayTransactions(int year, int month, int day) {
        Calendar cal = Calendar.getInstance();
        cal.set(Calendar.YEAR, year);
        cal.set(Calendar.MONTH, month);
        cal.set(Calendar.DAY_OF_MONTH, day);
        cal.set(Calendar.HOUR_OF_DAY, 0);
        cal.set(Calendar.MINUTE, 0);
        cal.set(Calendar.SECOND, 0);
        cal.set(Calendar.MILLISECOND, 0);
        long startOfDay = cal.getTimeInMillis();

        cal.set(Calendar.HOUR_OF_DAY, 23);
        cal.set(Calendar.MINUTE, 59);
        cal.set(Calendar.SECOND, 59);
        cal.set(Calendar.MILLISECOND, 999);
        long endOfDay = cal.getTimeInMillis();

        tvSelectedDateTitle.setText(dateFormat.format(new Date(startOfDay)));

        dayTransactionsList.removeAllViews();
        Cursor c = db.getTransactionsForDay(startOfDay, endOfDay);

        double dayIncome = 0;
        double dayExpense = 0;

        if (c.getCount() == 0) {
            tvDayIncome.setText(DB.money(0));
            tvDayExpense.setText(DB.money(0));
            tvDayNet.setText(DB.money(0));

            MaterialTextView emptyView = new MaterialTextView(this);
            emptyView.setText("За выбранный день нет финансовых операций.");
            emptyView.setTextSize(14);
            emptyView.setGravity(Gravity.CENTER);
            emptyView.setPadding(0, 32, 0, 32);
            emptyView.setTextColor(ContextCompat.getColor(this, R.color.muted));
            dayTransactionsList.addView(emptyView);
        } else {
            while (c.moveToNext()) {
                long txId = c.getLong(0);
                double amount = c.getDouble(1);
                String rawType = c.getString(2);
                boolean isIncome = "income".equals(rawType);
                boolean isTransfer = "transfer".equals(rawType) || "credit_payment".equals(rawType);
                String category = c.getString(3);
                String note = c.getString(4);
                long date = c.getLong(5);
                String accountName = c.getString(7);
                boolean isRecurring = c.getInt(9) == 1;

                int tgtIdx = c.getColumnIndex("target_account_name");
                String targetAccountName = (tgtIdx >= 0 && !c.isNull(tgtIdx)) ? c.getString(tgtIdx) : "";

                if (!isTransfer) {
                    if (isIncome) {
                        dayIncome += amount;
                    } else {
                        dayExpense += amount;
                    }
                }

                MaterialCardView cardView = new MaterialCardView(this);
                LinearLayout.LayoutParams cardParams = new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT
                );
                cardParams.setMargins(0, 0, 0, 10);
                cardView.setLayoutParams(cardParams);
                cardView.setRadius(12f);
                cardView.setCardElevation(0f);
                cardView.setStrokeWidth(1);
                cardView.setStrokeColor(ContextCompat.getColor(this, R.color.line));

                LinearLayout rowLayout = new LinearLayout(this);
                rowLayout.setOrientation(LinearLayout.HORIZONTAL);
                rowLayout.setPadding(16, 14, 16, 14);
                rowLayout.setGravity(Gravity.CENTER_VERTICAL);

                // Indicator dot
                View iconView = new View(this);
                LinearLayout.LayoutParams iconParams = new LinearLayout.LayoutParams(12, 12);
                iconParams.setMargins(0, 0, 14, 0);
                iconView.setLayoutParams(iconParams);
                if (isTransfer) {
                    iconView.setBackgroundResource(R.drawable.bg_income_badge);
                } else {
                    iconView.setBackgroundResource(isIncome ? R.drawable.bg_income_badge : R.drawable.bg_expense_badge);
                }
                rowLayout.addView(iconView);

                // Left details
                LinearLayout detailsLayout = new LinearLayout(this);
                detailsLayout.setOrientation(LinearLayout.VERTICAL);
                LinearLayout.LayoutParams detailsParams = new LinearLayout.LayoutParams(
                        0, LinearLayout.LayoutParams.WRAP_CONTENT, 1.0f);
                detailsLayout.setLayoutParams(detailsParams);

                LinearLayout titleRow = new LinearLayout(this);
                titleRow.setOrientation(LinearLayout.HORIZONTAL);
                titleRow.setGravity(Gravity.CENTER_VERTICAL);

                MaterialTextView categoryText = new MaterialTextView(this);
                if (isTransfer) {
                    categoryText.setText("↔ Перевод: " + accountName + (targetAccountName != null && !targetAccountName.isEmpty() ? " → " + targetAccountName : ""));
                } else {
                    categoryText.setText(category + " • " + accountName);
                }
                categoryText.setTextSize(15);
                categoryText.setTypeface(null, Typeface.BOLD);
                categoryText.setTextColor(ContextCompat.getColor(this, R.color.text));
                titleRow.addView(categoryText);

                if (isRecurring) {
                    ImageView repeatIcon = new ImageView(this);
                    LinearLayout.LayoutParams repeatParams = new LinearLayout.LayoutParams(
                            (int) (16 * getResources().getDisplayMetrics().density),
                            (int) (16 * getResources().getDisplayMetrics().density)
                    );
                    repeatParams.setMargins((int) (6 * getResources().getDisplayMetrics().density), 0, 0, 0);
                    repeatIcon.setLayoutParams(repeatParams);
                    repeatIcon.setImageResource(R.drawable.ic_repeat);
                    titleRow.addView(repeatIcon);
                }

                detailsLayout.addView(titleRow);

                MaterialTextView subText = new MaterialTextView(this);
                String details = DB.date(date) + (note == null || note.trim().isEmpty() ? "" : " • " + note);
                subText.setText(details);
                subText.setTextSize(13);
                subText.setTextColor(ContextCompat.getColor(this, R.color.muted));
                detailsLayout.addView(subText);

                rowLayout.addView(detailsLayout);

                // Amount Text
                MaterialTextView amountText = new MaterialTextView(this);
                if (isTransfer) {
                    amountText.setText(DB.money(amount));
                    amountText.setTextColor(ContextCompat.getColor(this, R.color.primary));
                } else {
                    String sign = isIncome ? "+ " : "− ";
                    amountText.setText(sign + DB.money(amount));
                    amountText.setTextColor(ContextCompat.getColor(this, isIncome ? R.color.green : R.color.red));
                }
                rowLayout.addView(amountText);

                // Edit Icon
                ImageView editIcon = new ImageView(this);
                LinearLayout.LayoutParams editParams = new LinearLayout.LayoutParams(
                        (int) (20 * getResources().getDisplayMetrics().density),
                        (int) (20 * getResources().getDisplayMetrics().density)
                );
                editParams.setMargins((int) (10 * getResources().getDisplayMetrics().density), 0, 0, 0);
                editIcon.setLayoutParams(editParams);
                editIcon.setImageResource(R.drawable.ic_edit);
                editIcon.setAlpha(0.6f);
                rowLayout.addView(editIcon);

                cardView.addView(rowLayout);

                cardView.setOnClickListener(v -> {
                    Intent intent = new Intent(this, AddTransactionActivity.class);
                    intent.putExtra(AddTransactionActivity.EXTRA_TX_ID, txId);
                    startActivity(intent);
                });

                dayTransactionsList.addView(cardView);
            }

            double dayNet = dayIncome - dayExpense;
            tvDayIncome.setText("+ " + DB.money(dayIncome));
            tvDayExpense.setText("− " + DB.money(dayExpense));
            tvDayNet.setText(DB.money(dayNet));
        }
        c.close();
    }
}
