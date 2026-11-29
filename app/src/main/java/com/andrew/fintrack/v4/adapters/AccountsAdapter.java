package com.andrew.fintrack.v4.adapters;

import android.content.res.ColorStateList;
import android.graphics.Color;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.core.content.ContextCompat;
import androidx.recyclerview.widget.RecyclerView;

import com.andrew.fintrack.v4.util.FormatUtil;
import com.andrew.fintrack.Account;
import com.andrew.fintrack.R;
import com.andrew.fintrack.v4.theme.ThemeManager;

import java.util.ArrayList;
import java.util.List;

/**
 * Two-column account grid for the Olive overview. Read-only: it never changes
 * balances, it only renders existing {@link Account} values.
 */
public final class AccountsAdapter extends RecyclerView.Adapter<AccountsAdapter.AccountHolder> {
    private final List<Account> accounts = new ArrayList<>();

    public void submitList(List<Account> newAccounts) {
        accounts.clear();
        if (newAccounts != null) {
            accounts.addAll(newAccounts);
        }
        notifyDataSetChanged();
    }

    @NonNull
    @Override
    public AccountHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        View view = LayoutInflater.from(parent.getContext())
                .inflate(R.layout.item_account_card, parent, false);
        return new AccountHolder(view);
    }

    @Override
    public void onBindViewHolder(@NonNull AccountHolder holder, int position) {
        holder.bind(accounts.get(position));
    }

    @Override
    public int getItemCount() {
        return accounts.size();
    }

    static final class AccountHolder extends RecyclerView.ViewHolder {
        private final View dot;
        private final TextView name;
        private final TextView type;
        private final TextView balance;

        AccountHolder(@NonNull View itemView) {
            super(itemView);
            dot = itemView.findViewById(R.id.accountDot);
            name = itemView.findViewById(R.id.accountName);
            type = itemView.findViewById(R.id.accountType);
            balance = itemView.findViewById(R.id.accountBalance);
        }

        void bind(Account account) {
            name.setText(account.getName());
            type.setText(account.getType());

            int accent = resolveColor(account.getColor());
            dot.setBackgroundTintList(ColorStateList.valueOf(accent));

            if (account.isCreditCard()) {
                balance.setText(FormatUtil.money(account.getUsedCredit()));
                balance.setTextColor(ContextCompat.getColor(itemView.getContext(), R.color.fin_expense));
                type.setText(account.getType() + " · лимит " + FormatUtil.money(account.getCreditLimit()));
            } else {
                balance.setText(FormatUtil.money(account.getBalance()));
                balance.setTextColor(ThemeManager.onSurface(itemView.getContext()));
            }
        }

        private int resolveColor(String value) {
            if (value != null) {
                try {
                    return Color.parseColor(value);
                } catch (IllegalArgumentException ignored) {
                    // Fall back to the Olive accent below.
                }
            }
            return ThemeManager.primary(itemView.getContext());
        }
    }
}
