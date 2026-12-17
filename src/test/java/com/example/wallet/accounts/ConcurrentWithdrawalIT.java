package com.example.wallet.accounts;

import com.example.wallet.accounts.entity.AccountEntity;
import com.example.wallet.accounts.exceptions.InsufficientFundsException;
import com.example.wallet.shared.money.Money;
import org.hibernate.Interceptor;
import org.hibernate.type.Type;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.hibernate.autoconfigure.HibernatePropertiesCustomizer;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

// Драйвер Testcontainers запускает отдельную PostgreSQL. Flyway создаёт в ней схему приложения.
@SpringBootTest(properties = "spring.datasource.url=jdbc:tc:postgresql:18:///wallet")
@ActiveProfiles("test")
class ConcurrentWithdrawalIT {
    @Autowired AccountService service;
    @Autowired JdbcTemplate jdbc;
    @Autowired FirstAccountReads reads;

    @Test
    void onlyOneWithdrawalSucceedsWhenBothReadTheSameVersion() throws Exception {
        UUID client = UUID.randomUUID();
        UUID account = UUID.randomUUID();

        // У теста нет общей транзакции. К началу списаний клиент, кошелёк и пополнение уже зафиксированы.
        jdbc.update("""
                insert into client (id, external_id, name, status, created_at, updated_at)
                values (?, ?, 'Тест', 'ACTIVE', now(), now())
                """, client, client.toString());
        jdbc.update("""
                insert into account (id, client_id, currency, status, created_at, updated_at)
                values (?, ?, 'RUB', 'ACTIVE', now(), now())
                """, account, client);
        service.deposit(account, client, Money.rubles("100.00"), UUID.randomUUID().toString());

        // Оба потока входят через компонент Spring. Каждый получает свою транзакцию и соединение.
        // Включаем ожидание после пополнения, чтобы встретились именно две попытки списания.
        reads.account = account;
        var workers = Executors.newFixedThreadPool(2);
        List<String> outcomes;
        try {
            var first = workers.submit(() -> withdraw(account, client));
            var second = workers.submit(() -> withdraw(account, client));
            outcomes = List.of(first.get(20, TimeUnit.SECONDS), second.get(20, TimeUnit.SECONDS));
        } finally {
            workers.shutdownNow();
        }

        // Читаем зафиксированное состояние отдельными запросами. Один баланс 20.00 сам по себе
        // ещё не доказывает, что вторая попытка не оставила лишнюю запись в истории или событие.
        assertThat(jdbc.queryForObject("select balance from account where id = ?", BigDecimal.class, account))
                .isEqualByComparingTo("20.00");
        assertThat(jdbc.queryForList("""
                select operation_type || ' ' || amount from ledger_entry where account_id = ?
                """, String.class, account)).containsExactlyInAnyOrder("DEPOSIT 100.00", "WITHDRAWAL -80.00");
        assertThat(jdbc.queryForList("select event_type from outbox_event where aggregate_id = ?", String.class, account))
                .containsExactlyInAnyOrder("MoneyDeposited", "MoneyWithdrawn");

        // При повторе проигравшая операция прочитает 20.00 в новой транзакции и получит отказ.
        // Пока сервис отдаёт конфликт версии вызывающему коду, тест должен падать.
        assertThat(outcomes).containsExactlyInAnyOrder("SUCCESS", "INSUFFICIENT_FUNDS");
        assertThat(reads.arrivals.get()).as("Два первых чтения и чтение при повторе").isEqualTo(3);
    }

    private String withdraw(UUID account, UUID client) {
        try {
            service.withdraw(account, client, Money.rubles("80.00"), UUID.randomUUID().toString());
            return "SUCCESS";
        } catch (InsufficientFundsException expected) {
            return "INSUFFICIENT_FUNDS";
        } catch (OptimisticLockingFailureException conflict) {
            return "VERSION_CONFLICT";
        }
    }

    @TestConfiguration
    static class ReadSynchronization {
        @Bean
        FirstAccountReads firstAccountReads() {
            return new FirstAccountReads();
        }

        @Bean
        HibernatePropertiesCustomizer registerInterceptor(FirstAccountReads reads) {
            return properties -> properties.put("hibernate.session_factory.interceptor", reads);
        }
    }

    static class FirstAccountReads implements Interceptor {
        private volatile UUID account;
        private final AtomicInteger arrivals = new AtomicInteger();
        private final CountDownLatch bothRead = new CountDownLatch(2);

        @Override
        public boolean onLoad(Object entity, Object id, Object[] state, String[] names, Type[] types) {
            // Hibernate уже получил строку из PostgreSQL. Оба потока должны дойти сюда до изменения баланса.
            // Третье чтение принадлежит повторной попытке и проходит свободно.
            if (entity instanceof AccountEntity && id.equals(account) && arrivals.incrementAndGet() <= 2) {
                bothRead.countDown();
                try {
                    if (!bothRead.await(10, TimeUnit.SECONDS)) {
                        throw new AssertionError("Второй поток не дошёл до чтения кошелька");
                    }
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                    throw new AssertionError("Ожидание второго чтения прервано", interrupted);
                }
            }
            return false; // Перехватчик оставляет загруженные поля без изменений.
        }
    }
}
