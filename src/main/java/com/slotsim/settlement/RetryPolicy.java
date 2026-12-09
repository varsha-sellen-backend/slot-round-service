package com.slotsim.settlement;

import java.time.Duration;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/** Exponential backoff for wallet calls. Plain code rather than an annotation so the behaviour is visible. */
@Component
public class RetryPolicy {

    private final int maxAttempts;
    private final Duration initialBackoff;
    private final double multiplier;

    public RetryPolicy(@Value("${slot.wallet.retry.max-attempts:5}") int maxAttempts,
                       @Value("${slot.wallet.retry.initial-backoff:200ms}") Duration initialBackoff,
                       @Value("${slot.wallet.retry.multiplier:2.0}") double multiplier) {
        this.maxAttempts = maxAttempts;
        this.initialBackoff = initialBackoff;
        this.multiplier = multiplier;
    }

    /** Runs the action until it succeeds or attempts run out. Returns true on success. */
    public boolean run(String description, Runnable action, java.util.function.Consumer<RuntimeException> onFailure) {
        long backoffMs = initialBackoff.toMillis();
        for (int attempt = 1; attempt <= maxAttempts; attempt++) {
            try {
                action.run();
                return true;
            } catch (RuntimeException e) {
                onFailure.accept(e);
                if (attempt == maxAttempts) {
                    return false;
                }
                sleep(backoffMs);
                backoffMs = (long) (backoffMs * multiplier);
            }
        }
        return false;
    }

    public int maxAttempts() {
        return maxAttempts;
    }

    private static void sleep(long ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted during wallet retry backoff", e);
        }
    }
}
