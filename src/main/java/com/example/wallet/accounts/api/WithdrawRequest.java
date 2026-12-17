package com.example.wallet.accounts.api;

import com.example.wallet.shared.money.Currency;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotNull;

import java.math.BigDecimal;

public record WithdrawRequest(
        @NotNull(message = "Укажите сумму списания")
        @DecimalMin(value = "0.00", inclusive = false, message = "Сумма списания должна быть больше нуля")
        @Digits(integer = 17, fraction = 2,
                message = "Сумма списания должна содержать не более 17 цифр до запятой и 2 после запятой")
        BigDecimal amount,
        @NotNull(message = "Укажите валюту списания") Currency currency
) {
}
