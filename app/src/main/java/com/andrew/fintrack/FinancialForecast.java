package com.andrew.fintrack;

public class FinancialForecast {
    private final double currentTotalMoney;
    private final double totalMonthIncome;
    private final double totalMonthExpense;
    private final int daysElapsed;
    private final int daysRemaining;
    private final int totalDaysInMonth;
    private final double averageDailySpending;
    private final double paceEstimatedSpending;
    private final double upcomingRecurringExpenses;
    private final double totalEstimatedSpending;
    private final double estimatedEndOfMonthBalance;
    private final boolean isLimitedData;

    public FinancialForecast(double currentTotalMoney, double totalMonthIncome, double totalMonthExpense,
                             int daysElapsed, int daysRemaining, int totalDaysInMonth,
                             double averageDailySpending, double paceEstimatedSpending,
                             double upcomingRecurringExpenses, double totalEstimatedSpending,
                             double estimatedEndOfMonthBalance, boolean isLimitedData) {
        this.currentTotalMoney = currentTotalMoney;
        this.totalMonthIncome = totalMonthIncome;
        this.totalMonthExpense = totalMonthExpense;
        this.daysElapsed = daysElapsed;
        this.daysRemaining = daysRemaining;
        this.totalDaysInMonth = totalDaysInMonth;
        this.averageDailySpending = averageDailySpending;
        this.paceEstimatedSpending = paceEstimatedSpending;
        this.upcomingRecurringExpenses = upcomingRecurringExpenses;
        this.totalEstimatedSpending = totalEstimatedSpending;
        this.estimatedEndOfMonthBalance = estimatedEndOfMonthBalance;
        this.isLimitedData = isLimitedData;
    }

    public double getCurrentTotalMoney() {
        return currentTotalMoney;
    }

    public double getTotalMonthIncome() {
        return totalMonthIncome;
    }

    public double getTotalMonthExpense() {
        return totalMonthExpense;
    }

    public int getDaysElapsed() {
        return daysElapsed;
    }

    public int getDaysRemaining() {
        return daysRemaining;
    }

    public int getTotalDaysInMonth() {
        return totalDaysInMonth;
    }

    public double getAverageDailySpending() {
        return averageDailySpending;
    }

    public double getPaceEstimatedSpending() {
        return paceEstimatedSpending;
    }

    public double getUpcomingRecurringExpenses() {
        return upcomingRecurringExpenses;
    }

    public double getTotalEstimatedSpending() {
        return totalEstimatedSpending;
    }

    public double getEstimatedEndOfMonthBalance() {
        return estimatedEndOfMonthBalance;
    }

    public boolean isLimitedData() {
        return isLimitedData;
    }
}
