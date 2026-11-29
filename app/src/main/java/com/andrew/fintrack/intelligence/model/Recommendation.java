package com.andrew.fintrack.intelligence.model;

public class Recommendation {
    private final String title;
    private final String description;
    private final String relatedCategory;
    private final String reasonWhy;

    public Recommendation(String title, String description, String relatedCategory, String reasonWhy) {
        this.title = title;
        this.description = description;
        this.relatedCategory = relatedCategory;
        this.reasonWhy = reasonWhy;
    }

    public String getTitle() {
        return title;
    }

    public String getDescription() {
        return description;
    }

    public String getRelatedCategory() {
        return relatedCategory;
    }

    public String getReasonWhy() {
        return reasonWhy;
    }
}
