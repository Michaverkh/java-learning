package com.example.wallet.transfers;

import com.example.wallet.transfers.entity.TransferEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.UUID;

public interface JpaTransferRepository extends JpaRepository<TransferEntity, UUID> {
}
