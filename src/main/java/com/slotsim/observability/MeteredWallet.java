package com.slotsim.observability;

import com.slotsim.wallet.MockOperatorWallet;
import com.slotsim.wallet.WalletPort;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import java.util.function.Supplier;
import org.springframework.context.annotation.Primary;
import org.springframework.stereotype.Component;

/** Times every wallet call. This is the WalletPort the service sees. */
@Component
@Primary
public class MeteredWallet implements WalletPort {

    private final WalletPort delegate;
    private final MeterRegistry registry;

    public MeteredWallet(MockOperatorWallet delegate, MeterRegistry registry) {
        this.delegate = delegate;
        this.registry = registry;
    }

    @Override
    public void debit(String playerId, long amountMinor, String transactionRef) {
        time("debit", () -> {
            delegate.debit(playerId, amountMinor, transactionRef);
            return null;
        });
    }

    @Override
    public void credit(String playerId, long amountMinor, String transactionRef) {
        time("credit", () -> {
            delegate.credit(playerId, amountMinor, transactionRef);
            return null;
        });
    }

    @Override
    public void rollback(String playerId, String debitTransactionRef) {
        time("rollback", () -> {
            delegate.rollback(playerId, debitTransactionRef);
            return null;
        });
    }

    @Override
    public long balance(String playerId) {
        return time("balance", () -> delegate.balance(playerId));
    }

    private <T> T time(String operation, Supplier<T> call) {
        Timer.Sample sample = Timer.start(registry);
        String result = "ok";
        try {
            return call.get();
        } catch (RuntimeException e) {
            result = e.getClass().getSimpleName();
            throw e;
        } finally {
            sample.stop(Timer.builder("slot.wallet.latency")
                    .tag("operation", operation)
                    .tag("result", result)
                    .publishPercentileHistogram()
                    .register(registry));
        }
    }
}
