package com.andrew.fintrack.v4.adapters;

import android.content.res.ColorStateList;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.ProgressBar;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.core.content.ContextCompat;
import androidx.recyclerview.widget.RecyclerView;

import com.andrew.fintrack.v4.util.FormatUtil;
import com.andrew.fintrack.Budget;
import com.andrew.fintrack.R;
import com.andrew.fintrack.v4.theme.ThemeManager;

import java.util.ArrayList;
import java.util.List;

/** Budget cards with spent/limit progress and threshold colours. */
public final class BudgetsAdapter extends RecyclerView.Adapter<BudgetsAdapter.BudgetHolder> {
    public interface Listener {
        void onBudgetClick(Budget budget);
    }

    public static final class Item {
        public final Budget budget;
        public final double spent;

        public Item(Budget budget, double spent) {
            this.budget = budget;
            this.spent = spent;
        }
    }

    private final List<Item> items = new ArrayList<>();
    private final Listener listener;

    public BudgetsAdapter(Listener listener) {
        this.listener = listener;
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
    public BudgetHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        View view = LayoutInflater.from(parent.getContext())
                .inflate(R.layout.item_budget_card, parent, false);
        return new BudgetHolder(view);
    }

    @Override
    public void onBindViewHolder(@NonNull BudgetHolder holder, int position) {
        holder.bind(items.get(position));
    }

    @Override
    public int getItemCount() {
        return items.size();
    }

    final class BudgetHolder extends RecyclerView.ViewHolder {
        private final ImageView icon;
        private final TextView category;
        private final TextView percent;
        private final TextView limit;
        private final ProgressBar progress;
        private final TextView spent;
        private final TextView remaining;
        private final TextView account;

        BudgetHolder(@NonNull View itemView) {
            super(itemView);
            icon = itemView.findViewById(R.id.budgetIcon);
            category = itemView.findViewById(R.id.budgetCategory);
            percent = itemView.findViewById(R.id.budgetPercent);
            limit = itemView.findViewById(R.id.budgetLimit);
            progress = itemView.findViewById(R.id.budgetProgress);
            spent = itemView.findViewById(R.id.budgetSpent);
            remaining = itemView.findViewById(R.id.budgetRemaining);
            account = itemView.findViewById(R.id.budgetAccount);
        }

        void bind(Item item) {
            Budget budget = item.budget;
            category.setText(budget.getCategory());
            limit.setText("Лимит: " + FormatUtil.money(budget.getLimitAmount()));
            spent.setText("Потрачено " + FormatUtil.money(item.spent));
            remaining.setText("Осталось "
                    + FormatUtil.money(Math.max(0, budget.getLimitAmount() - item.spent)));

            int percentValue = 0;
            if (budget.getLimitAmount() > 0) {
                percentValue = (int) Math.round(item.spent / budget.getLimitAmount() * 100);
            }
            int barValue = Math.max(0, Math.min(100, percentValue));
            percent.setText(percentValue + "%");
            progress.setProgress(barValue);

            int color;
            if (!budget.isEnabled()) {
                color = ThemeManager.outline(itemView.getContext());
            } else if (percentValue >= 100) {
                color = ThemeManager.error(itemView.getContext());
            } else if (percentValue >= 80) {
                color = ThemeManager.tertiary(itemView.getContext());
            } else {
                color = ThemeManager.primary(itemView.getContext());
            }
            progress.setProgressTintList(ColorStateList.valueOf(color));
            percent.setTextColor(color);
            icon.setColorFilter(color);

            account.setText(budget.getAccountName() + " · порог "
                    + budget.getAlertThreshold() + "%"
                    + (budget.isEnabled() ? "" : " · отключён"));

            itemView.setOnClickListener(v -> listener.onBudgetClick(budget));
        }
    }
}
