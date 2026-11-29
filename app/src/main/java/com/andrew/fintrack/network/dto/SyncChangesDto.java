package com.andrew.fintrack.network.dto;

import com.google.gson.JsonObject;
import com.google.gson.annotations.SerializedName;

import java.util.ArrayList;
import java.util.List;

public class SyncChangesDto {
    @SerializedName("accounts")
    private List<JsonObject> accounts = new ArrayList<>();

    @SerializedName("transactions")
    private List<JsonObject> transactions = new ArrayList<>();

    @SerializedName("debts")
    private List<JsonObject> debts = new ArrayList<>();

    @SerializedName("debt_repayments")
    private List<JsonObject> debtRepayments = new ArrayList<>();

    @SerializedName("goals")
    private List<JsonObject> goals = new ArrayList<>();

    @SerializedName("budgets")
    private List<JsonObject> budgets = new ArrayList<>();

    @SerializedName("recurring_tx")
    private List<JsonObject> recurringTx = new ArrayList<>();

    @SerializedName("favorite_tx")
    private List<JsonObject> favoriteTx = new ArrayList<>();

    @SerializedName("categories")
    private List<JsonObject> categories = new ArrayList<>();

    @SerializedName("user_classification_rules")
    private List<JsonObject> classificationRules = new ArrayList<>();

    @SerializedName("balance_adjustments")
    private List<JsonObject> balanceAdjustments = new ArrayList<>();

    public List<JsonObject> getAccounts() {
        return accounts;
    }

    public List<JsonObject> getTransactions() {
        return transactions;
    }

    public List<JsonObject> getDebts() {
        return debts;
    }

    public List<JsonObject> getDebtRepayments() {
        return debtRepayments;
    }

    public List<JsonObject> getGoals() {
        return goals;
    }

    public List<JsonObject> getBudgets() {
        return budgets;
    }

    public List<JsonObject> getRecurringTx() {
        return recurringTx;
    }

    public List<JsonObject> getFavoriteTx() {
        return favoriteTx;
    }

    public List<JsonObject> getCategories() {
        return categories;
    }

    public List<JsonObject> getClassificationRules() {
        return classificationRules;
    }

    public List<JsonObject> getBalanceAdjustments() {
        return balanceAdjustments;
    }
}
