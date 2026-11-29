package com.andrew.fintrack.pc.util;

import static org.junit.Assert.assertEquals;

import com.andrew.fintrack.pc.network.dto.TransactionDto;
import com.google.gson.Gson;

import org.junit.Test;

import java.util.List;
import java.util.Map;

public class TransactionDisplayHelperTest {
    private static final Map<String, String> NAMES = Map.of(
            "cash", "Наличные",
            "card", "Карта",
            "credit", "Кредитка");

    private static TransactionDto dto(String json) {
        return new Gson().fromJson(json, TransactionDto.class);
    }

    private static TransactionDto transferOut() {
        return dto("{\"id\":\"out-row\",\"type\":\"transfer\",\"amount_minor\":1000,"
                + "\"account_id\":\"cash\",\"target_account_id\":\"card\","
                + "\"op_group_id\":\"group-1\",\"operation_id\":\"group-1:out\"}");
    }

    private static TransactionDto transferIn() {
        return dto("{\"id\":\"in-row\",\"type\":\"transfer\",\"amount_minor\":1000,"
                + "\"account_id\":\"card\",\"target_account_id\":\"cash\","
                + "\"op_group_id\":\"group-1\",\"operation_id\":\"group-1:in\"}");
    }

    @Test
    public void mergesTransferPairAndKeepsOutgoingRow() {
        List<TransactionDto> result = TransactionDisplayHelper.prepareForDisplay(
                List.of(transferIn(), transferOut()));

        assertEquals(1, result.size());
        assertEquals("out-row", result.get(0).getId());
        assertEquals("Наличные → Карта",
                TransactionDisplayHelper.accountLabel(result.get(0), NAMES));
    }

    @Test
    public void keepsIncomingRowWhenFilteredByRecipientAccount() {
        List<TransactionDto> result = TransactionDisplayHelper.prepareForDisplay(
                List.of(transferIn()));

        assertEquals(1, result.size());
        assertEquals("in-row", result.get(0).getId());
        assertEquals("Наличные → Карта",
                TransactionDisplayHelper.accountLabel(result.get(0), NAMES));
    }

    @Test
    public void formatsCreditPaymentAndSimpleTransactions() {
        TransactionDto creditPayment = dto("{\"id\":\"cp\",\"type\":\"credit_payment\","
                + "\"amount_minor\":500,\"account_id\":\"cash\",\"target_account_id\":\"credit\","
                + "\"operation_id\":\"cp-id\"}");
        assertEquals("Наличные → Кредитка",
                TransactionDisplayHelper.accountLabel(creditPayment, NAMES));

        TransactionDto expense = dto("{\"id\":\"exp\",\"type\":\"expense\","
                + "\"amount_minor\":100,\"account_id\":\"cash\"}");
        assertEquals("Наличные", TransactionDisplayHelper.accountLabel(expense, NAMES));
    }

    @Test
    public void ignoresRowsWithoutOpGroupWhenMerging() {
        TransactionDto first = dto("{\"id\":\"one\",\"type\":\"expense\",\"account_id\":\"cash\"}");
        TransactionDto second = dto("{\"id\":\"two\",\"type\":\"income\",\"account_id\":\"cash\"}");

        List<TransactionDto> result =
                TransactionDisplayHelper.prepareForDisplay(List.of(first, second));

        assertEquals(2, result.size());
    }
}
