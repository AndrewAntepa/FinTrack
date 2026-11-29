package com.andrew.fintrack.v4.adapters;

import android.content.res.ColorStateList;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.core.content.ContextCompat;
import androidx.recyclerview.widget.RecyclerView;

import com.andrew.fintrack.v4.util.FormatUtil;
import com.andrew.fintrack.R;
import com.andrew.fintrack.RecurringTransaction;
import com.google.android.material.materialswitch.MaterialSwitch;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/** Recurring payment cards with a direct active toggle. */
public final class RecurringAdapter
        extends RecyclerView.Adapter<RecurringAdapter.RecurringHolder> {
    public interface Listener {
        void onRecurringClick(RecurringTransaction item);

        void onRecurringActiveChanged(RecurringTransaction item, boolean active);
    }

    private final List<RecurringTransaction> items = new ArrayList<>();
    private final Listener listener;
    private final SimpleDateFormat dateFormat =
            new SimpleDateFormat("dd.MM.yyyy", Locale.getDefault());

    public RecurringAdapter(Listener listener) {
        this.listener = listener;
    }

    public void submit(List<RecurringTransaction> newItems) {
        items.clear();
        if (newItems != null) {
            items.addAll(newItems);
        }
        notifyDataSetChanged();
    }

    @NonNull
    @Override
    public RecurringHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        View view = LayoutInflater.from(parent.getContext())
                .inflate(R.layout.item_recurring_card, parent, false);
        return new RecurringHolder(view);
    }

    @Override
    public void onBindViewHolder(@NonNull RecurringHolder holder, int position) {
        holder.bind(items.get(position));
    }

    @Override
    public int getItemCount() {
        return items.size();
    }

    final class RecurringHolder extends RecyclerView.ViewHolder {
        private final TextView typeLabel;
        private final TextView category;
        private final TextView amount;
        private final TextView meta;
        private final TextView next;
        private final MaterialSwitch active;

        RecurringHolder(@NonNull View itemView) {
            super(itemView);
            typeLabel = itemView.findViewById(R.id.recurringTypeLabel);
            category = itemView.findViewById(R.id.recurringCategory);
            amount = itemView.findViewById(R.id.recurringAmount);
            meta = itemView.findViewById(R.id.recurringMeta);
            next = itemView.findViewById(R.id.recurringNext);
            active = itemView.findViewById(R.id.recurringActive);
        }

        void bind(RecurringTransaction item) {
            boolean income = "income".equalsIgnoreCase(item.getType());
            typeLabel.setText(income ? "Доход" : "Расход");
            int badgeColor = ContextCompat.getColor(itemView.getContext(),
                    income ? R.color.income_container : R.color.expense_container);
            int badgeText = ContextCompat.getColor(itemView.getContext(),
                    income ? R.color.fin_income : R.color.fin_expense);
            typeLabel.setBackgroundTintList(ColorStateList.valueOf(badgeColor));
            typeLabel.setTextColor(badgeText);

            category.setText(item.getCategory());
            amount.setText((income ? "+ " : "− ") + FormatUtil.money(item.getAmount()));
            amount.setTextColor(ContextCompat.getColor(itemView.getContext(),
                    income ? R.color.fin_income : R.color.fin_expense));

            String note = item.getNote() == null ? "" : item.getNote().trim();
            String metaText = item.getAccountName() + " · " + frequencyLabel(item.getFrequency());
            if (!note.isEmpty()) {
                metaText += " · " + note;
            }
            meta.setText(metaText);

            next.setText("Следующий: " + dateFormat.format(new Date(item.getNextDate())));
            active.setOnCheckedChangeListener(null);
            active.setChecked(item.isActive());
            active.setOnCheckedChangeListener((buttonView, isChecked) ->
                    listener.onRecurringActiveChanged(item, isChecked));

            itemView.setOnClickListener(v -> listener.onRecurringClick(item));
        }

        private String frequencyLabel(String frequency) {
            if ("daily".equalsIgnoreCase(frequency) || "Ежедневно".equalsIgnoreCase(frequency)) {
                return "Ежедневно";
            }
            if ("weekly".equalsIgnoreCase(frequency) || "Еженедельно".equalsIgnoreCase(frequency)) {
                return "Еженедельно";
            }
            if ("yearly".equalsIgnoreCase(frequency) || "Ежегодно".equalsIgnoreCase(frequency)) {
                return "Ежегодно";
            }
            return "Ежемесячно";
        }
    }
}
