package com.andrew.fintrack;

public class SavingsRecommendation {
    private final double monthlyIncome;
    private final double monthlyExpenses;
    private final double recurringExpenses;
    private final double netDisposableIncome;
    private final double recommendedMonthlySavings;
    private final double recommendedWeeklySavings;
    private final double remainingEverydaySpending;
    private final boolean isGoalUnrealistic;
    private final double requiredMonthlyForGoal;
    private final double requiredWeeklyForGoal;
    private final String explanation;

    public SavingsRecommendation(double monthlyIncome, double monthlyExpenses, double recurringExpenses,
                                 double netDisposableIncome, double recommendedMonthlySavings,
                                 double recommendedWeeklySavings, double remainingEverydaySpending,
                                 boolean isGoalUnrealistic, double requiredMonthlyForGoal,
                                 double requiredWeeklyForGoal, String explanation) {
        this.monthlyIncome = monthlyIncome;
        this.monthlyExpenses = monthlyExpenses;
        this.recurringExpenses = recurringExpenses;
        this.netDisposableIncome = netDisposableIncome;
        this.recommendedMonthlySavings = recommendedMonthlySavings;
        this.recommendedWeeklySavings = recommendedWeeklySavings;
        this.remainingEverydaySpending = remainingEverydaySpending;
        this.isGoalUnrealistic = isGoalUnrealistic;
        this.requiredMonthlyForGoal = requiredMonthlyForGoal;
        this.requiredWeeklyForGoal = requiredWeeklyForGoal;
        this.explanation = explanation;
    }

    public double getMonthlyIncome() {
        return monthlyIncome;
    }

    public double getMonthlyExpenses() {
        return monthlyExpenses;
    }

    public double getRecurringExpenses() {
        return recurringExpenses;
    }

    public double getNetDisposableIncome() {
        return netDisposableIncome;
    }

    public double getRecommendedMonthlySavings() {
        return recommendedMonthlySavings;
    }

    public double getRecommendedWeeklySavings() {
        return recommendedWeeklySavings;
    }

    public double getRemainingEverydaySpending() {
        return remainingEverydaySpending;
    }

    public boolean isGoalUnrealistic() {
        return isGoalUnrealistic;
    }

    public double getRequiredMonthlyForGoal() {
        return requiredMonthlyForGoal;
    }

    public double getRequiredWeeklyForGoal() {
        return requiredWeeklyForGoal;
    }

    public String getExplanation() {
        return explanation;
    }
}
