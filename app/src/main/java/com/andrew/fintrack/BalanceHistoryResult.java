package com.andrew.fintrack;

import java.util.List;

public class BalanceHistoryResult {
    private final List<DB.BalancePoint> points;
    private final double startBalance;
    private final double endBalance;
    private final double maxBalance;
    private final double minBalance;
    private final double periodChange;

    public BalanceHistoryResult(List<DB.BalancePoint> points, double startBalance, double endBalance,
                                double maxBalance, double minBalance, double periodChange) {
        this.points = points;
        this.startBalance = startBalance;
        this.endBalance = endBalance;
        this.maxBalance = maxBalance;
        this.minBalance = minBalance;
        this.periodChange = periodChange;
    }

    public List<DB.BalancePoint> getPoints() {
        return points;
    }

    public double getStartBalance() {
        return startBalance;
    }

    public double getEndBalance() {
        return endBalance;
    }

    public double getMaxBalance() {
        return maxBalance;
    }

    public double getMinBalance() {
        return minBalance;
    }

    public double getPeriodChange() {
        return periodChange;
    }
}
