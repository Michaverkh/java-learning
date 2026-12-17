package com.example.wallet.transfers;

import com.example.wallet.accounts.JpaAccountRepository;
import com.example.wallet.accounts.entity.AccountEntity;
import com.example.wallet.accounts.exceptions.AccountNotActiveException;
import com.example.wallet.accounts.exceptions.AccountNotFoundException;
import com.example.wallet.accounts.exceptions.InsufficientFundsException;
import com.example.wallet.ledger.JpaLedgerRepository;
import com.example.wallet.ledger.LedgerEntryFactory;
import com.example.wallet.ledger.OperationType;
import com.example.wallet.ledger.entity.LedgerEntryEntity;
import com.example.wallet.outbox.JpaOutboxEventRepository;
import com.example.wallet.outbox.OutboxEventEntityFactory;
import com.example.wallet.outbox.entity.OutboxEventEntity;
import com.example.wallet.shared.exeptions.CurrencyMismatchException;
import com.example.wallet.shared.money.Currency;
import com.example.wallet.shared.money.Money;
import com.example.wallet.transfers.entity.TransferEntity;
import com.example.wallet.transfers.exceptions.InvalidTransferException;
import com.example.wallet.transfers.exceptions.SameAccountTransferException;
import com.example.wallet.transfers.exceptions.TransferNotFoundException;
import jakarta.transaction.Transactional;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

@Service
public class TransferService {
    private final LedgerEntryFactory ledgerFactory;
    private final JpaTransferRepository transferRepository;
    private final JpaAccountRepository accountRepository;
    private final JpaLedgerRepository ledgerRepository;
    private final JpaOutboxEventRepository jpaOutboxEventRepository;
    private final Clock clock;

    private final TransferLimitPolicy transferLimitPolicy;

    public TransferService(Clock clock,
                           LedgerEntryFactory ledgerFactory,
                           JpaTransferRepository transferRepository,
                           JpaAccountRepository accountRepository,
                           JpaLedgerRepository ledgerRepository,
                           JpaOutboxEventRepository jpaOutboxEventRepository,
                           TransferLimitPolicy transferLimitPolicy
    ) {
        this.ledgerFactory = ledgerFactory;

        this.transferRepository = transferRepository;
        this.accountRepository = accountRepository;
        this.ledgerRepository = ledgerRepository;
        this.jpaOutboxEventRepository = jpaOutboxEventRepository;

        this.transferLimitPolicy = transferLimitPolicy;
        this.clock = clock;
    }

    public TransferEntity getTransferById(UUID transferId) {
        return transferRepository.findById(transferId).orElseThrow(TransferNotFoundException::new);
    }

    @Transactional
    public TransferEntity createTransfer(TransferCommand transferCommand, String correlationId) {
        if (transferCommand == null) {
            throw new InvalidTransferException("Параметры перевода обязательны");
        }
        if (transferCommand.sourceAccountId() == null || transferCommand.targetAccountId() == null) {
            throw new InvalidTransferException("Идентификаторы обоих счетов обязательны");
        }
        if (transferCommand.currency() == null) {
            throw new InvalidTransferException("Валюта перевода обязательна");
        }
        BigDecimal amount = transferCommand.amount();
        if (amount == null) {
            throw new InvalidTransferException("Сумма перевода обязательна");
        }

        if (amount.signum() <= 0) {
            throw new InvalidTransferException("Сумма перевода должна быть положительной");
        }

        if (amount.scale() > 2) {
            throw new InvalidTransferException(
                    "Сумма перевода должна содержать не более двух дробных знаков"
            );
        }

        transferLimitPolicy.check(amount);

        if (Objects.equals(
                transferCommand.sourceAccountId(),
                transferCommand.targetAccountId()
        )) {
            throw new SameAccountTransferException();
        }

        LockedAccounts accounts = lockAccounts(transferCommand.sourceAccountId().getValue(),
                transferCommand.targetAccountId().getValue());
        AccountEntity sourceAccount = accounts.source();
        AccountEntity targetAccount = accounts.target();

        if (!sourceAccount.isActive() || !targetAccount.isActive()) {
            throw new AccountNotActiveException();
        }

        if (sourceAccount.getCurrency() != Currency.RUB
                || targetAccount.getCurrency() != Currency.RUB
                || transferCommand.currency() != Currency.RUB) {
            throw new CurrencyMismatchException();
        }

        BigDecimal sourceBalanceAfter = sourceAccount.getBalance().subtract(amount);

        if (sourceBalanceAfter.signum() < 0) {
            throw new InsufficientFundsException();
        }

        BigDecimal targetBalanceAfter = targetAccount.getBalance().add(amount);
        Instant operationTime = clock.instant();

        TransferEntity savedTransfer =
                transferRepository.save(new TransferEntity(transferCommand.sourceAccountId().getValue(),
                        transferCommand.targetAccountId().getValue(), transferCommand.currency(), transferCommand.amount(),
                        TransferStatus.COMPLETED, operationTime, operationTime, transferCommand.description()
                ));

        Money transferAmount = new Money(transferCommand.currency(), amount);

        LedgerEntryEntity outgoingEntry = ledgerFactory.create(
                sourceAccount.getId(), savedTransfer.getId(), OperationType.TRANSFER_OUT,
                amount.negate(), sourceBalanceAfter
        );
        LedgerEntryEntity incomingEntry = ledgerFactory.create(
                targetAccount.getId(), savedTransfer.getId(), OperationType.TRANSFER_IN,
                amount, targetBalanceAfter
        );

        sourceAccount.withdraw(transferAmount, operationTime);
        targetAccount.deposit(transferAmount, operationTime);

        OutboxEventEntity outboxEvent = OutboxEventEntityFactory.transferCompleted(savedTransfer, correlationId);

        jpaOutboxEventRepository.save(outboxEvent);
        ledgerRepository.save(outgoingEntry);
        ledgerRepository.save(incomingEntry);

        return savedTransfer;
    }

    // Защита от блокировки встречных транзакций А → Б, и Б → А
    private LockedAccounts lockAccounts(UUID sourceId, UUID targetId) {
        boolean sourceFirst = sourceId.compareTo(targetId) < 0;
        UUID firstId = sourceFirst ? sourceId : targetId;
        UUID secondId = sourceFirst ? targetId : sourceId;

        AccountEntity first = accountRepository.findForUpdateById(firstId)
                .orElseThrow(() -> new AccountNotFoundException(firstId));
        AccountEntity second = accountRepository.findForUpdateById(secondId)
                .orElseThrow(() -> new AccountNotFoundException(secondId));

        return sourceFirst ? new LockedAccounts(first, second) : new LockedAccounts(second, first);
    }

    private record LockedAccounts(AccountEntity source, AccountEntity target) {
    }
}
