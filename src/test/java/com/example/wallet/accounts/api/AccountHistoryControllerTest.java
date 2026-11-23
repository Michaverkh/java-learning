package com.example.wallet.accounts.api;

import com.example.wallet.accounts.AccountService;
import com.example.wallet.accounts.InMemoryAccountRepository;
import com.example.wallet.accounts.JpaAccountRepository;
import com.example.wallet.accounts.entity.AccountEntity;
import com.example.wallet.api.error.ApiExceptionHandler;
import com.example.wallet.api.filter.CorrelationIdFilter;
import com.example.wallet.clients.InMemoryClientRepository;
import com.example.wallet.ledger.JpaLedgerRepository;
import com.example.wallet.ledger.OperationType;
import com.example.wallet.outbox.JpaOutboxEventRepository;
import com.example.wallet.shared.money.Currency;
import jakarta.persistence.EntityManagerFactory;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabaseBuilder;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabaseType;
import org.springframework.orm.jpa.JpaTransactionManager;
import org.springframework.orm.jpa.LocalContainerEntityManagerFactoryBean;
import org.springframework.orm.jpa.vendor.HibernateJpaVendorAdapter;
import org.springframework.test.context.junit.jupiter.SpringJUnitConfig;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.MethodArgumentNotValidException;

import javax.sql.DataSource;
import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Map;
import java.util.UUID;

import static com.example.wallet.accounts.api.JpaRepositoryStub.unused;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringJUnitConfig(AccountHistoryControllerTest.JpaConfig.class)
@Transactional
class AccountHistoryControllerTest {
    @Configuration
    @EnableJpaRepositories(basePackageClasses = {JpaAccountRepository.class, JpaLedgerRepository.class})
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
            // Схема создаётся только в изолированной базе этого теста.
            factory.setJpaPropertyMap(Map.of("hibernate.hbm2ddl.auto", "create-drop"));
            return factory;
        }

        @Bean
        JpaTransactionManager transactionManager(EntityManagerFactory factory) {
            return new JpaTransactionManager(factory);
        }
    }

    private final Instant now = Instant.parse("2026-10-01T00:00:00Z");
    @Autowired
    private JpaAccountRepository accounts;
    @Autowired
    private JpaLedgerRepository ledger;
    @Autowired
    private DataSource dataSource;
    private JdbcTemplate jdbc;
    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        jdbc = new JdbcTemplate(dataSource);
        var service = new AccountService(new InMemoryAccountRepository(), new InMemoryClientRepository(),
                Clock.fixed(now, ZoneOffset.UTC), accounts, ledger, unused(JpaOutboxEventRepository.class));
        mvc = MockMvcBuilders.standaloneSetup(new AccountController(service))
                .setControllerAdvice(new ApiExceptionHandler())
                .addFilters(new CorrelationIdFilter()).build();
    }

    private UUID createAccount() {
        UUID accountId = UUID.randomUUID();
        accounts.saveAndFlush(new AccountEntity(accountId, UUID.randomUUID(), Currency.RUB, now));
        return accountId;
    }

    private void saveHistory(UUID accountId) {
        for (int id = 1; id <= 25; id++) {
            saveEntry(accountId, id, OperationType.DEPOSIT, now.plusSeconds(id / 2));
        }
    }

    private void saveEntry(UUID accountId, int id, OperationType type, Instant time) {
        jdbc.update("""
                insert into ledger_entry (id, account_id, operation_id, operation_type, amount, balance_after, created_at)
                values (?, ?, ?, ?, ?, ?, ?)
                """, new UUID(0, id), accountId, new UUID(0, 1000 + id), type.name(),
                new BigDecimal(type == OperationType.WITHDRAWAL ? "-1.00" : "1.00"),
                new BigDecimal("100.00"), Timestamp.from(time));
    }

    @Test
    void emptyHistoryUsesDefaultPagination() throws Exception {
        mvc.perform(get("/api/v1/accounts/{accountId}/operations", createAccount()))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.items").isEmpty())
                .andExpect(jsonPath("$.page").value(0))
                .andExpect(jsonPath("$.size").value(20))
                .andExpect(jsonPath("$.totalElements").value(0))
                .andExpect(jsonPath("$.totalPages").value(0));
    }

    @Test
    void unknownAccountReturns404() throws Exception {
        mvc.perform(get("/api/v1/accounts/{accountId}/operations", UUID.randomUUID()))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("ACCOUNT_NOT_FOUND"));
    }

    @Test
    void pagesHaveExpectedSizeAndMoneyFormatAndDoNotChangeHistory() throws Exception {
        UUID accountId = createAccount();
        saveHistory(accountId);
        var before = jdbc.queryForList("select * from ledger_entry order by id");

        mvc.perform(get("/api/v1/accounts/{accountId}/operations", accountId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(20))
                .andExpect(jsonPath("$.items[0].id").value(new UUID(0, 25).toString()))
                .andExpect(jsonPath("$.items[1].id").value(new UUID(0, 24).toString()))
                .andExpect(jsonPath("$.items[0].operationId").value(new UUID(0, 1025).toString()))
                .andExpect(jsonPath("$.items[0].accountId").doesNotExist())
                .andExpect(jsonPath("$.items[0].amount").value("1.00"))
                .andExpect(jsonPath("$.items[0].balanceAfter").value("100.00"))
                .andExpect(jsonPath("$.items[0].operationType").value("DEPOSIT"))
                .andExpect(jsonPath("$.totalElements").value(25))
                .andExpect(jsonPath("$.totalPages").value(2));
        mvc.perform(get("/api/v1/accounts/{accountId}/operations", accountId).param("page", "1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(5));
        mvc.perform(get("/api/v1/accounts/{accountId}/operations", accountId).param("page", "2"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items").isEmpty())
                .andExpect(jsonPath("$.totalElements").value(25));

        assertEquals(before, jdbc.queryForList("select * from ledger_entry order by id"));
        assertEquals(0, accounts.findById(accountId).orElseThrow().getBalance().signum());
    }

    @Test
    void bindsTypeAndDateFiltersBeforePagination() throws Exception {
        UUID accountId = createAccount();
        saveHistory(accountId);
        mvc.perform(get("/api/v1/accounts/{accountId}/operations", accountId)
                        .param("operationType", "DEPOSIT")
                        .param("dateFrom", now.plusSeconds(1).toString())
                        .param("dateTo", now.plusSeconds(2).toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(2))
                .andExpect(jsonPath("$.totalElements").value(2));
        mvc.perform(get("/api/v1/accounts/{accountId}/operations", accountId)
                        .param("operationType", "WITHDRAWAL"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items").isEmpty());
    }

    @ParameterizedTest
    @CsvSource({"1,3,4,5", "1,,24,25", ",2,3,3"})
    void dateFiltersApplyToRowsAndTotalCount(Integer fromOffset, Integer toOffset,
                                           int total, int firstId) throws Exception {
        UUID accountId = createAccount();
        saveHistory(accountId);
        saveEntry(accountId, 26, OperationType.WITHDRAWAL, now.plusSeconds(1));
        saveEntry(createAccount(), 27, OperationType.DEPOSIT, now.plusSeconds(1));

        MockHttpServletRequestBuilder request = get("/api/v1/accounts/{accountId}/operations", accountId)
                .param("operationType", "DEPOSIT")
                .param("size", "1");
        if (fromOffset != null) {
            request.param("dateFrom", now.plusSeconds(fromOffset).toString());
        }
        if (toOffset != null) {
            request.param("dateTo", now.plusSeconds(toOffset).toString());
        }

        // Полная страница при наличии следующих записей требует выполнения countQuery.
        mvc.perform(request)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(1))
                .andExpect(jsonPath("$.items[0].id").value(new UUID(0, firstId).toString()))
                .andExpect(jsonPath("$.totalElements").value(total))
                .andExpect(jsonPath("$.totalPages").value(total));
    }

    @Test
    void maximumPageSizeIsAccepted() throws Exception {
        UUID accountId = createAccount();
        saveHistory(accountId);
        mvc.perform(get("/api/v1/accounts/{accountId}/operations", accountId).param("size", "100"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.size").value(100))
                .andExpect(jsonPath("$.items.length()").value(25));
    }

    @ParameterizedTest
    @CsvSource({"page,-1,Min", "size,0,Min", "size,101,Max", "page,abc,typeMismatch",
            "operationType,UNKNOWN,typeMismatch", "dateFrom,invalid,typeMismatch"})
    void invalidParametersReturn400WithoutChangingState(String field, String value, String errorCode)
            throws Exception {
        UUID accountId = createAccount();
        saveHistory(accountId);
        var before = jdbc.queryForList("select * from ledger_entry order by id");
        var result = mvc.perform(get("/api/v1/accounts/{accountId}/operations", accountId).param(field, value))
                .andExpect(status().isBadRequest())
                .andReturn();
        var exception = assertInstanceOf(MethodArgumentNotValidException.class, result.getResolvedException());
        var error = exception.getBindingResult().getFieldError(field);
        assertNotNull(error);
        assertEquals(errorCode, error.getCode());
        assertEquals(before, jdbc.queryForList("select * from ledger_entry order by id"));
        assertEquals(0, accounts.findById(accountId).orElseThrow().getBalance().signum());
    }

    @ParameterizedTest
    @CsvSource({"0", "-1"})
    void emptyOrReversedDateRangeReturns400(int endOffset) throws Exception {
        mvc.perform(get("/api/v1/accounts/{accountId}/operations", createAccount())
                        .param("dateFrom", now.toString())
                        .param("dateTo", now.plusSeconds(endOffset).toString()))
                .andExpect(status().isBadRequest());
    }

    @ParameterizedTest
    @CsvSource({"abc,typeMismatch", "-1,Min"})
    void responseExposesConversionAndConstraintErrors(String value, String errorCode) throws Exception {
        mvc.perform(get("/api/v1/accounts/{accountId}/operations", createAccount()).param("page", value))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
                .andExpect(jsonPath("$.errors[0].field").value("page"))
                .andExpect(jsonPath("$.errors[0].code").value(errorCode));
    }
}
