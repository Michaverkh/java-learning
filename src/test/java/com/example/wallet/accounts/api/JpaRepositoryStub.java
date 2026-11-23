package com.example.wallet.accounts.api;

import com.example.wallet.accounts.JpaAccountRepository;
import com.example.wallet.accounts.entity.AccountEntity;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Proxy;
import java.util.Optional;
import java.util.UUID;
import java.util.function.BiFunction;

final class JpaRepositoryStub {
    private JpaRepositoryStub() {
    }

    static JpaAccountRepository withAccountLookup(BiFunction<UUID, UUID, Optional<AccountEntity>> lookup) {
        return create(JpaAccountRepository.class, (proxy, method, args) -> {
            if (method.getName().equals("findByIdAndClientId")) {
                return lookup.apply((UUID) args[0], (UUID) args[1]);
            }
            throw new UnsupportedOperationException(method.getName());
        });
    }

    static <T> T unused(Class<T> repositoryType) {
        return create(repositoryType, (proxy, method, args) -> {
            throw new UnsupportedOperationException(repositoryType.getSimpleName() + "." + method.getName());
        });
    }

    private static <T> T create(Class<T> repositoryType, InvocationHandler handler) {
        return repositoryType.cast(Proxy.newProxyInstance(
                repositoryType.getClassLoader(), new Class<?>[]{repositoryType}, handler));
    }
}
