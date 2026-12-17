package com.example.wallet.outbox;

import com.example.wallet.outbox.entity.OutboxEventEntity;
import com.example.wallet.shared.money.Currency;
import com.example.wallet.transfers.entity.TransferEntity;

import java.math.BigDecimal;
import java.util.HashMap;
import java.util.Map;

import static java.util.Objects.requireNonNull;

public final class OutboxEventEntityFactory {
    private OutboxEventEntityFactory() {
    }

    public static OutboxEventEntity moneyDeposited(
            MoneyOperation operation
    ) {
        Map<String, Object> payload = createPayload(
                operation
        );
        return new OutboxEventEntity(OutboxAggregateType.ACCOUNT, operation.accountId(),
                OutboxEventType.MONEY_DEPOSITED, payload, operation.operationTime());
    }

    public static OutboxEventEntity moneyWithdrew(
            MoneyOperation operation
    ) {
        Map<String, Object> payload = createPayload(
                operation
        );
        return new OutboxEventEntity(OutboxAggregateType.ACCOUNT, operation.accountId(),
                OutboxEventType.MONEY_WITHDRAWN, payload, operation.operationTime());
    }

    public static OutboxEventEntity transferCompleted(TransferEntity transfer, String correlationId) {
        requireNonNull(transfer);
        Map<String, Object> payload = createPayload(
                Map.of(
                        "transferId", transfer.getId().toString(),
                        "sourceAccountId", transfer.getSourceAccountId().toString(),
                        "targetAccountId", transfer.getTargetAccountId().toString()
                ),
                transfer.getAmount(), transfer.getCurrency(), correlationId
        );
        return new OutboxEventEntity(
                OutboxAggregateType.TRANSFER, transfer.getId(),
                OutboxEventType.TRANSFER_COMPLETED, payload, transfer.getCompletedAt()
        );
    }

    private static Map<String, Object> createPayload(MoneyOperation operation) {
        return createPayload(
                Map.of(
                        "accountId", operation.accountId().toString(),
                        "operationId", operation.operationId().toString()
                ),
                operation.money().getAmount(), operation.money().getCurrency(), operation.correlationId()
        );
    }

    private static Map<String, Object> createPayload(
            Map<String, String> identifiers, BigDecimal amount, Currency currency, String correlationId
    ) {
        Map<String, Object> payload = new HashMap<>(identifiers);
        payload.put("amount", amount.setScale(2).toPlainString());
        payload.put("currency", currency.name());
        payload.put("correlationId", requireNonNull(correlationId));
        return Map.copyOf(payload);
    }
}
