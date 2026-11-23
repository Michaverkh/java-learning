package com.example.wallet.ledger;

import com.example.wallet.accounts.entity.AccountEntity;
import com.example.wallet.ledger.entity.LedgerEntryEntity;
import com.example.wallet.shared.money.Currency;
import com.example.wallet.shared.money.Money;
import jakarta.persistence.EntityManager;
import jakarta.persistence.EntityManagerFactory;
import jakarta.persistence.PersistenceContext;
import org.hibernate.SessionFactory;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabaseBuilder;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabaseType;
import org.springframework.orm.jpa.JpaTransactionManager;
import org.springframework.orm.jpa.LocalContainerEntityManagerFactoryBean;
import org.springframework.orm.jpa.vendor.HibernateJpaVendorAdapter;
import org.springframework.test.context.junit.jupiter.SpringJUnitConfig;
import org.springframework.transaction.annotation.Transactional;

import javax.sql.DataSource;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

@SpringJUnitConfig(LedgerNPlusOneTest.JpaConfig.class)
@Transactional
class LedgerNPlusOneTest {
    @Configuration
    @EnableJpaRepositories(basePackageClasses = JpaLedgerRepository.class)
    static class JpaConfig {
        @Bean
        DataSource dataSource() {
            return new EmbeddedDatabaseBuilder().generateUniqueName(true)
                    .setType(EmbeddedDatabaseType.H2).build();
        }

        @Bean
        LocalContainerEntityManagerFactoryBean entityManagerFactory(DataSource dataSource) {
            var factory = new LocalContainerEntityManagerFactoryBean();
            factory.setDataSource(dataSource);
            factory.setPackagesToScan("com.example.wallet.accounts.entity", "com.example.wallet.ledger.entity");
            factory.setJpaVendorAdapter(new HibernateJpaVendorAdapter());
            // Создание схемы и вывод SQL включены только в изолированной базе теста.
            factory.setJpaPropertyMap(Map.of(
                    "hibernate.hbm2ddl.auto", "create-drop",
                    "hibernate.show_sql", "true",
                    "hibernate.format_sql", "true",
                    "hibernate.generate_statistics", "true",
                    "hibernate.default_batch_fetch_size", "0",
                    "hibernate.cache.use_second_level_cache", "false"
            ));
            return factory;
        }

        @Bean
        JpaTransactionManager transactionManager(EntityManagerFactory factory) {
            return new JpaTransactionManager(factory);
        }
    }

    @PersistenceContext
    private EntityManager entityManager;

    @Autowired
    private JpaLedgerRepository ledgerRepository;

    @ParameterizedTest
    @ValueSource(ints = {2, 5})
    void accessingAccountsExecutesOneAdditionalQueryPerEntry(int pageSize) {
        Instant now = Instant.parse("2026-11-20T09:00:00Z");
        BigDecimal amount = new BigDecimal("1.00");

        // Отдельный счёт для каждой операции. Лишняя запись гарантирует вызов countQuery.
        for (int index = 0; index <= pageSize; index++) {
            UUID accountId = UUID.randomUUID();
            var account = new AccountEntity(accountId, UUID.randomUUID(), Currency.RUB, now);
            account.deposit(new Money(Currency.RUB, amount), now);
            entityManager.persist(account);
            entityManager.persist(new LedgerEntryEntity(
                    accountId, UUID.randomUUID(), OperationType.DEPOSIT, amount, amount, now.plusSeconds(index)
            ));
        }

        // Сначала отправляем INSERT в базу, затем убираем созданные сущности из контекста.
        entityManager.flush();
        entityManager.clear();

        var factory = entityManager.getEntityManagerFactory();
        var statistics = factory.unwrap(SessionFactory.class).getStatistics();
        statistics.clear();

        // Считаем запросы только после подготовки данных.
        var page = ledgerRepository.findAllForNPlusOneTesting(PageRequest.of(0, pageSize));
        assertEquals(pageSize, page.getNumberOfElements());
        assertEquals(pageSize + 1, page.getTotalElements());
        assertEquals(2L, statistics.getPrepareStatementCount(), "SELECT операций и SELECT count");

        for (var entry : page) {
            assertFalse(factory.getPersistenceUnitUtil().isLoaded(entry, "account"));
            assertEquals(0, amount.compareTo(entry.getAccount().getBalance()));
        }

        // Один SELECT операций + N SELECT счетов + отдельный SELECT count.
        assertEquals(2L + pageSize, statistics.getPrepareStatementCount());
    }
}
