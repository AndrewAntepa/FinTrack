package com.andrew.fintrack.v4.adapters;

import android.content.res.ColorStateList;
import android.database.Cursor;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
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

/**
 * Grouped transaction list. Rows either open a date section or render one
 * existing tx row. The adapter only reads data already loaded from DB.
 */
public final class TransactionsAdapter extends RecyclerView.Adapter<RecyclerView.ViewHolder> {
    private static final int TYPE_HEADER = 0;
    private static final int TYPE_ITEM = 1;

    public interface OnItemClickListener {
        void onTransactionClick(long transactionId);
    }

    private final List<Row> rows = new ArrayList<>();
    private final OnItemClickListener listener;

    public TransactionsAdapter() {
        this(null);
    }

    public TransactionsAdapter(@Nullable OnItemClickListener listener) {
        this.listener = listener;
    }

    public void submit(List<Row> newRows) {
        rows.clear();
        if (newRows != null) {
            rows.addAll(newRows);
        }
        notifyDataSetChanged();
    }

    @Override
    public int getItemViewType(int position) {
        return rows.get(position).header ? TYPE_HEADER : TYPE_ITEM;
    }

    @NonNull
    @Override
    public RecyclerView.ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        LayoutInflater inflater = LayoutInflater.from(parent.getContext());
        if (viewType == TYPE_HEADER) {
            return new HeaderHolder(inflater.inflate(R.layout.item_transaction_header, parent, false));
        }
        return new ItemHolder(inflater.inflate(R.layout.item_transaction_row, parent, false));
    }

    @Override
    public void onBindViewHolder(@NonNull RecyclerView.ViewHolder holder, int position) {
        Row row = rows.get(position);
        if (holder instanceof HeaderHolder) {
            ((HeaderHolder) holder).title.setText(row.title);
        } else {
            ((ItemHolder) holder).bind(row, listener);
        }
    }

    @Override
    public int getItemCount() {
        return rows.size();
    }

    static final class HeaderHolder extends RecyclerView.ViewHolder {
        private final TextView title;

        HeaderHolder(@NonNull View itemView) {
            super(itemView);
            title = itemView.findViewById(R.id.transactionHeader);
        }
    }

    static final class ItemHolder extends RecyclerView.ViewHolder {
        private final ImageView icon;
        private final TextView category;
        private final TextView meta;
        private final TextView amount;

        ItemHolder(@NonNull View itemView) {
            super(itemView);
            icon = itemView.findViewById(R.id.txIcon);
            category = itemView.findViewById(R.id.txCategory);
            meta = itemView.findViewById(R.id.txMeta);
            amount = itemView.findViewById(R.id.txAmount);
        }

        void bind(Row row, OnItemClickListener listener) {
            category.setText(row.category.isEmpty() ? "Операция" : row.category);

            StringBuilder metaText = new StringBuilder(DB.date(row.date));
            if (!row.accountName.isEmpty()) {
                metaText.append(" · ").append(row.accountName);
            }
            if (isAccountTransfer(row.type) && !row.targetAccountName.isEmpty()) {
                metaText.append(" → ").append(row.targetAccountName);
            }
            if (!row.note.isEmpty()) {
                metaText.append(" · ").append(row.note);
            }
            meta.setText(metaText.toString());

            int iconRes;
            int color;
            int containerColor;
            String prefix;
            switch (row.type) {
                case "income":
                    iconRes = R.drawable.ic_savings;
                    color = ContextCompat.getColor(itemView.getContext(), R.color.fin_income);
                    containerColor = ContextCompat.getColor(itemView.getContext(), R.color.income_container);
                    prefix = "+ ";
                    break;
                case "expense":
                case "credit_payment":
                    iconRes = R.drawable.ic_budget;
                    color = ContextCompat.getColor(itemView.getContext(), R.color.fin_expense);
                    containerColor = ContextCompat.getColor(itemView.getContext(), R.color.expense_container);
                    prefix = "− ";
                    break;
                case "goal_deposit":
                case "goal_withdraw":
                    iconRes = R.drawable.ic_savings;
                    color = ContextCompat.getColor(itemView.getContext(), R.color.fin_transfer);
                    containerColor = ThemeManager.surfaceVariant(itemView.getContext());
                    prefix = "↔ ";
                    break;
                case "transfer":
                    iconRes = R.drawable.ic_repeat;
                    color = ContextCompat.getColor(itemView.getContext(), R.color.fin_transfer);
                    containerColor = ThemeManager.surfaceVariant(itemView.getContext());
                    prefix = "↔ ";
                    break;
                default:
                    iconRes = R.drawable.ic_expense;
                    color = ThemeManager.onSurface(itemView.getContext());
                    containerColor = ThemeManager.surfaceVariant(itemView.getContext());
                    prefix = "";
                    break;
            }

            icon.setImageResource(iconRes);
            icon.setColorFilter(color);
            icon.setBackgroundTintList(ColorStateList.valueOf(containerColor));
            amount.setText(prefix + FormatUtil.money(row.amount));
            amount.setTextColor(color);

            if (listener != null && row.id > 0) {
                itemView.setOnClickListener(v -> listener.onTransactionClick(row.id));
            } else {
                itemView.setOnClickListener(null);
            }
        }

        private boolean isAccountTransfer(String type) {
            return "transfer".equals(type) || "credit_payment".equals(type);
        }
    }

    /** One header or one transaction row. */
    public static final class Row {
        final boolean header;
        final long id;
        final String title;
        final double amount;
        final String type;
        final String category;
        final String note;
        final long date;
        final String accountName;
        final String targetAccountName;

        private Row(boolean header, long id, String title, double amount, String type, String category,
                    String note, long date, String accountName, String targetAccountName) {
            this.header = header;
            this.id = id;
            this.title = title == null ? "" : title;
            this.amount = amount;
            this.type = type == null ? "" : type;
            this.category = category == null ? "" : category;
            this.note = note == null ? "" : note;
            this.date = date;
            this.accountName = accountName == null ? "" : accountName;
            this.targetAccountName = targetAccountName == null ? "" : targetAccountName;
        }

        public static Row header(String title) {
            return new Row(true, 0, title, 0, "", "", "", 0, "", "");
        }

        public static Row fromCursor(Cursor cursor) {
            return new Row(false, cursor.getLong(0),
                    null,
                    cursor.getDouble(1),
                    cursor.getString(2),
                    cursor.getString(3),
                    cursor.getString(4),
                    cursor.getLong(5),
                    cursor.getString(7),
                    cursor.getString(12));
        }
    }
}
