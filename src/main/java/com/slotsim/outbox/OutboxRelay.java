package com.slotsim.outbox;

import java.util.List;
import java.util.concurrent.TimeUnit;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Publishes outbox rows to Kafka, keyed by round id so events for one round stay in order.
 * At-least-once: a crash after the send and before the commit republishes the row, which the consumer
 * de-duplicates by event id.
 */
@Component
@ConditionalOnProperty(name = "slot.outbox.relay-enabled", havingValue = "true", matchIfMissing = true)
public class OutboxRelay {

    private static final Logger log = LoggerFactory.getLogger(OutboxRelay.class);

    private final OutboxRepository outbox;
    private final KafkaTemplate<String, String> kafka;
    private final TransactionTemplate tx;
    private final int batchSize;

    public OutboxRelay(OutboxRepository outbox, KafkaTemplate<String, String> kafka, TransactionTemplate tx,
                       @Value("${slot.outbox.batch-size:100}") int batchSize) {
        this.outbox = outbox;
        this.kafka = kafka;
        this.tx = tx;
        this.batchSize = batchSize;
    }

    @Scheduled(fixedDelayString = "${slot.outbox.poll-interval:500ms}")
    public void publishPending() {
        tx.executeWithoutResult(s -> {
            List<OutboxRepository.OutboxRow> rows = outbox.lockUnpublished(batchSize);
            for (OutboxRepository.OutboxRow row : rows) {
                MDC.put("roundId", row.aggregateId().toString());
                try {
                    kafka.send(row.type(), row.aggregateId().toString(), row.payload()).get(10, TimeUnit.SECONDS);
                    outbox.markPublished(row.id());
                } catch (Exception e) {
                    log.warn("outbox publish failed, will retry: {}", e.getMessage());
                    outbox.markFailed(row.id(), String.valueOf(e.getMessage()));
                    return;   // keep order: stop this batch at the first failure
                } finally {
                    MDC.remove("roundId");
                }
            }
        });
    }
}
