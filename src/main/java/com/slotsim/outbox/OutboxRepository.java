package com.slotsim.outbox;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
public class OutboxRepository {

    public record OutboxRow(UUID id, UUID aggregateId, String type, String payload) {
    }

    private final JdbcClient jdbc;
    private final ObjectMapper json;
    private final Clock clock;

    public OutboxRepository(JdbcClient jdbc, ObjectMapper json, Clock clock) {
        this.jdbc = jdbc;
        this.json = json;
        this.clock = clock;
    }

    /** Must be called in the same transaction as the SETTLED transition. That is the whole point. */
    public void addRoundSettled(UUID roundId, String playerId, String gameId, long bet, long win) {
        Instant now = clock.instant();
        RoundSettledEvent event = new RoundSettledEvent(UUID.randomUUID(), roundId, playerId, gameId, bet, win, now);
        jdbc.sql("""
                INSERT INTO outbox_events (id, aggregate_id, event_type, payload, created_at)
                VALUES (:id, :agg, :type, CAST(:payload AS jsonb), :now)
                """)
                .param("id", event.eventId())
                .param("agg", roundId)
                .param("type", RoundSettledEvent.TYPE)
                .param("payload", write(event))
                .param("now", Timestamp.from(now))
                .update();
    }

    /** Locks a batch; SKIP LOCKED lets several relay instances run side by side. */
    public List<OutboxRow> lockUnpublished(int limit) {
        return jdbc.sql("""
                SELECT id, aggregate_id, event_type, payload::text AS payload FROM outbox_events
                WHERE published_at IS NULL ORDER BY created_at LIMIT :limit
                FOR UPDATE SKIP LOCKED
                """)
                .param("limit", limit)
                .query((rs, i) -> new OutboxRow(rs.getObject("id", UUID.class), rs.getObject("aggregate_id", UUID.class),
                        rs.getString("event_type"), rs.getString("payload")))
                .list();
    }

    public void markPublished(UUID id) {
        jdbc.sql("UPDATE outbox_events SET published_at = :now, attempts = attempts + 1, last_error = NULL WHERE id = :id")
                .param("now", Timestamp.from(clock.instant())).param("id", id).update();
    }

    public void markFailed(UUID id, String error) {
        jdbc.sql("UPDATE outbox_events SET attempts = attempts + 1, last_error = :err WHERE id = :id")
                .param("err", error).param("id", id).update();
    }

    public long countUnpublished() {
        return jdbc.sql("SELECT count(*) FROM outbox_events WHERE published_at IS NULL").query(Long.class).single();
    }

    public long countFor(UUID roundId) {
        return jdbc.sql("SELECT count(*) FROM outbox_events WHERE aggregate_id = :id").param("id", roundId)
                .query(Long.class).single();
    }

    private String write(Object o) {
        try {
            return json.writeValueAsString(o);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException(e);
        }
    }
}
