package com.example.wallet.clients;

import com.example.wallet.clients.entity.ClientEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.UUID;

public interface JpaClientRepository extends JpaRepository<ClientEntity, UUID> {
}
