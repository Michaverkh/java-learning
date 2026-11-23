package com.example.wallet.accounts;

import com.example.wallet.accounts.entity.AccountEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;
import java.util.UUID;

public interface JpaAccountRepository extends JpaRepository<AccountEntity, UUID> {
    Optional<AccountEntity> findByIdAndClientId(UUID id, UUID clientId);
}
