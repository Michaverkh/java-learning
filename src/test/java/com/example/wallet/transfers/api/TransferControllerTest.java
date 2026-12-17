package com.example.wallet.transfers.api;

import com.example.wallet.accounts.JpaAccountRepository;
import com.example.wallet.accounts.entity.AccountEntity;
import com.example.wallet.api.error.ApiExceptionHandler;
import com.example.wallet.api.filter.CorrelationIdFilter;
import com.example.wallet.ledger.JpaLedgerRepository;
import com.example.wallet.outbox.JpaOutboxEventRepository;
import com.example.wallet.shared.money.Currency;
import com.example.wallet.shared.money.Money;
import com.example.wallet.transfers.JpaTransferRepository;
import com.example.wallet.transfers.TransferService;
import com.example.wallet.transfers.TransferStatus;
import com.example.wallet.transfers.entity.TransferEntity;
import com.example.wallet.transfers.exceptions.InvalidTransferException;
import com.example.wallet.transfers.exceptions.TransferCreationException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingRequestHeaderException;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:transfer-controller",
        "spring.flyway.enabled=false",
        "spring.jpa.hibernate.ddl-auto=create-drop"
})
@ActiveProfiles("test")
class TransferControllerTest {
    private UUID sourceId;
    private UUID targetId;
    private final Instant now = Instant.parse("2026-10-08T09:00:00Z");
    @Autowired private JpaAccountRepository accounts;
    @Autowired private JpaTransferRepository transfers;
    @Autowired private JpaLedgerRepository ledger;
    @Autowired private JpaOutboxEventRepository outbox;
    @Autowired private TransferService service;
    @Autowired private JdbcTemplate jdbc;
    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        sourceId = createAccount("100.00");
        targetId = createAccount("20.00");
        mvc = mvc(service);
    }

    private UUID createAccount(String balance) {
        var account = new AccountEntity(UUID.randomUUID(), Currency.RUB, now);
        account.deposit(Money.rubles(balance), now);
        return accounts.saveAndFlush(account).getId();
    }

    private BigDecimal balance(UUID accountId) {
        return accounts.findById(accountId).orElseThrow().getBalance();
    }

    private MockMvc mvc(TransferService service) {
        return MockMvcBuilders.standaloneSetup(new TransferController(service))
                .setControllerAdvice(new ApiExceptionHandler())
                .addFilters(new CorrelationIdFilter()).build();
    }

    private String body(String source, String target, String amount, String currency) {
        return """
                {"sourceAccountId":%s,"targetAccountId":%s,"amount":%s,"currency":%s}
                """.formatted(source, target, amount, currency);
    }

    private String quoted(Object value) {
        return "\"" + value + "\"";
    }

    private String validBody() {
        return body(quoted(sourceId), quoted(targetId), "10.00", "\"RUB\"");
    }

    private void expectError(MockMvc mvc, String body, String key, int status, String code) throws Exception {
        expectError(mvc, body, key, status, code, null);
    }

    private void expectMvcError(String body, String key, Class<? extends Exception> exceptionType) throws Exception {
        expectError(mvc, body, key, 400, null, exceptionType);
    }

    private void expectError(MockMvc mvc, String body, String key, int status, String code,
                             Class<? extends Exception> exceptionType) throws Exception {
        var sourceBefore = balance(sourceId);
        var targetBefore = balance(targetId);
        long transfersBefore = transfers.count();
        long entriesBefore = ledger.count();
        long eventsBefore = outbox.count();

        var request = post("/api/v1/transfers").contentType(MediaType.APPLICATION_JSON).content(body);
        if (key != null) {
            request.header("Idempotency-Key", key);
        }
        var result = mvc.perform(request).andExpect(status().is(status))
                .andExpect(header().exists(CorrelationIdFilter.HEADER_NAME));
        String correlationId = result.andReturn().getResponse().getHeader(CorrelationIdFilter.HEADER_NAME);
        assertEquals(correlationId, UUID.fromString(correlationId).toString());
        if (exceptionType != null) {
            assertInstanceOf(exceptionType, result.andReturn().getResolvedException());
            if (exceptionType == MethodArgumentNotValidException.class) {
                result.andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                        .andExpect(jsonPath("$.status").value(400))
                        .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
                        .andExpect(jsonPath("$.correlationId").value(correlationId))
                        .andExpect(jsonPath("$.instance").value("/api/v1/transfers"))
                        .andExpect(jsonPath("$.errors").isNotEmpty());
            }
        } else {
            result.andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                    .andExpect(jsonPath("$.status").value(status))
                    .andExpect(jsonPath("$.code").value(code))
                    .andExpect(jsonPath("$.correlationId").value(correlationId))
                    .andExpect(jsonPath("$.instance").value("/api/v1/transfers"));
        }
        if (status == 500) {
            result.andExpect(jsonPath("$.detail").value("Не удалось создать перевод"));
        }

        assertEquals(sourceBefore, balance(sourceId));
        assertEquals(targetBefore, balance(targetId));
        assertEquals(transfersBefore, transfers.count());
        assertEquals(entriesBefore, ledger.count());
        assertEquals(eventsBefore, outbox.count());
    }

    @ParameterizedTest
    @CsvSource({"1000.01,400,TRANSFER_LIMIT_EXCEEDED", "100.01,409,INSUFFICIENT_FUNDS"})
    void invalidAmountPreservesState(String amount, int status, String code) throws Exception {
        expectError(mvc, body(quoted(sourceId), quoted(targetId), amount, "\"RUB\""),
                "test-key", status, code);
    }

    @ParameterizedTest
    @CsvSource({"source,missing", "target,missing"})
    void missingAccountPreservesState(String side, String kind) throws Exception {
        String id = kind.equals("null") ? "null" : quoted(new UUID(0, 99));
        expectError(mvc, body(side.equals("source") ? id : quoted(sourceId),
                        side.equals("target") ? id : quoted(targetId), "10.00", "\"RUB\""),
                "test-key", kind.equals("null") ? 400 : 404,
                kind.equals("null") ? "VALIDATION_ERROR" : "ACCOUNT_NOT_FOUND");
    }

    @Test
    void sameAccountPreservesState() throws Exception {
        expectError(mvc, body(quoted(sourceId), quoted(sourceId), "10.00", "\"RUB\""),
                "test-key", 400, "VALIDATION_ERROR");
    }

    @ParameterizedTest
    @CsvSource({"source", "target"})
    void blockedAccountPreservesState(String side) throws Exception {
        jdbc.update("update account set status = 'BLOCKED' where id = ?", side.equals("source") ? sourceId : targetId);
        expectError(mvc, validBody(), "test-key", 409, "ACCOUNT_NOT_ACTIVE");
    }

    @ParameterizedTest
    @CsvSource({"\"USD\",409,CURRENCY_MISMATCH"})
    void invalidCurrencyPreservesState(String currency, int status, String code) throws Exception {
        expectError(mvc, body(quoted(sourceId), quoted(targetId), "10.00", currency),
                "test-key", status, code);
    }

    @Test
    void blankKeyPreservesState() throws Exception {
        expectError(mvc, validBody(), " ", 400, "VALIDATION_ERROR");
    }

    @ParameterizedTest
    @ValueSource(strings = {"null", "0", "-1", "1.001", "123456789012345678.00"})
    void invalidAmountIsRejectedBeforeController(String amount) throws Exception {
        expectMvcError(body(quoted(sourceId), quoted(targetId), amount, "\"RUB\""),
                "test-key", MethodArgumentNotValidException.class);
    }

    @ParameterizedTest
    @ValueSource(strings = {"sourceAccountId", "targetAccountId", "amount", "currency"})
    void absentRequiredFieldPreservesState(String field) throws Exception {
        String body = validBody().replaceAll("\"" + field + "\":([^,}]+),?", "")
                .replace(",}", "}");
        expectMvcError(body, "test-key", MethodArgumentNotValidException.class);
    }

    @ParameterizedTest
    @ValueSource(strings = {"source", "target"})
    void nullAccountIdPreservesState(String side) throws Exception {
        expectMvcError(body(side.equals("source") ? "null" : quoted(sourceId),
                        side.equals("target") ? "null" : quoted(targetId), "10.00", "\"RUB\""),
                "test-key", MethodArgumentNotValidException.class);
    }

    @Test
    void nullCurrencyPreservesState() throws Exception {
        expectMvcError(body(quoted(sourceId), quoted(targetId), "10.00", "null"),
                "test-key", MethodArgumentNotValidException.class);
    }

    @Test
    void tooLongDescriptionPreservesState() throws Exception {
        String body = validBody().strip().replace("}", ",\"description\":\"" + "я".repeat(501) + "\"}");
        expectMvcError(body, "test-key", MethodArgumentNotValidException.class);
    }

    @ParameterizedTest
    @ValueSource(strings = {"source", "target"})
    void malformedAccountIdPreservesState(String side) throws Exception {
        expectMvcError(body(side.equals("source") ? "\"bad-uuid\"" : quoted(sourceId),
                        side.equals("target") ? "\"bad-uuid\"" : quoted(targetId), "10.00", "\"RUB\""),
                "test-key", HttpMessageNotReadableException.class);
    }

    @Test
    void unknownCurrencyPreservesState() throws Exception {
        expectMvcError(body(quoted(sourceId), quoted(targetId), "10.00", "\"XYZ\""),
                "test-key", HttpMessageNotReadableException.class);
    }

    @Test
    void nonNumericAmountPreservesState() throws Exception {
        expectMvcError(body(quoted(sourceId), quoted(targetId), "\"не число\"", "\"RUB\""),
                "test-key", HttpMessageNotReadableException.class);
    }

    @Test
    void malformedJsonPreservesState() throws Exception {
        expectMvcError("{\"amount\":", "test-key", HttpMessageNotReadableException.class);
    }

    @Test
    void missingKeyPreservesState() throws Exception {
        expectMvcError(validBody(), null, MissingRequestHeaderException.class);
    }

    @Test
    void tooLongKeyPreservesState() throws Exception {
        expectError(mvc, validBody(), "k".repeat(129), 400, "VALIDATION_ERROR");
    }

    @Test
    void transferCreationFailureReturnsSafe500() throws Exception {
        var failingService = mock(TransferService.class);
        when(failingService.createTransfer(any(), any())).thenThrow(new TransferCreationException("internal detail"));
        expectError(mvc(failingService), validBody(), "test-key", 500, "INTERNAL_ERROR");
    }

    @ParameterizedTest
    @ValueSource(strings = {"10.00", "\"10.00\""})
    void successfulTransferRecordsBalancesEntriesAndEvent(String amount) throws Exception {
        String correlationId = UUID.randomUUID().toString();
        String body = body(quoted(sourceId), quoted(targetId), amount, "\"RUB\"");
        String description = "я".repeat(500);
        body = body.strip().replace("}", ",\"description\":\"" + description + "\"}");
        var result = mvc.perform(post("/api/v1/transfers").header("Idempotency-Key", "test-key")
                        .header(CorrelationIdFilter.HEADER_NAME, correlationId)
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isCreated())
                .andExpect(header().string(CorrelationIdFilter.HEADER_NAME, correlationId))
                .andExpect(jsonPath("$.amount").value("10.00"))
                .andReturn();

        UUID transferId = UUID.fromString(com.jayway.jsonpath.JsonPath.read(
                result.getResponse().getContentAsString(), "$.id"));
        assertEquals("/api/v1/transfers/" + transferId, result.getResponse().getHeader("Location"));
        assertEquals(new BigDecimal("90.00"), balance(sourceId));
        assertEquals(new BigDecimal("30.00"), balance(targetId));
        assertEquals(description, jdbc.queryForObject("select description from transfer where id = ?",
                String.class, transferId));
        record Entry(UUID accountId, String type, BigDecimal amount) {}
        var entries = jdbc.query("select account_id, operation_type, amount from ledger_entry where operation_id = ?",
                (rs, row) -> new Entry(rs.getObject("account_id", UUID.class), rs.getString("operation_type"),
                        rs.getBigDecimal("amount")), transferId);
        assertThat(entries).containsExactlyInAnyOrder(
                new Entry(sourceId, "TRANSFER_OUT", new BigDecimal("-10.00")),
                new Entry(targetId, "TRANSFER_IN", new BigDecimal("10.00")));
        assertThat(jdbc.queryForList(
                "select event_type from outbox_event where aggregate_type = 'TRANSFER' and aggregate_id = ?",
                String.class, transferId)).containsExactly("TransferCompleted");
    }

    @Test
    void missingTransferReturns404WithRequestedInstance() throws Exception {
        UUID transferId = UUID.randomUUID();
        mvc.perform(get("/api/v1/transfers/" + transferId))
                .andExpect(status().isNotFound())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.status").value(404))
                .andExpect(jsonPath("$.code").value("TRANSFER_NOT_FOUND"))
                .andExpect(jsonPath("$.instance").value("/api/v1/transfers/" + transferId));
    }

    @Test
    void existingTransferReturnsResponse() throws Exception {
        UUID transferId = transfers.saveAndFlush(new TransferEntity(sourceId, targetId, Currency.RUB,
                new BigDecimal("5.00"), TransferStatus.COMPLETED, now, now, null)).getId();
        mvc.perform(get("/api/v1/transfers/" + transferId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(transferId.toString()))
                .andExpect(jsonPath("$.amount").value("5.00"));
    }

    @Test
    void negativeAmountReturnsFieldAndReadableMessage() throws Exception {
        String requestBody = body(quoted(sourceId), quoted(targetId), "-1", "\"RUB\"");
        expectMvcError(requestBody, "test-key", MethodArgumentNotValidException.class);
        mvc.perform(post("/api/v1/transfers").header("Idempotency-Key", "test-key")
                        .contentType(MediaType.APPLICATION_JSON).content(requestBody))
                .andExpect(jsonPath("$.errors[0].field").value("amount"))
                .andExpect(jsonPath("$.errors[0].message").value("Сумма перевода должна быть больше нуля"));
    }

    @Test
    void multipleInvalidFieldsAreReturnedTogether() throws Exception {
        mvc.perform(post("/api/v1/transfers").header("Idempotency-Key", "test-key")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body("null", quoted(targetId), "null", "\"RUB\"")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.length()").value(2))
                .andExpect(jsonPath("$.errors[*].field", org.hamcrest.Matchers.containsInAnyOrder(
                        "sourceAccountId", "amount")))
                .andExpect(jsonPath("$.errors[*].message", org.hamcrest.Matchers.containsInAnyOrder(
                        "Укажите исходный счёт", "Укажите сумму перевода")));
    }

    @Test
    void nullCommandThrowsDomainException() {
        assertThrows(InvalidTransferException.class,
                () -> service.createTransfer(null, "test-correlation-id"));
    }
}
