package com.slotsim.round;

import java.sql.Timestamp;
import java.time.Clock;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
public class IdempotencyRepository {

    public enum Status { IN_PROGRESS, COMPLETED }

    public record Entry(String requestHash, UUID roundId, Status status, RoundResult result) {
    }

    /** claimed == true means this caller owns the key and must do the work. */
    public record Claim(boolean claimed, Entry existing) {
    }

    private final JdbcClient jdbc;
    private final Clock clock;

    public IdempotencyRepository(JdbcClient jdbc, Clock clock) {
        this.jdbc = jdbc;
        this.clock = clock;
    }

    /**
     * Atomically claims (playerId, key). The primary key makes this safe under concurrency:
     * exactly one caller inserts, every other caller reads the existing row.
     */
    public Claim claim(String playerId, String key, String requestHash, UUID roundId) {
        int inserted = jdbc.sql("""
                INSERT INTO idempotency_keys (player_id, idem_key, request_hash, round_id, status, created_at)
                VALUES (:player, :key, :hash, :round, 'IN_PROGRESS', :now)
                ON CONFLICT (player_id, idem_key) DO NOTHING
                """)
                .param("player", playerId)
                .param("key", key)
                .param("hash", requestHash)
                .param("round", roundId)
                .param("now", Timestamp.from(clock.instant()))
                .update();
        if (inserted == 1) {
            return new Claim(true, null);
        }
        Entry existing = jdbc.sql("""
                SELECT request_hash, round_id, status, http_status, content_type, response_body
                FROM idempotency_keys WHERE player_id = :player AND idem_key = :key
                """)
                .param("player", playerId)
                .param("key", key)
                .query((rs, i) -> {
                    Status status = Status.valueOf(rs.getString("status"));
                    RoundResult result = status == Status.COMPLETED
                            ? new RoundResult(rs.getInt("http_status"), rs.getString("content_type"),
                                    rs.getString("response_body"), true)
                            : null;
                    return new Entry(rs.getString("request_hash"), rs.getObject("round_id", UUID.class), status, result);
                })
                .single();
        return new Claim(false, existing);
    }

    public void complete(String playerId, String key, RoundResult result) {
        jdbc.sql("""
                UPDATE idempotency_keys
                SET status = 'COMPLETED', http_status = :status, content_type = :type, response_body = :body
                WHERE player_id = :player AND idem_key = :key
                """)
                .param("status", result.httpStatus())
                .param("type", result.contentType())
                .param("body", result.body())
                .param("player", playerId)
                .param("key", key)
                .update();
    }
}
