package com.example.wallet.accounts.api;

import com.example.wallet.accounts.*;
import com.example.wallet.accounts.entity.AccountEntity;
import com.example.wallet.api.error.ApiExceptionHandler;
import com.example.wallet.api.filter.CorrelationIdFilter;
import com.example.wallet.clients.ClientStatus;
import com.example.wallet.clients.JpaClientRepository;
import com.example.wallet.clients.entity.ClientEntity;
import com.example.wallet.shared.money.Currency;
import com.example.wallet.shared.money.Money;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:account-controller",
        "spring.flyway.enabled=false",
        "spring.jpa.hibernate.ddl-auto=create-drop"
})
@ActiveProfiles("test")
class AccountControllerTest {
    private final Instant now = Instant.parse("2026-10-06T09:00:00Z");
    @Autowired private JpaClientRepository clients;
    @Autowired private JpaAccountRepository accounts;
    @Autowired private AccountController controller;
    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.standaloneSetup(controller)
                .setControllerAdvice(new ApiExceptionHandler())
                .addFilters(new CorrelationIdFilter()).build();
    }

    private UUID createClient() {
        return clients.saveAndFlush(new ClientEntity(UUID.randomUUID().toString(), "Иван",
                ClientStatus.ACTIVE, now, now)).getId();
    }

    private UUID createAccount() throws Exception {
        UUID clientId = createClient();
        mvc.perform(post("/api/v1/clients/{clientId}/accounts", clientId))
                .andExpect(status().isCreated());
        return accounts.findAllByClientId(clientId).orElseThrow().getFirst().getId();
    }

    @Test
    void unknownClientReturns404WithoutCreatingAccount() throws Exception {
        UUID clientId = UUID.randomUUID();
        mvc.perform(post("/api/v1/clients/{clientId}/accounts", clientId))
                .andExpect(status().isNotFound())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.status").value(404))
                .andExpect(jsonPath("$.code").value("CLIENT_NOT_FOUND"));

        assertTrue(accounts.findAllByClientId(clientId).orElseThrow().isEmpty());
    }

    @Test
    void existingClientReturns201WithAccountLocation() throws Exception {
        UUID clientId = createClient();

        mvc.perform(post("/api/v1/clients/{clientId}/accounts", clientId))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.balance").value("0.00"))
                .andExpect(header().string("Location",
                        "/api/v1/accounts/" + accounts.findAllByClientId(clientId).orElseThrow().getFirst().getId()));
    }

    @Test
    void getsAccountForOwner() throws Exception {
        UUID clientId = createClient();
        UUID storedAccountId = accounts.saveAndFlush(new AccountEntity(clientId, Currency.RUB, now)).getId();
        mvc.perform(get("/api/v1/accounts/{accountId}", storedAccountId).header("X-Client-Id", clientId))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.id").value(storedAccountId.toString()))
                .andExpect(jsonPath("$.clientId").value(clientId.toString()))
                .andExpect(jsonPath("$.currency").value("RUB"))
                .andExpect(jsonPath("$.balance").value("0.00"))
                .andExpect(jsonPath("$.status").value("ACTIVE"))
                .andExpect(jsonPath("$.createdAt").value(now.toString()));

        mvc.perform(get("/api/v1/accounts/{accountId}", storedAccountId).header("X-Client-Id", UUID.randomUUID()))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("ACCOUNT_NOT_FOUND"));
    }

    @Test
    void unknownAccountReturns404() throws Exception {
        UUID clientId = UUID.randomUUID();
        mvc.perform(get("/api/v1/accounts/{accountId}", UUID.randomUUID()).header("X-Client-Id", clientId))
                .andExpect(status().isNotFound())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.status").value(404))
                .andExpect(jsonPath("$.code").value("ACCOUNT_NOT_FOUND"));
    }

    @Test
    void malformedAccountIdReturns400() throws Exception {
        UUID clientId = UUID.randomUUID();
        mvc.perform(get("/api/v1/accounts/not-a-uuid").header("X-Client-Id", clientId))
                .andExpect(status().isBadRequest());
    }

    @Test
    void blockReturnsUpdatedAccountAndPreservesItForSubsequentReads() throws Exception {
        UUID accountId = createAccount();

        for (int attempt = 0; attempt < 2; attempt++) {
            mvc.perform(post("/api/v1/accounts/{accountId}/block", accountId))
                    .andExpect(status().isOk())
                    .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                    .andExpect(jsonPath("$.id").value(accountId.toString()))
                    .andExpect(jsonPath("$.status").value("BLOCKED"))
                    .andExpect(jsonPath("$.balance").value("0.00"));
        }
        assertEquals(AccountStatus.BLOCKED, accounts.findById(accountId).orElseThrow().getStatus());
    }

    @Test
    void blockingUnknownAccountReturns404() throws Exception {
        mvc.perform(post("/api/v1/accounts/{accountId}/block", UUID.randomUUID()))
                .andExpect(status().isNotFound())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.status").value(404))
                .andExpect(jsonPath("$.code").value("ACCOUNT_NOT_FOUND"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"block", "unblock"})
    void changingClosedAccountStatusReturns409WithoutChangingState(String operation) throws Exception {
        UUID accountId = createAccount();
        mvc.perform(post("/api/v1/accounts/{accountId}/close", accountId))
                .andExpect(status().isOk());

        mvc.perform(post("/api/v1/accounts/{accountId}/" + operation, accountId))
                .andExpect(status().isConflict())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.status").value(409))
                .andExpect(jsonPath("$.type").value("urn:wallet:problem:account-status-change-not-allowed"))
                .andExpect(jsonPath("$.code").value("ACCOUNT_STATUS_CHANGE_NOT_ALLOWED"));

        var savedAccount = accounts.findById(accountId).orElseThrow();
        assertEquals(AccountStatus.CLOSED, savedAccount.getStatus());
        assertEquals(0, savedAccount.getBalance().signum());
    }

    @Test
    void closingAccountWithBalanceReturns409WithoutChangingState() throws Exception {
        UUID accountId = createAccount();
        var account = accounts.findById(accountId).orElseThrow();
        account.deposit(Money.rubles("10.00"), now);
        accounts.saveAndFlush(account);

        mvc.perform(post("/api/v1/accounts/{accountId}/close", accountId))
                .andExpect(status().isConflict())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.status").value(409))
                .andExpect(jsonPath("$.code").value("ACCOUNT_CLOSE_NOT_ALLOWED"))
                .andExpect(jsonPath("$.instance").value("/api/v1/accounts/" + accountId + "/close"));

        var savedAccount = accounts.findById(accountId).orElseThrow();
        assertEquals(AccountStatus.ACTIVE, savedAccount.getStatus());
        assertEquals(new BigDecimal("10.00"), savedAccount.getBalance());
    }

    @Test
    void listingAccountsOfUnknownClientReturns404() throws Exception {
        UUID clientId = UUID.randomUUID();
        mvc.perform(get("/api/v1/clients/{clientId}/accounts", clientId))
                .andExpect(status().isNotFound())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.status").value(404))
                .andExpect(jsonPath("$.code").value("CLIENT_NOT_FOUND"))
                .andExpect(jsonPath("$.instance").value("/api/v1/clients/" + clientId + "/accounts"));
    }
}
