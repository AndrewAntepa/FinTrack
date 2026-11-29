package com.andrew.fintrack.v4.adapters;

import android.content.Context;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.core.content.ContextCompat;
import androidx.recyclerview.widget.RecyclerView;

import com.andrew.fintrack.R;
import com.andrew.fintrack.v4.theme.ThemeManager;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;

/** Six-week Monday-first calendar grid with income/expense/transfer dots. */
public final class CalendarDaysAdapter
        extends RecyclerView.Adapter<CalendarDaysAdapter.DayHolder> {

    public enum DotType {
        INCOME, EXPENSE, TRANSFER
    }

    public interface Listener {
        void onDayClick(int dayOfMonth);
    }

    public static final class DayCell {
        public final int dayOfMonth;
        public final boolean today;
        public final boolean selected;
        public final Set<DotType> dots;

        public DayCell(int dayOfMonth, boolean today, boolean selected, Set<DotType> dots) {
            this.dayOfMonth = dayOfMonth;
            this.today = today;
            this.selected = selected;
            this.dots = dots == null ? EnumSet.noneOf(DotType.class) : dots;
        }
    }

    private final List<DayCell> cells = new ArrayList<>();
    private final Listener listener;

    public CalendarDaysAdapter(Listener listener) {
        this.listener = listener;
    }

    public void submit(List<DayCell> newCells) {
        cells.clear();
        if (newCells != null) {
            cells.addAll(newCells);
        }
        notifyDataSetChanged();
    }

    @NonNull
    @Override
    public DayHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        View view = LayoutInflater.from(parent.getContext())
                .inflate(R.layout.item_calendar_day, parent, false);
        return new DayHolder(view);
    }

    @Override
    public void onBindViewHolder(@NonNull DayHolder holder, int position) {
        holder.bind(cells.get(position));
    }

    @Override
    public int getItemCount() {
        return cells.size();
    }

    final class DayHolder extends RecyclerView.ViewHolder {
        private final TextView number;
        private final LinearLayout dots;

        DayHolder(@NonNull View itemView) {
            super(itemView);
            number = itemView.findViewById(R.id.dayNumber);
            dots = itemView.findViewById(R.id.dayDots);
        }

        void bind(DayCell cell) {
            if (cell.dayOfMonth <= 0) {
                itemView.setVisibility(View.INVISIBLE);
                itemView.setOnClickListener(null);
                return;
            }
            itemView.setVisibility(View.VISIBLE);
            number.setText(String.valueOf(cell.dayOfMonth));
            number.setTypeface(null, cell.selected ? Typeface.BOLD : Typeface.NORMAL);

            if (cell.selected) {
                number.setBackgroundResource(R.drawable.bg_calendar_selected);
                number.setTextColor(ThemeManager.onPrimaryContainer(itemView.getContext()));
            } else if (cell.today) {
                number.setBackgroundResource(R.drawable.bg_calendar_today);
                number.setTextColor(ThemeManager.primary(itemView.getContext()));
            } else {
                number.setBackgroundResource(0);
                number.setTextColor(ThemeManager.onSurface(itemView.getContext()));
            }

            dots.removeAllViews();
            if (cell.dots.contains(DotType.INCOME)) {
                addDot(ContextCompat.getColor(itemView.getContext(), R.color.fin_income));
            }
            if (cell.dots.contains(DotType.EXPENSE)) {
                addDot(ContextCompat.getColor(itemView.getContext(), R.color.fin_expense));
            }
            if (cell.dots.contains(DotType.TRANSFER)) {
                addDot(ContextCompat.getColor(itemView.getContext(), R.color.fin_transfer));
            }

            itemView.setOnClickListener(v -> listener.onDayClick(cell.dayOfMonth));
        }

        private void addDot(int color) {
            Context context = itemView.getContext();
            View dot = new View(context);
            int size = dp(context, 5);
            int margin = dp(context, 1);
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(size, size);
            params.setMargins(margin, 0, margin, 0);
            GradientDrawable shape = new GradientDrawable();
            shape.setShape(GradientDrawable.OVAL);
            shape.setColor(color);
            dot.setBackground(shape);
            dots.addView(dot, params);
        }
    }

    private static int dp(Context context, int value) {
        return Math.round(value * context.getResources().getDisplayMetrics().density);
    }
}
