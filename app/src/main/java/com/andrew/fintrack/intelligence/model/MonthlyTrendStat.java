package com.andrew.fintrack.intelligence.model;

public class MonthlyTrendStat {
    private final String monthLabel;
    private final double income;
    private final double expense;
    private final double netResult;

    public MonthlyTrendStat(String monthLabel, double income, double expense, double netResult) {
        this.monthLabel = monthLabel;
        this.income = income;
        this.expense = expense;
        this.netResult = netResult;
    }

    public String getMonthLabel() {
        return monthLabel;
    }

    public double getIncome() {
        return income;
    }

    public double getExpense() {
        return expense;
    }

    public double getNetResult() {
        return netResult;
    }
}
