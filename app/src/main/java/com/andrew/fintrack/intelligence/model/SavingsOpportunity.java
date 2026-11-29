package com.andrew.fintrack.intelligence.model;

public class SavingsOpportunity {
    public enum Type {
        CATEGORY_INCREASE,           // TYPE 1: Category spending increased
        FREQUENT_SMALL_PURCHASES,    // TYPE 2: Frequent small purchases
        RECURRING_SUBSCRIPTION,      // TYPE 3: Recurring payment / subscription
        ABOVE_HISTORICAL_AVG,        // TYPE 4: Spending above historical average
        SPENDING_FREQUENCY_INCREASE, // TYPE 5: Transaction count in category jumped
        UNUSUALLY_LARGE_EXPENSE,     // TYPE 6: Unusually large single expense
        HIGH_SPENDING_CONCENTRATION, // TYPE 7: High concentration (>30% of total)
        BUDGET_OVERRUN               // TYPE 8: Budget overrun
    }

    public enum Priority { HIGH, MEDIUM, LOW }
    public enum Confidence { HIGH, MEDIUM, LOW }

    private final long id;
    private final Type type;
    private final String title;
    private final String description;
    private final String category;
    private final double currentAmount;
    private final double baselineAmount;
    private final double potentialMonthlySaving;
    private final double potentialAnnualSaving;
    private final double percentageChange;
    private final int transactionCount;
    private final Priority priority;
    private final Confidence confidence;
    private final String reason;
    private final String calculationExplanation;
    private final String period;

    public SavingsOpportunity(long id, Type type, String title, String description, String category,
                              double currentAmount, double baselineAmount, double potentialMonthlySaving,
                              double percentageChange, int transactionCount, Priority priority,
                              Confidence confidence, String reason, String calculationExplanation, String period) {
        this.id = id;
        this.type = type;
        this.title = title;
        this.description = description;
        this.category = category;
        this.currentAmount = currentAmount;
        this.baselineAmount = baselineAmount;
        this.potentialMonthlySaving = potentialMonthlySaving;
        this.potentialAnnualSaving = potentialMonthlySaving * 12.0;
        this.percentageChange = percentageChange;
        this.transactionCount = transactionCount;
        this.priority = priority != null ? priority : Priority.MEDIUM;
        this.confidence = confidence != null ? confidence : Confidence.MEDIUM;
        this.reason = reason;
        this.calculationExplanation = calculationExplanation;
        this.period = period;
    }

    public long getId() {
        return id;
    }

    public Type getType() {
        return type;
    }

    public String getTitle() {
        return title;
    }

    public String getDescription() {
        return description;
    }

    public String getCategory() {
        return category;
    }

    public double getCurrentAmount() {
        return currentAmount;
    }

    public double getBaselineAmount() {
        return baselineAmount;
    }

    public double getPotentialMonthlySaving() {
        return potentialMonthlySaving;
    }

    public double getPotentialAnnualSaving() {
        return potentialAnnualSaving;
    }

    public double getPercentageChange() {
        return percentageChange;
    }

    public int getTransactionCount() {
        return transactionCount;
    }

    public Priority getPriority() {
        return priority;
    }

    public Confidence getConfidence() {
        return confidence;
    }

    public String getReason() {
        return reason;
    }

    public String getCalculationExplanation() {
        return calculationExplanation;
    }

    public String getPeriod() {
        return period;
    }

    public String getPriorityLabel() {
        switch (priority) {
            case HIGH: return "Высокая приоритетность";
            case LOW: return "Низкая приоритетность";
            case MEDIUM:
            default: return "Средняя приоритетность";
        }
    }

    public String getConfidenceLabel() {
        switch (confidence) {
            case HIGH: return "Высокая точность";
            case LOW: return "Ориентировочная точность";
            case MEDIUM:
            default: return "Средняя точность";
        }
    }
}
