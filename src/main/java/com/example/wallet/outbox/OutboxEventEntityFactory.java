package com.example.wallet.outbox;

import com.example.wallet.outbox.entity.OutboxEventEntity;
import com.example.wallet.shared.money.Money;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

public final class OutboxEventEntityFactory {
    private OutboxEventEntityFactory() {
    }

    public static OutboxEventEntity moneyDeposited(
            UUID accountId, UUID operationId, Money money, String correlationId, Instant operationTime
    ) {
        Map<String, Object> payload = Map.of(
                "accountId", accountId.toString(),
                "operationId", operationId.toString(),
                "amount", money.getAmount().setScale(2).toPlainString(),
                "currency", money.getCurrency().name(),
                "correlationId", correlationId
        );
        return new OutboxEventEntity(OutboxAggregateType.ACCOUNT, accountId,
                OutboxEventType.MONEY_DEPOSITED, payload, operationTime);
    }
}
