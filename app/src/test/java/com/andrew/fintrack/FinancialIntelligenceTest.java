package com.andrew.fintrack;

import com.andrew.fintrack.intelligence.calculator.SavingsOpportunityAnalyzer;
import com.andrew.fintrack.intelligence.model.AnomalousExpense;
import com.andrew.fintrack.intelligence.model.CategoryStat;
import com.andrew.fintrack.intelligence.model.FinancialAnalysis;
import com.andrew.fintrack.intelligence.model.FinancialInsights;
import com.andrew.fintrack.intelligence.model.Insight;
import com.andrew.fintrack.intelligence.model.MonthlyTrendStat;
import com.andrew.fintrack.intelligence.model.PeriodComparisonStat;
import com.andrew.fintrack.intelligence.model.Recommendation;
import com.andrew.fintrack.intelligence.model.RecurringStat;
import com.andrew.fintrack.intelligence.model.SavingsOpportunity;
import com.andrew.fintrack.intelligence.service.LocalFinancialAnalysisService;

import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

public class FinancialIntelligenceTest {

    @Test
    public void testFinancialAnalysisModelCalculations() {
        double income = 100000.0;
        double expenses = 60000.0;
        double balance = income - expenses; // 40000
        double savingsRate = (balance / income) * 100.0; // 40.0%

        List<CategoryStat> topCats = new ArrayList<>();
        topCats.add(new CategoryStat("Еда", 30000.0, 50.0, 15, 5.0));
        topCats.add(new CategoryStat("Жильё", 20000.0, 33.3, 2, 0.0));

        List<AnomalousExpense> unusual = new ArrayList<>();
        unusual.add(new AnomalousExpense(1, 15000.0, "Покупки", "Новый гаджет", System.currentTimeMillis(), 3.0, "Аномально высокая сумма"));

        List<RecurringStat> recurring = new ArrayList<>();
        recurring.add(new RecurringStat("Подписки", 1500.0, "Ежемесячно", 2));

        PeriodComparisonStat comparison = new PeriodComparisonStat(60000.0, 50000.0, 20.0, "increasing");
        List<MonthlyTrendStat> trends = new ArrayList<>();
        trends.add(new MonthlyTrendStat("Март", 100000.0, 50000.0, 50000.0));
        trends.add(new MonthlyTrendStat("Апрель", 100000.0, 60000.0, 40000.0));

        FinancialAnalysis analysis = new FinancialAnalysis(
                income, expenses, balance, savingsRate, 2000.0, 55000.0,
                topCats, unusual, recurring, comparison, trends, 20, true, "OK"
        );

        assertEquals(100000.0, analysis.getTotalIncome(), 0.01);
        assertEquals(60000.0, analysis.getTotalExpenses(), 0.01);
        assertEquals(40000.0, analysis.getNetBalance(), 0.01);
        assertEquals(40.0, analysis.getSavingsRate(), 0.01);
        assertEquals(2, analysis.getTopCategories().size());
        assertEquals(1, analysis.getUnusualTransactions().size());
        assertEquals(1, analysis.getRecurringExpenses().size());
        assertEquals("increasing", analysis.getPeriodComparison().getTrendDirection());
        assertTrue(analysis.isHasSufficientData());
    }

    @Test
    public void testEmptyDataAnalysisHandling() {
        FinancialAnalysis emptyAnalysis = new FinancialAnalysis(
                0.0, 0.0, 0.0, 0.0, 0.0, 0.0,
                new ArrayList<>(), new ArrayList<>(), new ArrayList<>(),
                new PeriodComparisonStat(0.0, 0.0, 0.0, "stable"),
                new ArrayList<>(), 0, false, "Нет данных"
        );

        assertFalse(emptyAnalysis.isHasSufficientData());
        assertEquals(0, emptyAnalysis.getTotalTxCount());

        LocalFinancialAnalysisService service = new LocalFinancialAnalysisService();
        FinancialInsights insights = service.generateInsights(emptyAnalysis);

        assertNotNull(insights);
        assertTrue(insights.getSummary().contains("недостаточно"));
    }

    @Test
    public void testSavingsOpportunityModelAndWhatIfCalculator() {
        SavingsOpportunity opp = new SavingsOpportunity(
                1, SavingsOpportunity.Type.CATEGORY_INCREASE,
                "Рост трат в категории «Еда» (+40%)",
                "Траты превышают историческую базу",
                "Еда",
                10000.0, 6000.0, 2000.0, 40.0, 15,
                SavingsOpportunity.Priority.HIGH,
                SavingsOpportunity.Confidence.HIGH,
                "За 30 дней совершено 15 покупок.",
                "Сокращение на 20% даст 2000 ₽ / мес.",
                "Текущий месяц"
        );

        assertEquals("Еда", opp.getCategory());
        assertEquals(10000.0, opp.getCurrentAmount(), 0.01);
        assertEquals(2000.0, opp.getPotentialMonthlySaving(), 0.01);
        assertEquals(24000.0, opp.getPotentialAnnualSaving(), 0.01);
        assertEquals(SavingsOpportunity.Priority.HIGH, opp.getPriority());

        // Test "What-If" Calculator Math (10%, 20%, 30%, 50%)
        double currentAmount = opp.getCurrentAmount(); // 10000.0
        assertEquals(1000.0, Math.round(currentAmount * 0.10), 0.01); // 10%
        assertEquals(2000.0, Math.round(currentAmount * 0.20), 0.01); // 20%
        assertEquals(3000.0, Math.round(currentAmount * 0.30), 0.01); // 30%
        assertEquals(5000.0, Math.round(currentAmount * 0.50), 0.01); // 50%

        // Annualized
        assertEquals(12000.0, Math.round(currentAmount * 0.10) * 12.0, 0.01);
        assertEquals(60000.0, Math.round(currentAmount * 0.50) * 12.0, 0.01);
    }

    @Test
    public void testNonOverlappingPotentialCalculation() {
        List<SavingsOpportunity> list = new ArrayList<>();

        // 2 opportunities in same category "Еда"
        list.add(new SavingsOpportunity(
                1, SavingsOpportunity.Type.CATEGORY_INCREASE, "Рост Еда", "", "Еда",
                10000.0, 6000.0, 2000.0, 40.0, 15,
                SavingsOpportunity.Priority.HIGH, SavingsOpportunity.Confidence.HIGH, "", "", "Текущий месяц"
        ));
        list.add(new SavingsOpportunity(
                2, SavingsOpportunity.Type.FREQUENT_SMALL_PURCHASES, "Частые мелкие покупки Еда", "", "Еда",
                10000.0, 0, 1500.0, 0, 15,
                SavingsOpportunity.Priority.MEDIUM, SavingsOpportunity.Confidence.HIGH, "", "", "Текущий месяц"
        ));

        // 1 opportunity in category "Такси"
        list.add(new SavingsOpportunity(
                3, SavingsOpportunity.Type.CATEGORY_INCREASE, "Рост Такси", "", "Такси",
                5000.0, 2000.0, 1000.0, 150.0, 8,
                SavingsOpportunity.Priority.HIGH, SavingsOpportunity.Confidence.HIGH, "", "", "Текущий месяц"
        ));

        // Non-overlapping total potential must take max for "Еда" (2000) + "Такси" (1000) = 3000 ₽ / month
        double totalPotential = SavingsOpportunityAnalyzer.calculateTotalMonthlyPotential(list);
        assertEquals(3000.0, totalPotential, 0.01);
    }

    @Test
    public void testMonthOverMonthCalculation() {
        double current = 75000.0;
        double previous = 50000.0;
        double change = ((current - previous) / previous) * 100.0;

        assertEquals(50.0, change, 0.01);
    }
}
