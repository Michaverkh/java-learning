package com.example.wallet.transfers;

import com.example.wallet.accounts.AccountId;
import com.example.wallet.accounts.AccountService;
import com.example.wallet.clients.ClientStatus;
import com.example.wallet.clients.JpaClientRepository;
import com.example.wallet.clients.entity.ClientEntity;
import com.example.wallet.shared.money.Currency;
import com.example.wallet.shared.money.Money;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

// Testcontainers запускает отдельную PostgreSQL, а Flyway применяет миграции приложения.
@SpringBootTest(properties = "spring.datasource.url=jdbc:tc:postgresql:18:///wallet")
@ActiveProfiles("test")
class TransferServiceIT {
    @Autowired private JpaClientRepository clients;
    @Autowired private AccountService accounts;
    @Autowired private TransferService transfers;
    @Autowired private JdbcTemplate jdbc;

    private UUID accountA;
    private UUID accountB;

    @BeforeEach
    void setUp() {
        // Без общей тестовой транзакции оба потока увидят уже зафиксированные пополнения.
        accountA = fundedAccount();
        accountB = fundedAccount();
    }

    private UUID fundedAccount() {
        Instant now = Instant.now();
        var client = clients.save(new ClientEntity(UUID.randomUUID().toString(), "Тест",
                ClientStatus.ACTIVE, now, now));
        UUID id = accounts.createAccount(client.getId()).getId();
        accounts.deposit(id, client.getId(), Money.rubles("100.00"), UUID.randomUUID().toString());
        return id;
    }

    @Test
    void transferCommitsBalancesHistoryAndEvent() {
        String correlationId = UUID.randomUUID().toString();
        UUID id = transfer(accountA, accountB, "30.00", correlationId);

        // После возврата из сервиса заново читаем перевод и проверяем данные в базе.
        assertTransfer(id, accountA, accountB, "30.00", correlationId);
        assertState("70.00", "130.00", 1);
    }

    @Test
    void rejectedOutboxInsertRollsBackTransfer() {
        // Ограничение отклоняет только событие этой попытки. Проверяем причину сбоя,
        // чтобы другая ошибка при создании перевода не дала ложный успех.
        String correlationId = UUID.randomUUID().toString();
        jdbc.execute("""
                alter table outbox_event add constraint reject_test_transfer
                check (payload ->> 'correlationId' <> '%s')
                """.formatted(correlationId));
        try {
            assertThatThrownBy(() -> transfer(accountA, accountB, "30.00", correlationId))
                    .isInstanceOf(DataIntegrityViolationException.class)
                    .hasStackTraceContaining("reject_test_transfer");
        } finally {
            jdbc.execute("alter table outbox_event drop constraint reject_test_transfer");
        }

        // После отката остаются только два исходных пополнения и их события.
        assertState("100.00", "100.00", 0);
    }

    @Test
    void oppositeTransfersBothCommit() throws Exception {
        String forward = UUID.randomUUID().toString();
        String reverse = UUID.randomUUID().toString();
        var start = new CyclicBarrier(2);
        var workers = Executors.newFixedThreadPool(2);
        UUID forwardId;
        UUID reverseId;
        try {
            // Синхронизируем потоки до первой блокировки. Каждый вызов через Spring
            // открывает собственную транзакцию и может ждать освобождения кошелька.
            var first = workers.submit(() -> {
                start.await(5, TimeUnit.SECONDS);
                return transfer(accountA, accountB, "30.00", forward);
            });
            var second = workers.submit(() -> {
                start.await(5, TimeUnit.SECONDS);
                return transfer(accountB, accountA, "20.00", reverse);
            });
            forwardId = first.get(15, TimeUnit.SECONDS);
            reverseId = second.get(15, TimeUnit.SECONDS);
        } finally {
            workers.shutdownNow();
        }

        // Порядок завершения свободный. У каждого перевода свои две записи и событие.
        assertTransfer(forwardId, accountA, accountB, "30.00", forward);
        assertTransfer(reverseId, accountB, accountA, "20.00", reverse);
        assertState("90.00", "110.00", 2);
    }

    private UUID transfer(UUID source, UUID target, String amount, String correlationId) {
        var command = new TransferCommand(new AccountId(source), new AccountId(target),
                new BigDecimal(amount), Currency.RUB, null);
        return transfers.createTransfer(command, correlationId).getId();
    }

    private void assertTransfer(UUID id, UUID source, UUID target, String amount, String correlationId) {
        var saved = transfers.getTransferById(id);
        assertThat(saved.getStatus()).isEqualTo(TransferStatus.COMPLETED);
        assertThat(saved.getSourceAccountId()).isEqualTo(source);
        assertThat(saved.getTargetAccountId()).isEqualTo(target);
        assertThat(saved.getAmount()).isEqualByComparingTo(amount);

        record Entry(UUID account, String type, BigDecimal amount) {}
        var entries = jdbc.query("select account_id, operation_type, amount from ledger_entry where operation_id = ?",
                (rs, row) -> new Entry(rs.getObject("account_id", UUID.class),
                        rs.getString("operation_type"), rs.getBigDecimal("amount")), id);
        assertThat(entries).containsExactlyInAnyOrder(
                new Entry(source, "TRANSFER_OUT", new BigDecimal(amount).negate()),
                new Entry(target, "TRANSFER_IN", new BigDecimal(amount)));

        assertThat(jdbc.queryForList("""
                select payload ->> 'correlationId' from outbox_event
                where aggregate_id = ? and aggregate_type = 'TRANSFER' and event_type = 'TransferCompleted'
                  and payload ->> 'transferId' = ?
                """, String.class, id, id.toString())).containsExactly(correlationId);
    }

    private void assertState(String balanceA, String balanceB, int transferCount) {
        assertAccount(accountA, balanceA, transferCount);
        assertAccount(accountB, balanceB, transferCount);
        assertThat(jdbc.queryForObject("""
                select count(*) from transfer where source_account_id in (?, ?) or target_account_id in (?, ?)
                """, Integer.class, accountA, accountB, accountA, accountB)).isEqualTo(transferCount);
        assertThat(jdbc.queryForObject("""
                select count(*) from outbox_event
                where aggregate_id in (?, ?) or payload ->> 'sourceAccountId' in (?, ?)
                """, Integer.class, accountA, accountB, accountA.toString(), accountB.toString()))
                .isEqualTo(2 + transferCount);
    }

    private void assertAccount(UUID id, String expectedBalance, int transferCount) {
        // Сверяем баланс с суммой всей истории кошелька, включая начальное пополнение.
        assertThat(jdbc.queryForObject("select balance from account where id = ?", BigDecimal.class, id))
                .isEqualByComparingTo(expectedBalance);
        assertThat(jdbc.queryForObject("select sum(amount) from ledger_entry where account_id = ?", BigDecimal.class, id))
                .isEqualByComparingTo(expectedBalance);
        assertThat(jdbc.queryForObject("select count(*) from ledger_entry where account_id = ?", Integer.class, id))
                .isEqualTo(1 + transferCount);
    }
}
