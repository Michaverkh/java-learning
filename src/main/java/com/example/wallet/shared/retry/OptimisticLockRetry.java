package com.example.wallet.shared.retry;

import org.springframework.dao.OptimisticLockingFailureException;

import java.util.function.Supplier;

public final class OptimisticLockRetry {
    private OptimisticLockRetry() {
    }

    /**
     * Повторяет операцию один раз при конфликте версий.
     * Вызывай вне транзакции. Каждая попытка должна заново прочитать данные
     * и завершить свою транзакцию до возврата из operation.get().
     */
    public static <T> T execute(Supplier<T> operation) {
        try {
            return operation.get();
        } catch (OptimisticLockingFailureException conflict) {
            return operation.get();
        }
    }

    public static void execute(Runnable operation) {
        execute(() -> {
            operation.run();
            return null;
        });
    }
}
