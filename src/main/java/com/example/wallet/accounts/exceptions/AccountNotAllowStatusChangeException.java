package com.example.wallet.accounts.exceptions;

import java.util.Objects;
import java.util.UUID;

public class AccountNotAllowStatusChangeException extends RuntimeException {
    public AccountNotAllowStatusChangeException(UUID accountId) {
        super("Изменение статуса закрытого счёта запрещено: "
                + Objects.requireNonNull(accountId, "accountId must not be null"));
    }
}
