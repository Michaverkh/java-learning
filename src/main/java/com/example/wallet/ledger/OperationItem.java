package com.example.wallet.ledger;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

// Проекция для LedgerEntryEntity
public record OperationItem(
        UUID id,
        UUID operationId,
        OperationType operationType,
        BigDecimal amount,
        BigDecimal balanceAfter,
        Instant createdAt
) {
}
