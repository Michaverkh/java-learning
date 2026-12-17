package com.example.wallet.accounts;

import com.example.wallet.accounts.entity.AccountEntity;
import com.example.wallet.accounts.exceptions.AccountByClientIdNotFoundException;
import com.example.wallet.accounts.exceptions.AccountNotFoundException;
import com.example.wallet.clients.ClientNotFoundException;
import com.example.wallet.clients.JpaClientRepository;
import com.example.wallet.ledger.JpaLedgerRepository;
import com.example.wallet.ledger.LedgerEntriesQuery;
import com.example.wallet.ledger.OperationItem;
import com.example.wallet.ledger.OperationType;
import com.example.wallet.ledger.entity.LedgerEntryEntity;
import com.example.wallet.outbox.JpaOutboxEventRepository;
import com.example.wallet.outbox.MoneyOperation;
import com.example.wallet.outbox.OutboxEventEntityFactory;
import com.example.wallet.outbox.entity.OutboxEventEntity;
import com.example.wallet.shared.money.Currency;
import com.example.wallet.shared.money.Money;
import com.example.wallet.shared.retry.OptimisticLockRetry;
import jakarta.transaction.Transactional;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

@Service
public class AccountService {
    private final JpaAccountRepository accountRepository;
    private final JpaClientRepository clientRepository;
    private final JpaLedgerRepository jpaLedgerRepository;
    private final JpaOutboxEventRepository jpaOutboxEventRepository;
    private final Clock clock;
    private final WithdrawalAttempt withdrawalAttempt;

    public AccountService(JpaClientRepository clientRepository,
                          Clock clock, JpaAccountRepository accountRepository,
                          JpaLedgerRepository jpaLedgerRepository, JpaOutboxEventRepository jpaOutboxEventRepository, WithdrawalAttempt withdrawalAttempt) {
        this.accountRepository = accountRepository;
        this.clientRepository = clientRepository;
        this.jpaLedgerRepository = jpaLedgerRepository;
        this.jpaOutboxEventRepository = jpaOutboxEventRepository;
        this.clock = clock;
        this.withdrawalAttempt = withdrawalAttempt;
    }

    public AccountEntity createAccount(UUID clientId) {
        checkClientExistence(clientId);

        AccountEntity account = new AccountEntity(
                clientId,
                Currency.RUB,
                clock.instant()
        );
        accountRepository.save(account);

        return account;
    }

    public AccountEntity getAccountByIdAndClientId(UUID accountInitialId, UUID clientId) {
        AccountId accountId = new AccountId(accountInitialId);
        return accountRepository.findByIdAndClientId(accountId.getValue(), clientId).orElseThrow(() -> new AccountNotFoundException(accountId.getValue()));
    }

    @Transactional
    public AccountEntity deposit(UUID accountInitialId, UUID clientId, Money money, String correlationId) {
        AccountId accountId = new AccountId(accountInitialId);
        AccountEntity accountEntity =
                accountRepository.findByIdAndClientId(accountId.getValue(), clientId).orElseThrow(() -> new AccountNotFoundException(accountId.getValue()));
        Instant operationTime = clock.instant();
        accountEntity.deposit(money, operationTime);

        UUID operationId = UUID.randomUUID();

        LedgerEntryEntity ledgerEntryEntity = new LedgerEntryEntity(accountId.getValue(), operationId,
                OperationType.DEPOSIT, money.getAmount(), accountEntity.getBalance(), operationTime);
        jpaLedgerRepository.save(ledgerEntryEntity);

        OutboxEventEntity outboxEvent = OutboxEventEntityFactory.moneyDeposited(
                new MoneyOperation(accountId.getValue(), operationId, money, correlationId, operationTime));
        jpaOutboxEventRepository.save(outboxEvent);

        return accountEntity;
    }

    public AccountEntity withdraw(UUID accountInitialId, UUID clientId, Money money, String correlationId) {
        return OptimisticLockRetry.execute(() ->
                withdrawalAttempt.withdrawOnce(accountInitialId, clientId, money, correlationId));
    }

    public List<AccountEntity> getAccountsByClientId(UUID clientId) {
        checkClientExistence(clientId);
        return accountRepository.findAllByClientId(clientId).orElseThrow(() -> new AccountByClientIdNotFoundException(clientId));
    }

    @Transactional
    public AccountEntity block(UUID accountId) {
        AccountEntity account =
                accountRepository.findById(accountId).orElseThrow(() -> new AccountNotFoundException(accountId));

        account.block(clock.instant());
        return account;
    }

    @Transactional
    public AccountEntity unblock(UUID accountId) {
        AccountEntity account = accountRepository.findById(accountId).orElseThrow(() -> new AccountNotFoundException(accountId));

        account.unblock(clock.instant());
        return account;
    }

    @Transactional
    public AccountEntity close(UUID accountId) {
        AccountEntity account = accountRepository.findById(accountId).orElseThrow(() -> new AccountNotFoundException(accountId));

        account.close(clock.instant());
        accountRepository.save(account);
        return account;
    }

    public Page<OperationItem> getHistory(UUID accountId, LedgerEntriesQuery ledgerEntriesQuery) {
        accountRepository.findById(accountId).orElseThrow(() -> new AccountNotFoundException(accountId));

        var pageRequest = PageRequest.of(ledgerEntriesQuery.page(), ledgerEntriesQuery.size());

        return jpaLedgerRepository.findAllWithFilters(accountId, ledgerEntriesQuery.dateFrom(), ledgerEntriesQuery.dateTo(), ledgerEntriesQuery.operationType(), pageRequest);
    }

    private void checkClientExistence(UUID clientId) {
        clientRepository.findById(clientId).orElseThrow(() -> new ClientNotFoundException(clientId));
    }
}
