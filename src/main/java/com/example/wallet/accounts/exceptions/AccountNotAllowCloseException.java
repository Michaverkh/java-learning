package com.example.wallet.accounts.exceptions;

import java.util.Objects;
import java.util.UUID;

public class AccountNotAllowCloseException extends RuntimeException {
    public AccountNotAllowCloseException(UUID accountId) {
        super("Нельзя закрыть аккаунт с не нулевым балансом: " + Objects.requireNonNull(accountId, "accountId must not be null"));
    }
}
