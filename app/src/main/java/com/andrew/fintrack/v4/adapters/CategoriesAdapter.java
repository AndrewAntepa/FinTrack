package com.andrew.fintrack.v4.adapters;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ProgressBar;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import com.andrew.fintrack.v4.util.FormatUtil;
import com.andrew.fintrack.R;

import java.util.ArrayList;
import java.util.List;

/** Expense category rows with share bar and operation count. */
public final class CategoriesAdapter
        extends RecyclerView.Adapter<CategoriesAdapter.CategoryHolder> {
    public interface Listener {
        void onCategoryClick(Item item);
    }

    public static final class Item {
        public final String name;
        public final double amount;
        public final int count;
        public final int percent;
        public final int color;

        public Item(String name, double amount, int count, int percent, int color) {
            this.name = name;
            this.amount = amount;
            this.count = count;
            this.percent = percent;
            this.color = color;
        }
    }

    private static final int[] COLORS = {
            Color.parseColor("#7E944E"),
            Color.parseColor("#C76A5C"),
            Color.parseColor("#6E8FB3"),
            Color.parseColor("#D1A04A"),
            Color.parseColor("#8D79B8"),
            Color.parseColor("#4FA394"),
            Color.parseColor("#B87A9C"),
            Color.parseColor("#8A8A76")
    };

    private final List<Item> items = new ArrayList<>();
    private final Listener listener;

    public CategoriesAdapter(Listener listener) {
        this.listener = listener;
    }

    public static int colorFor(int index) {
        return COLORS[Math.floorMod(index, COLORS.length)];
    }

    public void submit(List<Item> newItems) {
        items.clear();
        if (newItems != null) {
            items.addAll(newItems);
        }
        notifyDataSetChanged();
    }

    @NonNull
    @Override
    public CategoryHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        View view = LayoutInflater.from(parent.getContext())
                .inflate(R.layout.item_category_row, parent, false);
        return new CategoryHolder(view);
    }

    @Override
    public void onBindViewHolder(@NonNull CategoryHolder holder, int position) {
        holder.bind(items.get(position));
    }

    @Override
    public int getItemCount() {
        return items.size();
    }

    final class CategoryHolder extends RecyclerView.ViewHolder {
        private final View dot;
        private final TextView name;
        private final TextView amount;
        private final TextView count;
        private final TextView percent;
        private final ProgressBar progress;

        CategoryHolder(@NonNull View itemView) {
            super(itemView);
            dot = itemView.findViewById(R.id.categoryDot);
            name = itemView.findViewById(R.id.categoryName);
            amount = itemView.findViewById(R.id.categoryAmount);
            count = itemView.findViewById(R.id.categoryCount);
            percent = itemView.findViewById(R.id.categoryPercent);
            progress = itemView.findViewById(R.id.categoryProgress);
        }

        void bind(Item item) {
            dot.setBackgroundTintList(ColorStateList.valueOf(item.color));
            name.setText(item.name);
            amount.setText(FormatUtil.money(item.amount));
            count.setText(operationsLabel(item.count));
            percent.setText(item.percent + "%");
            progress.setProgress(Math.max(0, Math.min(100, item.percent)));
            progress.setProgressTintList(ColorStateList.valueOf(item.color));
            itemView.setOnClickListener(v -> listener.onCategoryClick(item));
        }

        private String operationsLabel(int count) {
            int mod10 = count % 10;
            int mod100 = count % 100;
            if (mod10 == 1 && mod100 != 11) {
                return count + " операция";
            }
            if (mod10 >= 2 && mod10 <= 4 && (mod100 < 10 || mod100 >= 20)) {
                return count + " операции";
            }
            return count + " операций";
        }
    }
}
