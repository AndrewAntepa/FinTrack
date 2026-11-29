package com.andrew.fintrack.v4.adapters;

import android.content.res.ColorStateList;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;
import androidx.recyclerview.widget.RecyclerView;

import com.andrew.fintrack.v4.util.FormatUtil;
import com.andrew.fintrack.v4.theme.ThemeManager;
import com.andrew.fintrack.DB;
import com.andrew.fintrack.R;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Compact recent-operations list for the Olive overview. Colours follow the
 * existing financial semantics: income green, expense red, transfers muted.
 */
public final class RecentTransactionsAdapter
        extends RecyclerView.Adapter<RecentTransactionsAdapter.TransactionHolder> {

    public interface OnItemClickListener {
        void onTransactionClick(long transactionId);
    }

    /** Flat snapshot of one row of {@link DB#recent()}. */
    public static final class Item {
        public final long id;
        public final double amount;
        public final String type;
        public final String category;
        public final String note;
        public final long date;
        public final String accountName;
        public final String targetAccountName;

        public Item(long id, double amount, String type, String category, String note, long date,
                    String accountName, String targetAccountName) {
            this.id = id;
            this.amount = Math.round(amount * 100.0) / 100.0;
            this.type = type == null ? "" : type;
            this.category = category == null ? "" : category;
            this.note = note == null ? "" : note;
            this.date = date;
            this.accountName = accountName == null ? "" : accountName;
            this.targetAccountName = targetAccountName == null ? "" : targetAccountName;
        }
    }

    private final List<Item> items = new ArrayList<>();
    private final OnItemClickListener listener;

    public RecentTransactionsAdapter() {
        this(null);
    }

    public RecentTransactionsAdapter(@Nullable OnItemClickListener listener) {
        this.listener = listener;
    }

    public void submitList(List<Item> newItems) {
        items.clear();
        if (newItems != null) {
            items.addAll(newItems);
        }
        notifyDataSetChanged();
    }

    @NonNull
    @Override
    public TransactionHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        View view = LayoutInflater.from(parent.getContext())
                .inflate(R.layout.item_recent_transaction, parent, false);
        return new TransactionHolder(view);
    }

    @Override
    public void onBindViewHolder(@NonNull TransactionHolder holder, int position) {
        holder.bind(items.get(position), listener);
    }

    @Override
    public int getItemCount() {
        return items.size();
    }

    static final class TransactionHolder extends RecyclerView.ViewHolder {
        private final TextView badge;
        private final TextView category;
        private final TextView meta;
        private final TextView amount;

        TransactionHolder(@NonNull View itemView) {
            super(itemView);
            badge = itemView.findViewById(R.id.recentBadge);
            category = itemView.findViewById(R.id.recentCategory);
            meta = itemView.findViewById(R.id.recentMeta);
            amount = itemView.findViewById(R.id.recentAmount);
        }

        void bind(Item item, OnItemClickListener listener) {
            category.setText(item.category);
            badge.setText(initial(item.category));

            String metaText = DB.date(item.date);
            if (!item.accountName.isEmpty()) {
                metaText += " · " + item.accountName;
            }
            if (isAccountTransfer(item.type) && !item.targetAccountName.isEmpty()) {
                metaText += " → " + item.targetAccountName;
            }
            meta.setText(metaText);

            int color;
            String prefix;
            switch (item.type) {
                case "income":
                    color = ContextCompat.getColor(itemView.getContext(), R.color.fin_income);
                    prefix = "+ ";
                    break;
                case "expense":
                case "credit_payment":
                    color = ContextCompat.getColor(itemView.getContext(), R.color.fin_expense);
                    prefix = "− ";
                    break;
                case "transfer":
                case "goal_deposit":
                case "goal_withdraw":
                    color = ContextCompat.getColor(itemView.getContext(), R.color.fin_transfer);
                    prefix = "↔ ";
                    break;
                default:
                    color = ThemeManager.onSurface(itemView.getContext());
                    prefix = "";
                    break;
            }

            amount.setText(prefix + FormatUtil.money(item.amount));
            amount.setTextColor(color);
            badge.setTextColor(color);
            int badgeBg = badgeColor(item.type);
            badge.setBackgroundTintList(ColorStateList.valueOf(
                    ContextCompat.getColor(itemView.getContext(), badgeBg)));

            if (listener != null && item.id > 0) {
                itemView.setOnClickListener(v -> listener.onTransactionClick(item.id));
            } else {
                itemView.setOnClickListener(null);
            }
        }

        private String initial(String value) {
            if (value.isEmpty()) {
                return "•";
            }
            return value.substring(0, 1).toUpperCase(Locale.getDefault());
        }

        private boolean isAccountTransfer(String type) {
            return "transfer".equals(type) || "credit_payment".equals(type);
        }

        private int badgeColor(String type) {
            switch (type) {
                case "income":
                    return R.color.income_container;
                case "expense":
                case "credit_payment":
                    return R.color.expense_container;
                default:
                    return R.color.md_surface_variant;
            }
        }
    }
}
