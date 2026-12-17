package com.example.wallet.accounts;

import com.example.wallet.accounts.entity.AccountEntity;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface JpaAccountRepository extends JpaRepository<AccountEntity, UUID> {
    Optional<AccountEntity> findByIdAndClientId(UUID id, UUID clientId);

    Optional<List<AccountEntity>> findAllByClientId(UUID clientId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<AccountEntity> findForUpdateById(UUID id);
}
