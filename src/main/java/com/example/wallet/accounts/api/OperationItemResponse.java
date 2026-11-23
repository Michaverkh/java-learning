package com.example.wallet.accounts.api;

import java.time.Instant;
import java.util.UUID;

public record OperationItemResponse(
        UUID id,
        UUID operationId,
        String operationType,
        String amount,
        String balanceAfter,
        Instant createdAt
) {
}
