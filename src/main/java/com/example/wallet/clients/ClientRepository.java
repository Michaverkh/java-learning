package com.example.wallet.clients;

import java.util.Optional;
import java.util.UUID;

public interface ClientRepository {
    Optional<Client> findById(UUID id);

    void save(Client client);
}
