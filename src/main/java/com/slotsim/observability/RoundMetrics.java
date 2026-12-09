package com.slotsim.observability;

import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.stereotype.Component;

/**
 * slot.rounds{outcome}: rounds by how they ended.
 * slot.failures{type}: things that went wrong, business refusals included.
 * slot.wallet.latency{operation,result}: see MeteredWallet.
 */
@Component
public class RoundMetrics {

    private final MeterRegistry registry;

    public RoundMetrics(MeterRegistry registry) {
        this.registry = registry;
    }

    public void round(String outcome) {
        registry.counter("slot.rounds", "outcome", outcome).increment();
    }

    public void failure(String type) {
        registry.counter("slot.failures", "type", type).increment();
    }
}
