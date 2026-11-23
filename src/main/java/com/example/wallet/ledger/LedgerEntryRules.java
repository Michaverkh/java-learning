package com.example.wallet.ledger;

import java.math.BigDecimal;

public final class LedgerEntryRules {
    private LedgerEntryRules() {
    }

    public static void validateAmounts(OperationType operationType, BigDecimal amount, BigDecimal balanceAfter) {
        if (amount.scale() > 2 || balanceAfter.scale() > 2) {
            throw new IllegalArgumentException("amount and balance must have at most two decimal places");
        }

        boolean incoming = operationType == OperationType.DEPOSIT
                || operationType == OperationType.TRANSFER_IN;
        if ((incoming && amount.signum() <= 0) || (!incoming && amount.signum() >= 0)) {
            throw new IllegalArgumentException("amount sign must match operation type and must not be zero");
        }

        if (balanceAfter.signum() < 0) {
            throw new IllegalArgumentException("balanceAfter must be non-negative");
        }
    }
}
