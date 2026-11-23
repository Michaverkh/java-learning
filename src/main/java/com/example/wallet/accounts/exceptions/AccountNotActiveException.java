package com.example.wallet.accounts.exceptions;

public class AccountNotActiveException extends RuntimeException {
    public AccountNotActiveException() {
        super("Счет или оба счёта должны быть активны");
    }
}
