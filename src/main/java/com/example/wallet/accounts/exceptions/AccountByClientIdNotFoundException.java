package com.example.wallet.accounts.exceptions;

import java.util.Objects;
import java.util.UUID;

public class AccountByClientIdNotFoundException extends RuntimeException {
    public AccountByClientIdNotFoundException(UUID clientId) {
        super("Счет не найден: " + Objects.requireNonNull(clientId, "clientId must not be null"));
    }
}
