package com.example.wallet.shared.exeptions;

public class CurrencyMismatchException extends RuntimeException {
    public CurrencyMismatchException() {
        super("Валюта перевода и обоих счетов должна быть RUB");
    }
}
