import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;

public class WithdrawalLab {
    interface Wallet {
        boolean withdraw(int amount) throws InterruptedException;
        int balance();
    }

    // Для опыта суммы заданы в целых рублях. Все вызовы передают 80.
    static final class Broken implements Wallet {
        private volatile int balance = 100;
        private final CountDownLatch read = new CountDownLatch(2);

        public boolean withdraw(int amount) throws InterruptedException {
            int before = balance;
            read.countDown();
            if (!read.await(5, TimeUnit.SECONDS)) {
                throw new AssertionError("Second reader missing");
            }
            if (before < amount) return false;
            balance = before - amount;
            return true;
        }

        public int balance() { return balance; }
    }

    static final class Locked implements Wallet {
        private int balance = 100;

        public synchronized boolean withdraw(int amount) {
            if (balance < amount) return false;
            balance -= amount;
            return true;
        }

        public synchronized int balance() { return balance; }
    }

    static final class Atomic implements Wallet {
        private final AtomicInteger balance = new AtomicInteger(100);

        public boolean withdraw(int amount) {
            while (true) {
                int before = balance.get();
                if (before < amount) return false;
                if (balance.compareAndSet(before, before - amount)) return true;
            }
        }

        public int balance() { return balance.get(); }
    }

    static void run(Wallet wallet, int expected) throws Exception {
        try (var pool = Executors.newFixedThreadPool(2)) {
            var start = new CountDownLatch(1);
            Callable<Boolean> attempt = () -> {
                start.await();
                return wallet.withdraw(80);
            };
            var a = pool.submit(attempt);
            var b = pool.submit(attempt);
            start.countDown();
            int successes = (a.get(8, TimeUnit.SECONDS) ? 1 : 0)
                    + (b.get(8, TimeUnit.SECONDS) ? 1 : 0);
            int balance = wallet.balance();
            boolean consistent = balance == 100 - 80 * successes;
            System.out.printf("%s: successes=%d, balance=%d, consistent=%b%n",
                    wallet.getClass().getSimpleName(), successes, balance, consistent);
            if (successes != expected || balance != 20 || consistent != (expected == 1)) {
                throw new AssertionError("Unexpected outcome");
            }
        }
    }

    public static void main(String[] args) throws Exception {
        run(new Broken(), 2);
        run(new Locked(), 1);
        run(new Atomic(), 1);
    }
}
