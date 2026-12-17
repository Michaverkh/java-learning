package com.example.wallet.accounts.api;

import com.example.wallet.accounts.entity.AccountEntity;

import java.math.RoundingMode;
import java.util.List;
import java.util.Objects;

public final class AccountMapper {
    private AccountMapper() {
    }

    public static AccountResponse entityToResponse(AccountEntity accountEntity) {
        Objects.requireNonNull(accountEntity, "account must not be null");

        return new AccountResponse(
                accountEntity.getId(),
                accountEntity.getClientId(),
                accountEntity.getCurrency().name(),
                accountEntity.getBalance().setScale(2, RoundingMode.UNNECESSARY).toPlainString(),
                accountEntity.getStatus().name(),
                accountEntity.getCreatedAt()
        );
    }

    public static List<AccountResponse> toListResponse(List<AccountEntity> accounts) {
        List<AccountResponse> result = accounts.stream().map(AccountMapper::entityToResponse).toList();

        return List.copyOf(result);
    }
}
