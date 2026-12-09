package com.slotsim.analytics;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.slotsim.outbox.KafkaTopicsConfig;
import com.slotsim.outbox.RoundSettledEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

/** Aggregates settled rounds per game per hour. Idempotent: a redelivered event is ignored. */
@Component
public class RoundSettledConsumer {

    private static final Logger log = LoggerFactory.getLogger(RoundSettledConsumer.class);

    private final HourlyStatsRepository stats;
    private final TransactionTemplate tx;
    private final ObjectMapper json;

    public RoundSettledConsumer(HourlyStatsRepository stats, TransactionTemplate tx, ObjectMapper json) {
        this.stats = stats;
        this.tx = tx;
        this.json = json;
    }

    @KafkaListener(topics = KafkaTopicsConfig.ROUND_SETTLED, groupId = "round-analytics")
    public void onRoundSettled(String payload) {
        RoundSettledEvent event = parse(payload);
        MDC.put("roundId", event.roundId().toString());
        try {
            tx.executeWithoutResult(s -> {
                if (stats.markProcessed(event.eventId())) {
                    stats.add(event.gameId(), event.settledAt(), event.bet(), event.win());
                } else {
                    log.info("duplicate round.settled ignored eventId={}", event.eventId());
                }
            });
        } finally {
            MDC.remove("roundId");
        }
    }

    private RoundSettledEvent parse(String payload) {
        try {
            RoundSettledEvent e = json.readValue(payload, RoundSettledEvent.class);
            if (e.eventId() == null || e.roundId() == null || e.gameId() == null || e.settledAt() == null
                    || e.bet() <= 0 || e.win() < 0) {
                throw new InvalidEventException("round.settled is missing fields or has invalid amounts", null);
            }
            return e;
        } catch (JsonProcessingException ex) {
            throw new InvalidEventException("round.settled is not valid JSON", ex);
        }
    }
}
