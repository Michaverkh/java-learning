package com.example.wallet.accounts.api;

import com.example.wallet.ledger.OperationItem;

import java.math.RoundingMode;
import java.util.Objects;

public final class OperationItemResponseMapper {
    private OperationItemResponseMapper() {
    }

    public static OperationItemResponse toResponse(OperationItem operationItem) {
        Objects.requireNonNull(operationItem, "entry must not be null");

        return new OperationItemResponse(
                operationItem.id(),
                operationItem.operationId(),
                operationItem.operationType().name(),
                operationItem.amount().setScale(2, RoundingMode.UNNECESSARY).toPlainString(),
                operationItem.balanceAfter().setScale(2, RoundingMode.UNNECESSARY).toPlainString(),
                operationItem.createdAt()
        );
    }
}
