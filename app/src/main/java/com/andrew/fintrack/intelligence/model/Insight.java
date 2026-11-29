package com.andrew.fintrack.intelligence.model;

public class Insight {
    private final String title;
    private final String description;
    private final String category;
    private final String severity; // "info", "warning", "positive"

    public Insight(String title, String description, String category, String severity) {
        this.title = title;
        this.description = description;
        this.category = category;
        this.severity = severity != null ? severity : "info";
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

    public String getSeverity() {
        return severity;
    }
}
