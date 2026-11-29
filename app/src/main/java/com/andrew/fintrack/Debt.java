package com.andrew.fintrack;

public class Debt {
    public static final String TYPE_OWED_TO_ME = "OWED_TO_ME";
    public static final String TYPE_I_OWE = "I_OWE";

    private final long id;
    private final String personName;
    private final String type;
    private final double originalAmount;
    private final double remainingAmount;
    private final String description;
    private final long createdDate;
    private final String status;

    public Debt(long id, String personName, String type, double originalAmount,
                double remainingAmount, String description, long createdDate, String status) {
        this.id = id;
        this.personName = personName;
        this.type = type != null ? type : TYPE_OWED_TO_ME;
        this.originalAmount = originalAmount;
        this.remainingAmount = remainingAmount;
        this.description = description;
        this.createdDate = createdDate;
        this.status = status != null ? status : (remainingAmount <= 0 ? "repaid" : "active");
    }

    public long getId() {
        return id;
    }

    public String getPersonName() {
        return personName;
    }

    public String getType() {
        return type;
    }

    public double getOriginalAmount() {
        return originalAmount;
    }

    public double getRemainingAmount() {
        return remainingAmount;
    }

    public String getDescription() {
        return description;
    }

    public long getCreatedDate() {
        return createdDate;
    }

    public String getStatus() {
        return status;
    }

    public boolean isOwedToMe() {
        return TYPE_OWED_TO_ME.equalsIgnoreCase(type);
    }

    public boolean isIOwe() {
        return TYPE_I_OWE.equalsIgnoreCase(type);
    }

    public boolean isFullyRepaid() {
        return remainingAmount <= 0.001 || "repaid".equalsIgnoreCase(status);
    }

    public double getRepaidAmount() {
        return Math.max(0, originalAmount - remainingAmount);
    }

    public int getPercentRepaid() {
        if (originalAmount <= 0) return 100;
        return (int) Math.round(getRepaidAmount() / originalAmount * 100.0);
    }
}
