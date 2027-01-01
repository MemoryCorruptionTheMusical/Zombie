package script;

import java.util.concurrent.Callable;
import java.util.concurrent.TimeUnit;

/** Cooperative polling on the caller's thread. Predicates must return promptly. */
public final class Waits {
    private Waits() {}

    public static boolean until(Callable<Boolean> test, long timeoutMs, long pollMs) throws Exception {
        if (timeoutMs < 0 || pollMs <= 0) throw new IllegalArgumentException("Invalid wait duration");
        long start = System.nanoTime();
        long budget = TimeUnit.MILLISECONDS.toNanos(timeoutMs);
        long interval = TimeUnit.MILLISECONDS.toNanos(pollMs);
        for (;;) {
            if (Thread.currentThread().isInterrupted()) throw new InterruptedException();
            boolean match = test.call();
            if (Thread.currentThread().isInterrupted()) throw new InterruptedException();
            long remaining = budget - (System.nanoTime() - start);
            if (match) return timeoutMs == 0 || remaining >= 0;
            if (remaining <= 0) return false;
            TimeUnit.NANOSECONDS.sleep(Math.min(interval, remaining));
        }
    }
}
