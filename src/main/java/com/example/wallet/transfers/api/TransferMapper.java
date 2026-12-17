package com.example.wallet.transfers.api;

import com.example.wallet.transfers.entity.TransferEntity;

import java.math.RoundingMode;
import java.util.Objects;

public final class TransferMapper {
    private TransferMapper() {
    }

    public static TransferResponse toResponse(TransferEntity transfer) {
        Objects.requireNonNull(transfer, "transfer must not be null");

        return new TransferResponse(
                transfer.getId(),
                transfer.getSourceAccountId(),
                transfer.getTargetAccountId(),
                transfer.getAmount().setScale(2, RoundingMode.UNNECESSARY).toPlainString(),
                transfer.getCurrency().name(),
                transfer.getStatus().name(),
                transfer.getCreatedAt(),
                transfer.getCompletedAt()
        );
    }
}
