package com.slotsim.observability;

import com.slotsim.outbox.OutboxRepository;
import com.slotsim.round.RoundRepository;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.actuate.health.Health;
import org.springframework.boot.actuate.health.HealthIndicator;
import org.springframework.stereotype.Component;

/**
 * Money that is not confirmed is the thing an operator cares about most, so it is part of health.
 * Above the threshold the service reports OUT_OF_SERVICE so a load balancer or on-call can see it.
 */
@Component("rounds")
public class RoundServiceHealthIndicator implements HealthIndicator {

    private final RoundRepository rounds;
    private final OutboxRepository outbox;
    private final int reconciliationThreshold;

    public RoundServiceHealthIndicator(RoundRepository rounds, OutboxRepository outbox,
                                       @Value("${slot.health.reconciliation-threshold:50}") int reconciliationThreshold) {
        this.rounds = rounds;
        this.outbox = outbox;
        this.reconciliationThreshold = reconciliationThreshold;
    }

    @Override
    public Health health() {
        long pending = rounds.countNeedingReconciliation();
        Health.Builder builder = pending > reconciliationThreshold ? Health.outOfService() : Health.up();
        return builder
                .withDetail("roundsNeedingReconciliation", pending)
                .withDetail("outboxUnpublished", outbox.countUnpublished())
                .build();
    }
}
