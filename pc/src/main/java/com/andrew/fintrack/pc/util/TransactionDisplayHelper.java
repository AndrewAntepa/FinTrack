package com.andrew.fintrack.pc.util;

import com.andrew.fintrack.pc.network.dto.TransactionDto;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Presentation helpers for transaction rows. The server stores a transfer as
 * two tx rows sharing one op_group_id (":out" and ":in"); the client collapses
 * them into a single "Account A → Account B" row.
 */
public final class TransactionDisplayHelper {
    private static final String INCOMING_SUFFIX = ":in";
    private static final String OUTGOING_SUFFIX = ":out";
    private static final String DASH = "—";

    private TransactionDisplayHelper() {
    }

    /**
     * Drops the incoming half of a transfer when the outgoing half is present
     * in the same response. A lone incoming row (e.g. account filter on the
     * recipient) is kept and rendered with reversed direction.
     */
    public static List<TransactionDto> prepareForDisplay(List<TransactionDto> transactions) {
        if (transactions == null || transactions.isEmpty()) {
            return new ArrayList<>();
        }

        Set<String> groupsWithOutgoing = new HashSet<>();
        for (TransactionDto transaction : transactions) {
            if (transaction != null
                    && !isBlank(transaction.getOpGroupId())
                    && isOutgoingOperation(transaction.getOperationId())) {
                groupsWithOutgoing.add(transaction.getOpGroupId());
            }
        }

        List<TransactionDto> result = new ArrayList<>(transactions.size());
        for (TransactionDto transaction : transactions) {
            if (transaction == null) {
                continue;
            }
            if (!isBlank(transaction.getOpGroupId())
                    && groupsWithOutgoing.contains(transaction.getOpGroupId())
                    && isIncomingOperation(transaction.getOperationId())) {
                continue;
            }
            result.add(transaction);
        }
        return result;
    }

    /**
     * Formats the "Счёт" column. Transfers and credit-card payments with a
     * target account render as "source → target"; the direction of an incoming
     * transfer row is derived from its operation_id.
     */
    public static String accountLabel(TransactionDto transaction, Map<String, String> accountNames) {
        if (transaction == null) {
            return DASH;
        }
        String type = transaction.getType() == null ? "" : transaction.getType();
        String accountId = transaction.getAccountId();
        String targetAccountId = transaction.getTargetAccountId();

        boolean pairType = "transfer".equalsIgnoreCase(type)
                || "credit_payment".equalsIgnoreCase(type);
        if (pairType && !isBlank(targetAccountId)) {
            String sourceId = accountId;
            String targetId = targetAccountId;
            if (isIncomingOperation(transaction.getOperationId())) {
                sourceId = targetAccountId;
                targetId = accountId;
            }
            return accountName(accountNames, sourceId) + " → " + accountName(accountNames, targetId);
        }
        return accountName(accountNames, accountId);
    }

    public static boolean isIncomingOperation(String operationId) {
        return operationId != null
                && operationId.toLowerCase(Locale.ROOT).endsWith(INCOMING_SUFFIX);
    }

    public static boolean isOutgoingOperation(String operationId) {
        return operationId != null
                && operationId.toLowerCase(Locale.ROOT).endsWith(OUTGOING_SUFFIX);
    }

    private static String accountName(Map<String, String> accountNames, String accountId) {
        if (isBlank(accountId) || accountNames == null) {
            return DASH;
        }
        String name = accountNames.get(accountId);
        return isBlank(name) ? DASH : name;
    }

    private static boolean isBlank(String value) {
        return value == null || value.trim().isEmpty();
    }
}
