package com.example.wallet.accounts.exceptions;

import java.util.Objects;
import java.util.UUID;

public class AccountNotFoundException extends RuntimeException {
    public AccountNotFoundException(UUID accountId) {
        super("Счет не найден: " + Objects.requireNonNull(accountId, "accountId must not be null"));
    }
}
