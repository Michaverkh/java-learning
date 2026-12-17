package com.example.wallet.accounts;

import com.example.wallet.accounts.api.AccountMapper;
import com.example.wallet.accounts.exceptions.AccountNotAllowCloseException;
import com.example.wallet.accounts.exceptions.AccountNotAllowStatusChangeException;
import com.example.wallet.accounts.entity.AccountEntity;
import com.example.wallet.accounts.exceptions.AccountNotActiveException;
import com.example.wallet.shared.money.Currency;
import com.example.wallet.shared.money.Money;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:account-controller",
        "spring.flyway.enabled=false",
        "spring.jpa.hibernate.ddl-auto=create-drop"
})
@ActiveProfiles("test")
@Transactional
class AccountTest {
    private static final Instant CREATED_AT = Instant.parse("2026-10-05T10:00:00Z");
    private static final Instant OPERATION_TIME = CREATED_AT.plusSeconds(60);

    @Autowired private JpaAccountRepository accounts;

    private AccountEntity account(String balance) {
        var account = new AccountEntity(UUID.randomUUID(), Currency.RUB, CREATED_AT);
        var initial = Money.rubles(balance);
        if (initial.getAmount().signum() > 0) {
            account.deposit(initial, CREATED_AT);
        }
        return accounts.saveAndFlush(account);
    }

    @Test
    void newAccountIsActiveAndCanBeBlockedAndUnblocked() {
        AccountEntity account = account("10.00");
        assertEquals(AccountStatus.ACTIVE, account.getStatus());
        assertTrue(account.isActive());

        account.block(OPERATION_TIME);
        account.block(OPERATION_TIME);
        assertEquals(AccountStatus.BLOCKED, account.getStatus());
        assertFalse(account.isActive());

        account.unblock(OPERATION_TIME);
        account.unblock(OPERATION_TIME);
        assertTrue(account.isActive());
        account.withdraw(Money.rubles("1.00"), OPERATION_TIME);
        assertEquals(Money.rubles("9.00").getAmount(), account.getBalance());
    }

    @Test
    void closingWithNonzeroBalancePreservesStatusAndBalance() {
        for (boolean blocked : new boolean[]{false, true}) {
            AccountEntity account = account("10.00");
            if (blocked) {
                account.block(OPERATION_TIME);
            }
            AccountStatus previousStatus = account.getStatus();

            assertThrows(AccountNotAllowCloseException.class, () -> account.close(OPERATION_TIME));
            assertEquals(previousStatus, account.getStatus());
            assertEquals(Money.rubles("10.00").getAmount(), account.getBalance());
        }
    }

    @Test
    void zeroBalanceAccountCanBeClosedFromActiveOrBlockedStatus() {
        for (boolean blocked : new boolean[]{false, true}) {
            AccountEntity account = account("0.00");
            if (blocked) {
                account.block(OPERATION_TIME);
            }

            account.close(OPERATION_TIME);
            account.close(OPERATION_TIME);
            assertEquals(AccountStatus.CLOSED, account.getStatus());
            assertFalse(account.isActive());
            assertThrows(AccountNotAllowStatusChangeException.class, () -> account.block(OPERATION_TIME));
            assertThrows(AccountNotAllowStatusChangeException.class, () -> account.unblock(OPERATION_TIME));
            assertEquals(AccountStatus.CLOSED, account.getStatus());
        }
    }

    @Test
    void blockedAndClosedAccountsRejectMoneyOperationsWithoutChangingBalance() {
        AccountEntity blocked = account("10.00");
        blocked.block(OPERATION_TIME);
        AccountEntity closed = account("0.00");
        closed.close(OPERATION_TIME);

        for (AccountEntity account : new AccountEntity[]{blocked, closed}) {
            var previousBalance = account.getBalance();
            assertThrows(AccountNotActiveException.class, () -> account.deposit(Money.rubles("1.00"), OPERATION_TIME));
            assertThrows(AccountNotActiveException.class, () -> account.withdraw(Money.rubles("1.00"), OPERATION_TIME));
            assertEquals(previousBalance, account.getBalance());
        }
    }

    @Test
    void responseContainsActualStatusAndOriginalCreationTime() {
        AccountEntity account = account("0.00");
        Instant createdAt = account.getCreatedAt();
        assertEquals("ACTIVE", AccountMapper.entityToResponse(account).status());
        account.block(OPERATION_TIME);
        assertEquals("BLOCKED", AccountMapper.entityToResponse(account).status());
        account.close(OPERATION_TIME);
        assertEquals("CLOSED", AccountMapper.entityToResponse(account).status());
        assertEquals(createdAt, AccountMapper.entityToResponse(account).createdAt());
    }
}
