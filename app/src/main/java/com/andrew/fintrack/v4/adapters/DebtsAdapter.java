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
import com.andrew.fintrack.Debt;
import com.andrew.fintrack.R;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/** Debt cards with direction badge and remaining amount. */
public final class DebtsAdapter extends RecyclerView.Adapter<DebtsAdapter.DebtHolder> {
    public interface Listener {
        void onDebtClick(Debt debt);
    }

    private final List<Debt> items = new ArrayList<>();
    private final Listener listener;
    private final SimpleDateFormat dateFormat =
            new SimpleDateFormat("dd.MM.yyyy", Locale.getDefault());

    public DebtsAdapter(Listener listener) {
        this.listener = listener;
    }

    public void submit(List<Debt> newItems) {
        items.clear();
        if (newItems != null) {
            items.addAll(newItems);
        }
        notifyDataSetChanged();
    }

    @NonNull
    @Override
    public DebtHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        View view = LayoutInflater.from(parent.getContext())
                .inflate(R.layout.item_debt_card, parent, false);
        return new DebtHolder(view);
    }

    @Override
    public void onBindViewHolder(@NonNull DebtHolder holder, int position) {
        holder.bind(items.get(position));
    }

    @Override
    public int getItemCount() {
        return items.size();
    }

    final class DebtHolder extends RecyclerView.ViewHolder {
        private final TextView person;
        private final TextView direction;
        private final TextView remaining;
        private final TextView original;
        private final TextView description;
        private final TextView date;
        private final TextView status;

        DebtHolder(@NonNull View itemView) {
            super(itemView);
            person = itemView.findViewById(R.id.debtPerson);
            direction = itemView.findViewById(R.id.debtDirection);
            remaining = itemView.findViewById(R.id.debtRemaining);
            original = itemView.findViewById(R.id.debtOriginal);
            description = itemView.findViewById(R.id.debtDescription);
            date = itemView.findViewById(R.id.debtDate);
            status = itemView.findViewById(R.id.debtStatus);
        }

        void bind(Debt debt) {
            person.setText(debt.getPersonName());
            boolean iOwe = debt.isIOwe();
            direction.setText(iOwe ? "Я должен" : "Мне должны");
            int badgeColor = ContextCompat.getColor(itemView.getContext(),
                    iOwe ? R.color.expense_container : R.color.income_container);
            int badgeText = ContextCompat.getColor(itemView.getContext(),
                    iOwe ? R.color.fin_expense : R.color.fin_income);
            direction.setBackgroundTintList(ColorStateList.valueOf(badgeColor));
            direction.setTextColor(badgeText);

            remaining.setText(FormatUtil.money(debt.getRemainingAmount()));
            remaining.setTextColor(ContextCompat.getColor(itemView.getContext(),
                    iOwe ? R.color.fin_expense : R.color.fin_income));
            original.setText("из " + FormatUtil.money(debt.getOriginalAmount()));

            String note = debt.getDescription() == null ? "" : debt.getDescription().trim();
            description.setText(note.isEmpty() ? "Без описания" : note);
            date.setText(dateFormat.format(new Date(debt.getCreatedDate())));
            status.setText(debt.isFullyRepaid() ? "Погашен" : "Активен");
            itemView.setAlpha(debt.isFullyRepaid() ? 0.65f : 1f);

            itemView.setOnClickListener(v -> listener.onDebtClick(debt));
        }
    }
}
