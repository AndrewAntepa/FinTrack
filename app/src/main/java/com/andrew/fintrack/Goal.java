package com.andrew.fintrack;

public class Goal {
    private final long id;
    private final String name;
    private final double targetAmount;
    private final double savedAmount;
    private final long targetDate;
    private final String description;
    private final String icon;
    private final boolean isEnabled;
    private final boolean includeInTotal;
    private final boolean isCompleted;
    private final long createdDate;
    private final String priority; // "high", "medium", "low"
    private final String status;   // "active", "paused", "completed", "archived"

    public Goal(long id, String name, double targetAmount, double savedAmount, long targetDate,
                String description, String icon, boolean isEnabled, boolean includeInTotal,
                boolean isCompleted, long createdDate, String priority, String status) {
        this.id = id;
        this.name = name;
        this.targetAmount = targetAmount;
        this.savedAmount = savedAmount;
        this.targetDate = targetDate;
        this.description = description;
        this.icon = icon;
        this.isEnabled = isEnabled;
        this.includeInTotal = includeInTotal;
        this.isCompleted = isCompleted;
        this.createdDate = createdDate;
        this.priority = priority != null ? priority : "medium";
        this.status = status != null ? status : (isCompleted ? "completed" : "active");
    }

    public long getId() {
        return id;
    }

    public String getName() {
        return name;
    }

    public double getTargetAmount() {
        return targetAmount;
    }

    public double getSavedAmount() {
        return savedAmount;
    }

    public long getTargetDate() {
        return targetDate;
    }

    public String getDescription() {
        return description;
    }

    public String getIcon() {
        return icon;
    }

    public boolean isEnabled() {
        return isEnabled;
    }

    public boolean isIncludeInTotal() {
        return includeInTotal;
    }

    public boolean isCompleted() {
        return isCompleted || "completed".equalsIgnoreCase(status);
    }

    public long getCreatedDate() {
        return createdDate;
    }

    public String getPriority() {
        return priority;
    }

    public String getStatus() {
        return status;
    }

    public boolean isPaused() {
        return false;
    }

    public boolean isArchived() {
        return "archived".equalsIgnoreCase(status);
    }

    public double getRemainingAmount() {
        return Math.max(0, targetAmount - savedAmount);
    }

    public int getPercentCompleted() {
        if (targetAmount <= 0) return 0;
        return (int) Math.round(savedAmount / targetAmount * 100);
    }

    public String getPriorityLabel() {
        if ("high".equalsIgnoreCase(priority)) return "Высокий";
        if ("low".equalsIgnoreCase(priority)) return "Низкий";
        return "Средний";
    }
}
