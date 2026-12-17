package com.example.wallet.outbox;

import com.example.wallet.shared.money.Money;

import java.time.Instant;
import java.util.UUID;

public record MoneyOperation(
        UUID accountId,
        UUID operationId,
        Money money,
        String correlationId,
        Instant operationTime
) {
}
