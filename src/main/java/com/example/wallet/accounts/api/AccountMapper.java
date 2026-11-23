package com.example.wallet.accounts.api;

import com.example.wallet.accounts.Account;
import com.example.wallet.accounts.entity.AccountEntity;
import com.example.wallet.shared.money.Money;

import java.math.RoundingMode;
import java.util.List;
import java.util.Objects;

public final class AccountMapper {
    private AccountMapper() {
    }

    public static AccountResponse toResponse(Account account) {
        Objects.requireNonNull(account, "account must not be null");
        Money balance = account.getBalance();

        return new AccountResponse(
                account.id().getValue(),
                account.clientId().value(),
                balance.getCurrency().name(),
                balance.getAmount().setScale(2, RoundingMode.UNNECESSARY).toPlainString(),
                account.status().name(),
                account.createdAt()
        );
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

    public static List<AccountResponse> toListResponse(List<Account> accounts) {
        List<AccountResponse> result = accounts.stream().map(AccountMapper::toResponse).toList();

        return List.copyOf(result);
    }
}
