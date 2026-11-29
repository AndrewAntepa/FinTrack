package com.andrew.fintrack.v4.views;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.util.AttributeSet;
import android.view.View;

import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;

import com.andrew.fintrack.v4.util.FormatUtil;
import com.andrew.fintrack.v4.theme.ThemeManager;
import com.andrew.fintrack.R;

import java.util.ArrayList;
import java.util.List;

/** Lightweight donut chart used by the categories tab. */
public final class CategoryPieChartView extends View {
    public static final class Slice {
        public final String name;
        public final double amount;
        public final int color;

        public Slice(String name, double amount, int color) {
            this.name = name;
            this.amount = amount;
            this.color = color;
        }
    }

    private final List<Slice> slices = new ArrayList<>();
    private final Paint arcPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint textPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF oval = new RectF();
    private int trackColor;
    private int labelColor;
    private int valueColor;

    public CategoryPieChartView(Context context) {
        super(context);
        init(context);
    }

    public CategoryPieChartView(Context context, @Nullable AttributeSet attrs) {
        super(context, attrs);
        init(context);
    }

    public CategoryPieChartView(Context context, @Nullable AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        init(context);
    }

    private void init(Context context) {
        trackColor = ThemeManager.surfaceVariant(context);
        labelColor = ThemeManager.onSurfaceVariant(context);
        valueColor = ThemeManager.onSurface(context);
        arcPaint.setStyle(Paint.Style.STROKE);
        arcPaint.setStrokeCap(Paint.Cap.BUTT);
        textPaint.setTextAlign(Paint.Align.CENTER);
    }

    public void setData(List<Slice> data) {
        slices.clear();
        if (data != null) {
            slices.addAll(data);
        }
        invalidate();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float size = Math.min(getWidth() - getPaddingLeft() - getPaddingRight(),
                getHeight() - getPaddingTop() - getPaddingBottom());
        float stroke = dp(30);
        float radius = size / 2f - stroke / 2f - dp(4);
        float cx = getWidth() / 2f;
        float cy = getHeight() / 2f;
        oval.set(cx - radius, cy - radius, cx + radius, cy + radius);
        arcPaint.setStrokeWidth(stroke);

        double total = 0;
        for (Slice slice : slices) {
            total += Math.max(0, slice.amount);
        }

        if (total <= 0) {
            arcPaint.setColor(trackColor);
            canvas.drawArc(oval, -90, 360, false, arcPaint);
            textPaint.setColor(labelColor);
            textPaint.setTextSize(sp(13));
            canvas.drawText("Нет расходов", cx, cy + sp(5), textPaint);
            return;
        }

        float start = -90;
        for (Slice slice : slices) {
            float sweep = (float) (Math.max(0, slice.amount) / total * 360.0);
            if (sweep <= 0) {
                continue;
            }
            arcPaint.setColor(slice.color);
            canvas.drawArc(oval, start, sweep, false, arcPaint);
            start += sweep;
        }

        textPaint.setColor(labelColor);
        textPaint.setTextSize(sp(11));
        canvas.drawText("Расходы", cx, cy - dp(8), textPaint);

        textPaint.setColor(valueColor);
        float valueSize = sp(17);
        textPaint.setTextSize(valueSize);
        String value = FormatUtil.money(total);
        float maxWidth = radius * 2 - stroke;
        while (valueSize > sp(10) && textPaint.measureText(value) > maxWidth) {
            valueSize -= sp(1);
            textPaint.setTextSize(valueSize);
        }
        canvas.drawText(value, cx, cy + dp(16), textPaint);
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        int width = resolveSize(Math.round(dp(240)), widthMeasureSpec);
        int height = resolveSize(Math.round(dp(220)), heightMeasureSpec);
        setMeasuredDimension(width, height);
    }

    private float dp(float value) {
        return value * getResources().getDisplayMetrics().density;
    }

    private float sp(float value) {
        return value * getResources().getDisplayMetrics().scaledDensity;
    }
}
