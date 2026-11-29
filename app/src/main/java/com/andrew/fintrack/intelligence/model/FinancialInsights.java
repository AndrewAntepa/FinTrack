package com.andrew.fintrack.intelligence.model;

import java.util.ArrayList;
import java.util.List;

public class FinancialInsights {
    private final String summary;
    private final List<Insight> keyInsights;
    private final List<Recommendation> recommendations;
    private final List<WarningItem> warnings;

    public FinancialInsights(String summary, List<Insight> keyInsights,
                             List<Recommendation> recommendations, List<WarningItem> warnings) {
        this.summary = summary != null ? summary : "";
        this.keyInsights = keyInsights != null ? keyInsights : new ArrayList<>();
        this.recommendations = recommendations != null ? recommendations : new ArrayList<>();
        this.warnings = warnings != null ? warnings : new ArrayList<>();
    }

    public FinancialInsights(String summary, List<Insight> keyInsights,
                             List<Recommendation> recommendations, List<WarningItem> warnings,
                             boolean unused) {
        this(summary, keyInsights, recommendations, warnings);
    }

    public String getSummary() {
        return summary;
    }

    public List<Insight> getKeyInsights() {
        return keyInsights;
    }

    public List<Recommendation> getRecommendations() {
        return recommendations;
    }

    public List<WarningItem> getWarnings() {
        return warnings;
    }

    public boolean isLocalFallback() {
        return true;
    }
}
