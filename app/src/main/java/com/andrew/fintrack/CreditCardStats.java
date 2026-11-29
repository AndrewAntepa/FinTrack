package com.andrew.fintrack;

public class CreditCardStats {
    private final double currentDebt;
    private final double creditLimit;
    private final double availableCredit;
    private final double creditUtilization;
    private final double purchasesThisMonth;
    private final double repaymentsThisMonth;
    private final double netDebtChange;

    public CreditCardStats(double currentDebt, double creditLimit, double availableCredit,
                           double creditUtilization, double purchasesThisMonth,
                           double repaymentsThisMonth, double netDebtChange) {
        this.currentDebt = currentDebt;
        this.creditLimit = creditLimit;
        this.availableCredit = availableCredit;
        this.creditUtilization = creditUtilization;
        this.purchasesThisMonth = purchasesThisMonth;
        this.repaymentsThisMonth = repaymentsThisMonth;
        this.netDebtChange = netDebtChange;
    }

    public double getCurrentDebt() {
        return currentDebt;
    }

    public double getCreditLimit() {
        return creditLimit;
    }

    public double getAvailableCredit() {
        return availableCredit;
    }

    public double getCreditUtilization() {
        return creditUtilization;
    }

    public double getPurchasesThisMonth() {
        return purchasesThisMonth;
    }

    public double getRepaymentsThisMonth() {
        return repaymentsThisMonth;
    }

    public double getNetDebtChange() {
        return netDebtChange;
    }
}
