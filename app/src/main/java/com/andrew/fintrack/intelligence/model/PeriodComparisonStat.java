package com.andrew.fintrack.intelligence.model;

public class PeriodComparisonStat {
    private final double currentPeriodExpenses;
    private final double previousPeriodExpenses;
    private final double momPercentChange;
    private final String trendDirection; // "increasing", "decreasing", "stable"

    public PeriodComparisonStat(double currentPeriodExpenses, double previousPeriodExpenses,
                                double momPercentChange, String trendDirection) {
        this.currentPeriodExpenses = currentPeriodExpenses;
        this.previousPeriodExpenses = previousPeriodExpenses;
        this.momPercentChange = momPercentChange;
        this.trendDirection = trendDirection != null ? trendDirection : "stable";
    }

    public double getCurrentPeriodExpenses() {
        return currentPeriodExpenses;
    }

    public double getPreviousPeriodExpenses() {
        return previousPeriodExpenses;
    }

    public double getMomPercentChange() {
        return momPercentChange;
    }

    public String getTrendDirection() {
        return trendDirection;
    }
}
