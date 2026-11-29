package com.andrew.fintrack;

public class Account {
    private final long id;
    private final String name;
    private final double balance;
    private final String type;
    private final String description;
    private final String color;
    private final double creditLimit;
    private final int sortOrder;

    public Account(long id, String name, double balance, String type, String description, String color) {
        this(id, name, balance, type, description, color, 0.0, 0);
    }

    public Account(long id, String name, double balance, String type, String description, String color, double creditLimit) {
        this(id, name, balance, type, description, color, creditLimit, 0);
    }

    public Account(long id, String name, double balance, String type, String description, String color, double creditLimit, int sortOrder) {
        this.id = id;
        this.name = name;
        this.balance = balance;
        this.type = type;
        this.description = description;
        this.color = color;
        this.creditLimit = creditLimit;
        this.sortOrder = sortOrder;
    }

    public long getId() {
        return id;
    }

    public String getName() {
        return name;
    }

    public double getBalance() {
        return balance;
    }

    public String getType() {
        return type;
    }

    public String getDescription() {
        return description;
    }

    public String getColor() {
        return color;
    }

    public double getCreditLimit() {
        return creditLimit;
    }

    public int getSortOrder() {
        return sortOrder;
    }

    public boolean isCreditCard() {
        return "Кредитная карта".equalsIgnoreCase(type) || "CREDIT_CARD".equalsIgnoreCase(type);
    }

    public double getUsedCredit() {
        return isCreditCard() ? Math.max(0, balance) : 0.0;
    }

    public double getAvailableCredit() {
        return isCreditCard() ? Math.max(0, creditLimit - getUsedCredit()) : Math.max(0, balance);
    }

    public double getCreditUtilization() {
        return (isCreditCard() && creditLimit > 0) ? (getUsedCredit() / creditLimit * 100.0) : 0.0;
    }
}
