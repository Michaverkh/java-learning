package com.example.wallet.accounts;

import com.example.wallet.accounts.entity.AccountEntity;
import com.example.wallet.accounts.exceptions.AccountNotFoundException;
import com.example.wallet.clients.ClientId;
import com.example.wallet.clients.ClientNotFoundException;
import com.example.wallet.clients.ClientRepository;
import com.example.wallet.ledger.JpaLedgerRepository;
import com.example.wallet.ledger.LedgerEntriesQuery;
import com.example.wallet.ledger.OperationItem;
import com.example.wallet.ledger.OperationType;
import com.example.wallet.ledger.entity.LedgerEntryEntity;
import com.example.wallet.outbox.JpaOutboxEventRepository;
import com.example.wallet.outbox.OutboxEventEntityFactory;
import com.example.wallet.outbox.entity.OutboxEventEntity;
import com.example.wallet.shared.money.Currency;
import com.example.wallet.shared.money.Money;
import jakarta.transaction.Transactional;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

@Service
public class AccountService {
    // InMemory реализация. Удалить после перевода всего сервиса на db
    private final AccountRepository accountRepository;
    private final JpaAccountRepository jpaAccountRepository;
    // InMemory реализация. Удалить после перевода всего сервиса на db
    private final ClientRepository clientrepository;
    private final JpaLedgerRepository jpaLedgerRepository;
    private final JpaOutboxEventRepository jpaOutboxEventRepository;
    private final Clock clock;

    public AccountService(AccountRepository accountRepository, ClientRepository clientrepository,
                          Clock clock, JpaAccountRepository jpaAccountRepository,
                          JpaLedgerRepository jpaLedgerRepository, JpaOutboxEventRepository jpaOutboxEventRepository) {
        this.accountRepository = accountRepository;
        this.clientrepository = clientrepository;
        this.jpaAccountRepository = jpaAccountRepository;
        this.jpaLedgerRepository = jpaLedgerRepository;
        this.jpaOutboxEventRepository = jpaOutboxEventRepository;
        this.clock = clock;
    }

    public Account createAccount(UUID clientInitialId) {
        ClientId clientId = new ClientId(clientInitialId);
        checkClientExistence(clientId);

        Money money = new Money(Currency.RUB, BigDecimal.ZERO);
        Account account = new Account(
                new AccountId(UUID.randomUUID()),
                clientId,
                money,
                clock.instant()
        );
        accountRepository.save(account);

        return account;
    }

    public AccountEntity getAccountByIdAndClientId(UUID accountInitialId, UUID clientId) {
        AccountId accountId = new AccountId(accountInitialId);
        return jpaAccountRepository.findByIdAndClientId(accountId.getValue(), clientId).orElseThrow(() -> new AccountNotFoundException(accountId.getValue()));
    }

    @Transactional
    public AccountEntity deposit(UUID accountInitialId, UUID clientId, Money money, String correlationId) {
        AccountId accountId = new AccountId(accountInitialId);
        AccountEntity accountEntity = jpaAccountRepository.findByIdAndClientId(accountId.getValue(), clientId).orElseThrow(() -> new AccountNotFoundException(accountId.getValue()));
        Instant operationTime = clock.instant();
        accountEntity.deposit(money, operationTime);

        UUID operationId = UUID.randomUUID();

        LedgerEntryEntity ledgerEntryEntity = new LedgerEntryEntity(accountId.getValue(), operationId,
                OperationType.DEPOSIT, money.getAmount(), accountEntity.getBalance(), operationTime);
        jpaLedgerRepository.save(ledgerEntryEntity);

        OutboxEventEntity outboxEvent = OutboxEventEntityFactory.moneyDeposited(
                accountId.getValue(), operationId, money, correlationId, operationTime);
        jpaOutboxEventRepository.save(outboxEvent);

        return accountEntity;
    }

    public List<Account> getAccountsByClientId(UUID clientInitialId) {
        ClientId clientId = new ClientId(clientInitialId);
        checkClientExistence(clientId);

        return accountRepository.findAllByClientId(clientId);
    }

    public Account block(UUID accountInitialId) {
        AccountId accountId = new AccountId(accountInitialId);
        Account account =
                accountRepository.findById(accountId).orElseThrow(() -> new AccountNotFoundException(accountId.getValue()));

        account.block();
        accountRepository.save(account);
        return account;
    }

    public Account unblock(UUID accountInitialId) {
        AccountId accountId = new AccountId(accountInitialId);
        Account account = accountRepository.findById(accountId).orElseThrow(() -> new AccountNotFoundException(accountId.getValue()));

        account.unblock();
        accountRepository.save(account);
        return account;
    }

    public Account close(UUID accountInitialId) {
        AccountId accountId = new AccountId(accountInitialId);
        Account account = accountRepository.findById(accountId).orElseThrow(() -> new AccountNotFoundException(accountId.getValue()));

        account.close();
        accountRepository.save(account);
        return account;
    }

    public Page<OperationItem> getHistory(UUID accountId, LedgerEntriesQuery ledgerEntriesQuery) {
        jpaAccountRepository.findById(accountId).orElseThrow(() -> new AccountNotFoundException(accountId));

        var pageRequest = PageRequest.of(ledgerEntriesQuery.page(), ledgerEntriesQuery.size());

        return jpaLedgerRepository.findAllWithFilters(accountId, ledgerEntriesQuery.dateFrom(), ledgerEntriesQuery.dateTo(), ledgerEntriesQuery.operationType(), pageRequest);
    }

    private void checkClientExistence(ClientId clientId) {
        clientrepository.findById(clientId).orElseThrow(() -> new ClientNotFoundException(clientId));
    }
}
