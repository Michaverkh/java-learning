package com.example.wallet.accounts.api;

import com.example.wallet.shared.money.Currency;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotNull;

import java.math.BigDecimal;

public record DepositRequest(
        @NotNull(message = "Укажите сумму пополнения")
        @DecimalMin(value = "0.00", inclusive = false, message = "Сумма пополнения должна быть больше нуля")
        @Digits(integer = 17, fraction = 2,
                message = "Сумма пополнения должна содержать не более 17 цифр до запятой и 2 после запятой")
        BigDecimal amount,
        @NotNull(message = "Укажите валюту пополнения") Currency currency
) {
}
