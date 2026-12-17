package com.example.wallet.accounts;

import com.example.wallet.accounts.entity.AccountEntity;
import com.example.wallet.accounts.exceptions.AccountNotFoundException;
import com.example.wallet.ledger.JpaLedgerRepository;
import com.example.wallet.ledger.OperationType;
import com.example.wallet.ledger.entity.LedgerEntryEntity;
import com.example.wallet.outbox.JpaOutboxEventRepository;
import com.example.wallet.outbox.MoneyOperation;
import com.example.wallet.outbox.OutboxEventEntityFactory;
import com.example.wallet.outbox.entity.OutboxEventEntity;
import com.example.wallet.shared.money.Money;
import jakarta.transaction.Transactional;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.Instant;
import java.util.UUID;

@Service
public class WithdrawalAttempt {
    private final JpaAccountRepository jpaAccountRepository;
    private final JpaLedgerRepository jpaLedgerRepository;
    private final JpaOutboxEventRepository jpaOutboxEventRepository;
    private final Clock clock;

    WithdrawalAttempt(Clock clock, JpaAccountRepository jpaAccountRepository,
                      JpaLedgerRepository jpaLedgerRepository, JpaOutboxEventRepository jpaOutboxEventRepository) {
        this.jpaAccountRepository = jpaAccountRepository;
        this.jpaLedgerRepository = jpaLedgerRepository;
        this.jpaOutboxEventRepository = jpaOutboxEventRepository;
        this.clock = clock;
    }

    @Transactional
    public AccountEntity withdrawOnce(UUID accountInitialId, UUID clientId, Money money, String correlationId) {
        AccountId accountId = new AccountId(accountInitialId);
        AccountEntity accountEntity = jpaAccountRepository.findByIdAndClientId(accountId.getValue(), clientId).orElseThrow(() -> new AccountNotFoundException(accountId.getValue()));
        Instant operationTime = clock.instant();
        accountEntity.withdraw(money, operationTime);

        UUID operationId = UUID.randomUUID();

        LedgerEntryEntity ledgerEntryEntity = new LedgerEntryEntity(accountId.getValue(), operationId,
                OperationType.WITHDRAWAL, money.getAmount().negate(), accountEntity.getBalance(), operationTime);
        jpaLedgerRepository.save(ledgerEntryEntity);

        OutboxEventEntity outboxEvent = OutboxEventEntityFactory.moneyWithdrew(
                new MoneyOperation(accountId.getValue(), operationId, money, correlationId, operationTime));
        jpaOutboxEventRepository.save(outboxEvent);

        return accountEntity;
    }
}
