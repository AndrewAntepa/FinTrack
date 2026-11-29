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

import com.andrew.fintrack.Account;
import com.andrew.fintrack.R;
import com.andrew.fintrack.v4.theme.ThemeManager;
import com.andrew.fintrack.v4.util.FormatUtil;

import java.util.ArrayList;
import java.util.List;

/** Full-width account rows for the Olive "Счета" screen. */
public final class AccountsFullAdapter
        extends RecyclerView.Adapter<AccountsFullAdapter.AccountHolder> {

    public interface OnAccountClickListener {
        void onAccountClick(Account account);
    }

    private final List<Account> accounts = new ArrayList<>();
    private final OnAccountClickListener listener;

    public AccountsFullAdapter(OnAccountClickListener listener) {
        this.listener = listener;
    }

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
                .inflate(R.layout.item_account_full, parent, false);
        return new AccountHolder(view);
    }

    @Override
    public void onBindViewHolder(@NonNull AccountHolder holder, int position) {
        holder.bind(accounts.get(position), listener);
    }

    @Override
    public int getItemCount() {
        return accounts.size();
    }

    static final class AccountHolder extends RecyclerView.ViewHolder {
        private final View dot;
        private final TextView name;
        private final TextView type;
        private final TextView creditInfo;
        private final TextView balance;

        AccountHolder(@NonNull View itemView) {
            super(itemView);
            dot = itemView.findViewById(R.id.accountDot);
            name = itemView.findViewById(R.id.accountName);
            type = itemView.findViewById(R.id.accountType);
            creditInfo = itemView.findViewById(R.id.accountCreditInfo);
            balance = itemView.findViewById(R.id.accountFullBalance);
        }

        void bind(Account account, OnAccountClickListener listener) {
            name.setText(account.getName());
            type.setText(account.getType());
            dot.setBackgroundTintList(ColorStateList.valueOf(resolveColor(account)));

            if (account.isCreditCard()) {
                balance.setText(FormatUtil.money(account.getUsedCredit()));
                balance.setTextColor(ContextCompat.getColor(itemView.getContext(),
                        R.color.fin_expense));
                creditInfo.setVisibility(View.VISIBLE);
                creditInfo.setText("Лимит " + FormatUtil.money(account.getCreditLimit())
                        + " · доступно " + FormatUtil.money(account.getAvailableCredit()));
            } else {
                balance.setText(FormatUtil.money(account.getBalance()));
                balance.setTextColor(account.getBalance() < 0
                        ? ContextCompat.getColor(itemView.getContext(), R.color.fin_expense)
                        : ThemeManager.onSurface(itemView.getContext()));
                creditInfo.setVisibility(View.GONE);
            }

            itemView.setOnClickListener(view -> listener.onAccountClick(account));
        }

        private int resolveColor(Account account) {
            String value = account.getColor();
            if (value != null) {
                try {
                    return Color.parseColor(value);
                } catch (IllegalArgumentException ignored) {
                    // Fall back to the theme accent below.
                }
            }
            return ThemeManager.primary(itemView.getContext());
        }
    }
}
