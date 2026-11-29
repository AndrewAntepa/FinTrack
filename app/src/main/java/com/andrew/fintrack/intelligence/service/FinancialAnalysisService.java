package com.andrew.fintrack.intelligence.service;

import com.andrew.fintrack.intelligence.model.FinancialAnalysis;
import com.andrew.fintrack.intelligence.model.FinancialInsights;

public interface FinancialAnalysisService {
    FinancialInsights generateInsights(FinancialAnalysis analysis);
}
