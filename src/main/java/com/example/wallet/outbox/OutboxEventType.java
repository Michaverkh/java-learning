package com.example.wallet.outbox;

import jakarta.persistence.EnumeratedValue;

public enum OutboxEventType {
    MONEY_DEPOSITED("MoneyDeposited"),
    MONEY_WITHDRAWN("MoneyWithdrawn"),
    TRANSFER_COMPLETED("TransferCompleted");

    @EnumeratedValue
    private final String databaseValue;

    OutboxEventType(String databaseValue) {
        this.databaseValue = databaseValue;
    }
}
