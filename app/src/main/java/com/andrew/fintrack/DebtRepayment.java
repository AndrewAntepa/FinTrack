package com.andrew.fintrack;

public class DebtRepayment {
    private final long id;
    private final long debtId;
    private final double amount;
    private final long date;
    private final long accountId;
    private final String accountName;
    private final long txId;

    public DebtRepayment(long id, long debtId, double amount, long date, long accountId, String accountName, long txId) {
        this.id = id;
        this.debtId = debtId;
        this.amount = amount;
        this.date = date;
        this.accountId = accountId;
        this.accountName = accountName;
        this.txId = txId;
    }

    public long getId() {
        return id;
    }

    public long getDebtId() {
        return debtId;
    }

    public double getAmount() {
        return amount;
    }

    public long getDate() {
        return date;
    }

    public long getAccountId() {
        return accountId;
    }

    public String getAccountName() {
        return accountName;
    }

    public long getTxId() {
        return txId;
    }
}
