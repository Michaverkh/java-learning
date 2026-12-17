package com.example.wallet.accounts.api;

import com.example.wallet.accounts.AccountService;
import com.example.wallet.accounts.entity.AccountEntity;
import com.example.wallet.api.filter.CorrelationIdFilter;
import com.example.wallet.ledger.OperationItem;
import com.example.wallet.shared.money.Money;
import com.example.wallet.shared.pagination.PageResponse;
import jakarta.validation.Valid;
import org.springframework.data.domain.Page;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.net.URI;
import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1")
public class AccountController {
    private final AccountService service;

    public AccountController(AccountService service) {
        this.service = service;
    }

    @PostMapping(
            path = "/clients/{clientId}/accounts",
            produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<AccountResponse> create(
            @PathVariable UUID clientId
    ) {
        AccountEntity account = service.createAccount(clientId);
        AccountResponse response = AccountMapper.entityToResponse(account);

        return ResponseEntity.created(
                URI.create("/api/v1/accounts/" + response.id())
        ).body(response);
    }

    @PostMapping(
            path = "/accounts/{accountId}/deposits",
            produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<AccountResponse> deposit(
            @PathVariable UUID accountId,
            @Valid @RequestBody DepositRequest request,
            @RequestHeader("X-Client-Id") UUID clientId,
            @RequestAttribute(CorrelationIdFilter.ATTRIBUTE_NAME) String correlationId
    ) {
        Money money = new Money(request.currency(), request.amount());
        AccountEntity accountEntity = service.deposit(accountId, clientId, money, correlationId);
        AccountResponse response = AccountMapper.entityToResponse(accountEntity);

        return ResponseEntity.ok().body(response);
    }

    @PostMapping(
            path = "/accounts/{accountId}/withdraw",
            produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<AccountResponse> withdraw(
            @PathVariable UUID accountId,
            @Valid @RequestBody WithdrawRequest request,
            @RequestHeader("X-Client-Id") UUID clientId,
            @RequestAttribute(CorrelationIdFilter.ATTRIBUTE_NAME) String correlationId
    ) {
        Money money = new Money(request.currency(), request.amount());
        AccountEntity accountEntity = service.withdraw(accountId, clientId, money, correlationId);
        AccountResponse response = AccountMapper.entityToResponse(accountEntity);

        return ResponseEntity.ok().body(response);
    }

    @GetMapping(
            path = "/accounts/{accountId}",
            produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<AccountResponse> get(
            @PathVariable UUID accountId,
            @RequestHeader("X-Client-Id") UUID clientId
    ) {
        AccountEntity accountEntity = service.getAccountByIdAndClientId(accountId, clientId);
        AccountResponse response = AccountMapper.entityToResponse(accountEntity);

        return ResponseEntity.ok().body(response);
    }

    @GetMapping(
            path = "/clients/{clientId}/accounts",
            produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<List<AccountResponse>> getList(
            @PathVariable UUID clientId
    ) {
        List<AccountEntity> accounts = service.getAccountsByClientId(clientId);
        List<AccountResponse> response = AccountMapper.toListResponse(accounts);

        return ResponseEntity.ok().body(response);
    }

    @PostMapping(
            path = "/accounts/{accountId}/block",
            produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<AccountResponse> block(
            @PathVariable UUID accountId
    ) {
        AccountEntity account = service.block(accountId);
        AccountResponse response = AccountMapper.entityToResponse(account);

        return ResponseEntity.ok().body(response);
    }

    @PostMapping(
            path = "/accounts/{accountId}/unblock",
            produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<AccountResponse> unBlock(
            @PathVariable UUID accountId
    ) {
        AccountEntity account = service.unblock(accountId);
        AccountResponse response = AccountMapper.entityToResponse(account);

        return ResponseEntity.ok().body(response);
    }

    @PostMapping(
            path = "/accounts/{accountId}/close",
            produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<AccountResponse> close(
            @PathVariable UUID accountId
    ) {
        AccountEntity account = service.close(accountId);
        AccountResponse response = AccountMapper.entityToResponse(account);

        return ResponseEntity.ok().body(response);
    }

    @GetMapping(
            path = "/accounts/{accountId}/operations",
            produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<PageResponse<OperationItemResponse>> getHistory(
            @PathVariable UUID accountId,
            @Valid @ModelAttribute HistoryRequest request
    ) {
        Page<OperationItem> page =
                service.getHistory(accountId, request.toQuery());

        PageResponse<OperationItemResponse> response = new PageResponse<>(
                page.getContent().stream()
                        .map(OperationItemResponseMapper::toResponse)
                        .toList(),
                page.getNumber(),
                page.getSize(),
                page.getTotalElements(),
                page.getTotalPages()
        );

        return ResponseEntity.ok(response);
    }

}
