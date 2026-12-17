package com.example.wallet.accounts.entity;

import com.example.wallet.accounts.AccountStatus;
import com.example.wallet.accounts.exceptions.AccountNotActiveException;
import com.example.wallet.accounts.exceptions.AccountNotAllowCloseException;
import com.example.wallet.accounts.exceptions.AccountNotAllowStatusChangeException;
import com.example.wallet.accounts.exceptions.InsufficientFundsException;
import com.example.wallet.shared.exeptions.CurrencyMismatchException;
import com.example.wallet.shared.money.Currency;
import com.example.wallet.shared.money.Money;
import jakarta.persistence.*;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

import static java.util.Objects.requireNonNull;

@Entity
@Table(name = "account")
public class AccountEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(name = "client_id", nullable = false)
    private UUID clientId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 3)
    private Currency currency;

    @Column(nullable = false, precision = 19, scale = 2)
    private BigDecimal balance;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private AccountStatus status;

    @Version
    @Column(nullable = false)
    private long version;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected AccountEntity() {
        // Для Hibernate.
    }

    public AccountEntity(UUID clientId, Currency currency, Instant createdAt) {
        this.clientId = requireNonNull(clientId);
        this.currency = requireNonNull(currency);
        this.balance = BigDecimal.ZERO.setScale(2);
        this.status = AccountStatus.ACTIVE;
        this.createdAt = requireNonNull(createdAt);
        this.updatedAt = createdAt;
    }

    public UUID getId() {
        return id;
    }

    public UUID getClientId() {
        return clientId;
    }

    public Currency getCurrency() {
        return currency;
    }

    public BigDecimal getBalance() {
        return balance;
    }

    public AccountStatus getStatus() {
        return status;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public void deposit(Money money, Instant operationTime) {
        requireActive();
        requireSameCurrency(money);
        requirePositive(money);

        balance = balance.add(money.getAmount());
        updatedAt = operationTime;
    }

    public void withdraw(Money money, Instant operationTime) {
        requireActive();
        requireSameCurrency(money);
        requirePositive(money);

        if (balance.compareTo(money.getAmount()) < 0) {
            throw new InsufficientFundsException();
        }

        balance = balance.subtract(money.getAmount());
        updatedAt = operationTime;
    }

    public boolean isActive() {
        return status == AccountStatus.ACTIVE;
    }

    public void block(Instant operationTime) {
        requireNotClosed();
        status = AccountStatus.BLOCKED;
        updatedAt = operationTime;
    }

    public void unblock(Instant operationTime) {
        requireNotClosed();
        status = AccountStatus.ACTIVE;
        updatedAt = operationTime;
    }

    public void close(Instant operationTime) {
        if (balance.signum() != 0) {
            throw new AccountNotAllowCloseException(id);
        }
        status = AccountStatus.CLOSED;
        updatedAt = operationTime;
    }

    private void requireActive() {
        if (!isActive()) {
            throw new AccountNotActiveException();
        }
    }

    private void requireNotClosed() {
        if (status == AccountStatus.CLOSED) {
            throw new AccountNotAllowStatusChangeException(id);
        }
    }

    private void requireSameCurrency(Money money) {
        Objects.requireNonNull(money, "money must not be null");

        if (currency != money.getCurrency()) {
            throw new CurrencyMismatchException();
        }
    }

    private void requirePositive(Money money) {
        if (money.getAmount().signum() <= 0) {
            throw new IllegalArgumentException(
                    "amount must be positive"
            );
        }
    }
}
