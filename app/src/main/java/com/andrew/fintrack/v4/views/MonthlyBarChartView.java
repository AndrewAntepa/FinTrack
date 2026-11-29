package com.andrew.fintrack.v4.views;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.util.AttributeSet;
import android.view.View;

import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;

import com.andrew.fintrack.R;
import com.andrew.fintrack.v4.theme.ThemeManager;

import java.util.ArrayList;
import java.util.List;

/** Minimal grouped bar chart for income/expense over several months. */
public final class MonthlyBarChartView extends View {
    public static final class MonthBar {
        public final String label;
        public final double income;
        public final double expense;

        public MonthBar(String label, double income, double expense) {
            this.label = label;
            this.income = income;
            this.expense = expense;
        }
    }

    private final List<MonthBar> bars = new ArrayList<>();
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint textPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rect = new RectF();
    private int incomeColor;
    private int expenseColor;
    private int gridColor;
    private int labelColor;

    public MonthlyBarChartView(Context context) {
        super(context);
        init(context);
    }

    public MonthlyBarChartView(Context context, @Nullable AttributeSet attrs) {
        super(context, attrs);
        init(context);
    }

    public MonthlyBarChartView(Context context, @Nullable AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        init(context);
    }

    private void init(Context context) {
        incomeColor = ContextCompat.getColor(context, R.color.fin_income);
        expenseColor = ContextCompat.getColor(context, R.color.fin_expense);
        gridColor = ThemeManager.outlineVariant(context);
        labelColor = ThemeManager.onSurfaceVariant(context);
        textPaint.setColor(labelColor);
        textPaint.setTextAlign(Paint.Align.CENTER);
        textPaint.setTextSize(sp(10));
    }

    public void setData(List<MonthBar> data) {
        bars.clear();
        if (data != null) {
            bars.addAll(data);
        }
        invalidate();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        if (bars.isEmpty()) {
            return;
        }
        float left = getPaddingLeft() + dp(4);
        float right = getWidth() - getPaddingRight() - dp(4);
        float top = getPaddingTop() + dp(8);
        float labelHeight = dp(24);
        float bottom = getHeight() - getPaddingBottom() - labelHeight;
        float chartHeight = Math.max(1, bottom - top);
        float width = Math.max(1, right - left);

        double max = 0;
        for (MonthBar bar : bars) {
            max = Math.max(max, Math.max(bar.income, bar.expense));
        }
        if (max <= 0) {
            textPaint.setTextSize(sp(12));
            canvas.drawText("Нет данных за период", (left + right) / 2,
                    top + chartHeight / 2, textPaint);
            return;
        }

        paint.setColor(gridColor);
        paint.setStrokeWidth(dp(1));
        for (int i = 0; i <= 3; i++) {
            float y = bottom - chartHeight * i / 3f;
            canvas.drawLine(left, y, right, y, paint);
        }

        float groupWidth = width / bars.size();
        float barWidth = Math.max(dp(5), groupWidth * 0.22f);
        float gap = dp(3);
        float radius = dp(3);
        textPaint.setTextSize(sp(10));

        for (int i = 0; i < bars.size(); i++) {
            MonthBar bar = bars.get(i);
            float center = left + groupWidth * i + groupWidth / 2f;
            float incomeHeight = (float) (bar.income / max * chartHeight);
            float expenseHeight = (float) (bar.expense / max * chartHeight);

            paint.setColor(incomeColor);
            rect.set(center - gap / 2f - barWidth, bottom - incomeHeight,
                    center - gap / 2f, bottom);
            canvas.drawRoundRect(rect, radius, radius, paint);

            paint.setColor(expenseColor);
            rect.set(center + gap / 2f, bottom - expenseHeight,
                    center + gap / 2f + barWidth, bottom);
            canvas.drawRoundRect(rect, radius, radius, paint);

            textPaint.setColor(labelColor);
            canvas.drawText(bar.label, center, getHeight() - getPaddingBottom() - dp(6),
                    textPaint);
        }
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        int width = resolveSize(Math.round(dp(320)), widthMeasureSpec);
        int height = resolveSize(Math.round(dp(190)), heightMeasureSpec);
        setMeasuredDimension(width, height);
    }

    private float dp(float value) {
        return value * getResources().getDisplayMetrics().density;
    }

    private float sp(float value) {
        return value * getResources().getDisplayMetrics().scaledDensity;
    }
}
