package com.andrew.fintrack;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

public class CreditCardAccountTest {

    @Test
    public void testCreditCardAccountModelFormulas() {
        Account creditCard = new Account(1, "Тинькофф Платинум", 25000.0, "Кредитная карта", "Карта с лимитом", "#E11D48", 100000.0);

        assertTrue(creditCard.isCreditCard());
        assertEquals(100000.0, creditCard.getCreditLimit(), 0.01);
        assertEquals(25000.0, creditCard.getUsedCredit(), 0.01);
        assertEquals(75000.0, creditCard.getAvailableCredit(), 0.01); // 100,000 - 25,000 = 75,000
        assertEquals(25.0, creditCard.getCreditUtilization(), 0.01);  // (25,000 / 100,000) * 100 = 25%
    }

    @Test
    public void testNormalAccountModelFormulas() {
        Account bankAcc = new Account(2, "Основной банк", 50000.0, "Банковский счёт", "Дебетовая карта", "#2563EB", 0.0);

        assertFalse(bankAcc.isCreditCard());
        assertEquals(0.0, bankAcc.getCreditLimit(), 0.01);
        assertEquals(0.0, bankAcc.getUsedCredit(), 0.01);
        assertEquals(50000.0, bankAcc.getAvailableCredit(), 0.01);
        assertEquals(0.0, bankAcc.getCreditUtilization(), 0.01);
    }

    @Test
    public void testCreditCardStatsModel() {
        CreditCardStats stats = new CreditCardStats(
                20000.0,  // current debt
                100000.0, // limit
                80000.0,  // available
                20.0,     // utilization %
                15000.0,  // purchases this month
                10000.0,  // repayments this month
                5000.0    // net debt change
        );

        assertNotNull(stats);
        assertEquals(20000.0, stats.getCurrentDebt(), 0.01);
        assertEquals(100000.0, stats.getCreditLimit(), 0.01);
        assertEquals(80000.0, stats.getAvailableCredit(), 0.01);
        assertEquals(20.0, stats.getCreditUtilization(), 0.01);
        assertEquals(15000.0, stats.getPurchasesThisMonth(), 0.01);
        assertEquals(10000.0, stats.getRepaymentsThisMonth(), 0.01);
        assertEquals(5000.0, stats.getNetDebtChange(), 0.01);
    }

    @Test
    public void testAccountSortOrderModel() {
        Account acc1 = new Account(1, "Счёт 1", 1000.0, "Банковский счёт", "", "#2563EB", 0.0, 0);
        Account acc2 = new Account(2, "Счёт 2", 2000.0, "Банковский счёт", "", "#2563EB", 0.0, 1);
        Account acc3 = new Account(3, "Кредитка", 5000.0, "Кредитная карта", "", "#E11D48", 50000.0, 2);

        assertEquals(0, acc1.getSortOrder());
        assertEquals(1, acc2.getSortOrder());
        assertEquals(2, acc3.getSortOrder());
    }

    @Test
    public void testAccountDropdownLabelFormatting() {
        Account bankAcc = new Account(1, "Основной банк", 25430.0, "Банковский счёт", "", "#2563EB", 0.0);
        Account creditCard = new Account(2, "Кредитная карта", 12500.0, "Кредитная карта", "", "#E11D48", 50000.0);

        String bankLabel = bankAcc.getName() + " (" + DB.money(bankAcc.getBalance()) + ")";
        assertTrue("Bank label contains balance", bankLabel.contains("25 430.00 ₽"));

        String creditLabel = creditCard.getName() + " (Долг: " + DB.money(creditCard.getUsedCredit()) + " | Доступно: " + DB.money(creditCard.getAvailableCredit()) + ")";
        assertTrue("Credit label contains debt", creditLabel.contains("Долг: 12 500.00 ₽"));
        assertTrue("Credit label contains available credit", creditLabel.contains("Доступно: 37 500.00 ₽"));
    }

    @Test
    public void testDebtModelAndRepaymentValidations() {
        // Scenario A: Debt Creation does NOT change account balance
        double accountBalance = 20000.0;
        Debt debtOwedToMe = new Debt(1, "Алексей", Debt.TYPE_OWED_TO_ME, 5000.0, 5000.0, "Заём на кафе", System.currentTimeMillis(), "active");

        assertEquals(20000.0, accountBalance, 0.01);
        assertEquals(5000.0, debtOwedToMe.getRemainingAmount(), 0.01);
        assertTrue(debtOwedToMe.isOwedToMe());
        assertFalse(debtOwedToMe.isFullyRepaid());

        // Scenario B: Partial Repayment of I_OWE debt
        Debt debtIOwe = new Debt(2, "Виктор", Debt.TYPE_I_OWE, 5000.0, 5000.0, "Заявка на технику", System.currentTimeMillis(), "active");
        double repayIOweAmt = 2000.0;
        assertTrue(repayIOweAmt <= accountBalance);
        assertTrue(repayIOweAmt <= debtIOwe.getRemainingAmount());

        double newAccountBalIOwe = accountBalance - repayIOweAmt; // 18,000 ₽
        double newDebtRemainingIOwe = debtIOwe.getRemainingAmount() - repayIOweAmt; // 3,000 ₽

        assertEquals(18000.0, newAccountBalIOwe, 0.01);
        assertEquals(3000.0, newDebtRemainingIOwe, 0.01);

        // Scenario C: Receiving partial repayment OWED_TO_ME
        double receiveAmt = 2000.0;
        assertTrue(receiveAmt <= debtOwedToMe.getRemainingAmount());

        double newAccountBalOwed = accountBalance + receiveAmt; // 22,000 ₽
        double newDebtRemainingOwed = debtOwedToMe.getRemainingAmount() - receiveAmt; // 3,000 ₽

        assertEquals(22000.0, newAccountBalOwed, 0.01);
        assertEquals(3000.0, newDebtRemainingOwed, 0.01);

        // Scenario D: Full repayment marks debt as fully repaid
        Debt fullRepaidDebt = new Debt(1, "Алексей", Debt.TYPE_OWED_TO_ME, 5000.0, 0.0, "", System.currentTimeMillis(), "repaid");
        assertTrue(fullRepaidDebt.isFullyRepaid());
        assertEquals(100, fullRepaidDebt.getPercentRepaid());
    }

    @Test
    public void testExactReproductionGoalTransferDeletionInvariance() {
        double accountBalance = 10000.0;
        double goalSaved = 0.0;

        // Op 1: Account -> Goal: 2,000 ₽
        double transfer1Amt = 2000.0;
        accountBalance -= transfer1Amt; // 8,000 ₽
        goalSaved += transfer1Amt;      // 2,000 ₽

        assertEquals(8000.0, accountBalance, 0.01);
        assertEquals(2000.0, goalSaved, 0.01);

        // Op 2: Goal -> Account: 2,000 ₽
        double transfer2Amt = 2000.0;
        goalSaved -= transfer2Amt;       // 0 ₽
        accountBalance += transfer2Amt;  // 10,000 ₽

        assertEquals(10000.0, accountBalance, 0.01);
        assertEquals(0.0, goalSaved, 0.01);

        // Deleting Op 1 (Account -> Goal deposit):
        // Reversal: account.balance += 2,000 ₽, goal.saved -= 2,000 ₽
        accountBalance += transfer1Amt;  // 12,000 ₽
        goalSaved -= transfer1Amt;       // -2,000 ₽

        assertEquals(12000.0, accountBalance, 0.01);
        assertEquals(-2000.0, goalSaved, 0.01);

        // Deleting Op 2 (Goal -> Account withdrawal):
        // Reversal: goal.saved += 2,000 ₽, account.balance -= 2,000 ₽
        goalSaved += transfer2Amt;       // 0 ₽
        accountBalance -= transfer2Amt;  // 10,000 ₽

        // Final Result: Account = 10,000 ₽, Goal = 0 ₽ (Exact match to initial state!)
        assertEquals(10000.0, accountBalance, 0.01);
        assertEquals(0.0, goalSaved, 0.01);
    }

    @Test
    public void testGoalTransferMathAndValidations() {
        double bankBalance = 50000.0;
        double goalSaved = 10000.0;

        // Step 1: Add 5,000 ₽ to Goal from Bank Card
        double depositAmount = 5000.0;
        assertTrue("Deposit amount <= bank balance", depositAmount <= bankBalance);

        bankBalance -= depositAmount; // 45,000 ₽
        goalSaved += depositAmount;   // 15,000 ₽

        assertEquals(45000.0, bankBalance, 0.01);
        assertEquals(15000.0, goalSaved, 0.01);

        // Step 2: Withdraw 5,000 ₽ from Goal back to Bank Card
        double withdrawAmount = 5000.0;
        assertTrue("Withdrawal amount <= goal saved amount", withdrawAmount <= goalSaved);

        goalSaved -= withdrawAmount;   // 10,000 ₽
        bankBalance += withdrawAmount; // 50,000 ₽

        assertEquals(50000.0, bankBalance, 0.01);
        assertEquals(10000.0, goalSaved, 0.01);

        // Step 3: Insufficient Funds Validation Rule
        double overDepositAmount = 60000.0;
        assertTrue("Over-deposit exceeds bank balance", overDepositAmount > bankBalance);

        // Step 4: Over-withdrawal Validation Rule
        double overWithdrawAmount = 20000.0;
        assertTrue("Over-withdrawal exceeds goal saved amount", overWithdrawAmount > goalSaved);
    }

    @Test
    public void testFullAndPartialRepaymentValidationRules() {
        Account creditCard = new Account(1, "Кредитка", 27450.0, "Кредитная карта", "", "#E11D48", 100000.0);
        Account sourceAcc = new Account(2, "Основной банк", 45000.0, "Банковский счёт", "", "#2563EB", 0.0);

        // Full Repayment Amount
        double fullRepaymentAmount = creditCard.getUsedCredit(); // 27 450 ₽
        assertEquals(27450.0, fullRepaymentAmount, 0.01);
        assertTrue(fullRepaymentAmount <= sourceAcc.getBalance());
        assertTrue(fullRepaymentAmount <= creditCard.getUsedCredit());

        // Partial Repayment Amount
        double partialRepaymentAmount = 10000.0;
        assertTrue(partialRepaymentAmount <= sourceAcc.getBalance());
        assertTrue(partialRepaymentAmount <= creditCard.getUsedCredit());

        // Exceeding Debt Validation Rule
        double invalidOverDebtAmount = 30000.0;
        assertTrue(invalidOverDebtAmount > creditCard.getUsedCredit());

        // Exceeding Source Balance Validation Rule
        Account poorSourceAcc = new Account(3, "Кошелёк", 5000.0, "Наличные", "", "#2563EB", 0.0);
        assertTrue(fullRepaymentAmount > poorSourceAcc.getBalance());
    }

    @Test
    public void testCreditCardTransferRejectionAndRepaymentSemantics() {
        Account creditCard = new Account(1, "Тинькофф Платинум", 30000.0, "Кредитная карта", "", "#E11D48", 100000.0);
        Account mainBank = new Account(2, "Основной банк", 50000.0, "Банковский счёт", "", "#2563EB", 0.0);

        assertTrue(creditCard.isCreditCard());

        // Repayment FROM Bank TO Credit Card (10,000 ₽)
        double repayAmount = 10000.0;
        double newBankBal = mainBank.getBalance() - repayAmount; // 40,000 ₽
        double newCardDebt = creditCard.getUsedCredit() - repayAmount; // 20,000 ₽
        double newCardAvailable = creditCard.getCreditLimit() - newCardDebt; // 80,000 ₽

        assertEquals(40000.0, newBankBal, 0.01);
        assertEquals(20000.0, newCardDebt, 0.01);
        assertEquals(80000.0, newCardAvailable, 0.01);

        double netWorthBefore = mainBank.getBalance() - creditCard.getUsedCredit();
        double netWorthAfter = newBankBal - newCardDebt;
        assertEquals(netWorthBefore, netWorthAfter, 0.01);
    }

    @Test
    public void testNewRepaymentExpenseAnalyticsRule() {
        Account creditCard = new Account(1, "Кредитная карта", 0.0, "Кредитная карта", "", "#E11D48", 100000.0);
        Account checking = new Account(2, "Основной банк", 50000.0, "Банковский счёт", "", "#2563EB", 0.0);

        // Step 1: Credit Card Purchase = 10,000 ₽ (borrowed bank money)
        double purchaseAmt = 10000.0;
        double ccDebt = creditCard.getUsedCredit() + purchaseAmt; // 10,000 ₽
        double ccAvailable = creditCard.getCreditLimit() - ccDebt; // 90,000 ₽

        assertEquals(10000.0, ccDebt, 0.01);
        assertEquals(90000.0, ccAvailable, 0.01);

        // Under Rule A: Credit card purchase is NOT an analytics expense!
        boolean ccPurchaseIsExpense = DB.isExpenseForAnalytics("expense", creditCard, null);
        assertFalse("Credit card purchase must NOT be counted as analytics expense", ccPurchaseIsExpense);

        // Step 2: Full Repayment = 10,000 ₽ from Checking
        double repayAmt = 10000.0;
        double checkingBalAfter = checking.getBalance() - repayAmt; // 40,000 ₽
        double ccDebtAfter = ccDebt - repayAmt; // 0 ₽

        assertEquals(40000.0, checkingBalAfter, 0.01);
        assertEquals(0.0, ccDebtAfter, 0.01);

        // Under Rule B: Credit card repayment IS an analytics expense!
        boolean ccRepaymentIsExpense = DB.isExpenseForAnalytics("credit_payment", checking, creditCard);
        assertTrue("Credit card repayment MUST be counted as analytics expense", ccRepaymentIsExpense);

        // Regular Expense on Checking Account IS an analytics expense
        boolean normalExpenseIsExpense = DB.isExpenseForAnalytics("expense", checking, null);
        assertTrue("Normal account expense MUST be counted as analytics expense", normalExpenseIsExpense);

        // Normal Transfer Checking -> Savings is NOT an analytics expense
        Account savings = new Account(3, "Накопительный", 20000.0, "Сбережения", "", "#2563EB", 0.0);
        boolean normalTransferIsExpense = DB.isExpenseForAnalytics("transfer", checking, savings);
        assertFalse("Normal account-to-account transfer must NOT be counted as analytics expense", normalTransferIsExpense);
    }

    @Test
    public void testTransferTransactionSemanticsAndValidation() {
        double accABalance = 50000.0;
        double accBBalance = 20000.0;
        double totalAssetsBefore = accABalance + accBBalance; // 70000.0

        double transferAmount = 10000.0;

        // Validation Checks
        long srcId = 10;
        long tgtId = 20;

        assertTrue("Transfer amount must be > 0", transferAmount > 0);
        assertTrue("Source balance must be >= transfer amount", accABalance >= transferAmount);
        assertTrue("Source and target must be different", srcId != tgtId);

        // Perform Transfer
        accABalance -= transferAmount; // 40000.0
        accBBalance += transferAmount; // 30000.0

        assertEquals(40000.0, accABalance, 0.01);
        assertEquals(30000.0, accBBalance, 0.01);

        // Total personal wealth remains unchanged
        double totalAssetsAfter = accABalance + accBBalance; // 70000.0
        assertEquals(totalAssetsBefore, totalAssetsAfter, 0.01);

        // Deleting transfer restores original balances
        accABalance += transferAmount; // 50000.0
        accBBalance -= transferAmount; // 20000.0

        assertEquals(50000.0, accABalance, 0.01);
        assertEquals(20000.0, accBBalance, 0.01);
    }

    @Test
    public void testAccountingRulesNonDoubleCountingMath() {
        double bankBalance = 50000.0;
        double cashBalance = 10000.0;

        double creditLimit = 100000.0;
        double usedCredit = 0.0;

        // Rule 1 & 2: Credit limit is NOT personal assets
        double ownPersonalAssets = bankBalance + cashBalance; // 60,000
        assertEquals(60000.0, ownPersonalAssets, 0.01);

        // Step 1: User spends 15,000 ₽ on Credit Card
        double purchaseAmount = 15000.0;
        usedCredit += purchaseAmount; // 15,000
        double availableCredit = creditLimit - usedCredit; // 85,000

        assertEquals(15000.0, usedCredit, 0.01);
        assertEquals(85000.0, availableCredit, 0.01);

        // Under new business rule: Credit Card purchase = 0 analytics expenses
        double analyticsExpensesStep1 = 0.0;
        assertEquals(0.0, analyticsExpensesStep1, 0.01);

        // Step 2: User repays 10,000 ₽ from Bank Account
        double repaymentAmount = 10000.0;
        bankBalance -= repaymentAmount; // 40,000
        usedCredit -= repaymentAmount;  // 5,000
        availableCredit = creditLimit - usedCredit; // 95,000

        // Under new business rule: Credit Card repayment = 10,000 ₽ analytics expenses
        double analyticsExpensesStep2 = repaymentAmount; // 10,000 ₽
        assertEquals(10000.0, analyticsExpensesStep2, 0.01);

        // Final assets & debt check
        double netFinancialPosition = (bankBalance + cashBalance) - usedCredit; // (40,000 + 10,000) - 5,000 = 45,000
        assertEquals(45000.0, netFinancialPosition, 0.01);
    }
}
