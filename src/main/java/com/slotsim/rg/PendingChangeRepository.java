package com.slotsim.rg;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
public class PendingChangeRepository {

    public record PendingChange(LimitType type, long newValue, Instant requestedAt, Instant effectiveAt) {
    }

    private final JdbcClient jdbc;

    public PendingChangeRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /** One pending change per limit type: a new request replaces the old one and restarts the cooling period. */
    public void upsert(String playerId, LimitType type, long newValue, Instant requestedAt, Instant effectiveAt) {
        jdbc.sql("""
                INSERT INTO pending_limit_changes (player_id, limit_type, new_value, requested_at, effective_at)
                VALUES (:p, :t, :v, :req, :eff)
                ON CONFLICT (player_id, limit_type)
                DO UPDATE SET new_value = :v, requested_at = :req, effective_at = :eff
                """)
                .param("p", playerId).param("t", type.name()).param("v", newValue)
                .param("req", Timestamp.from(requestedAt)).param("eff", Timestamp.from(effectiveAt))
                .update();
    }

    public void delete(String playerId, LimitType type) {
        jdbc.sql("DELETE FROM pending_limit_changes WHERE player_id = :p AND limit_type = :t")
                .param("p", playerId).param("t", type.name()).update();
    }

    public List<PendingChange> forPlayer(String playerId) {
        return jdbc.sql("SELECT * FROM pending_limit_changes WHERE player_id = :p ORDER BY limit_type")
                .param("p", playerId)
                .query((rs, i) -> new PendingChange(LimitType.valueOf(rs.getString("limit_type")),
                        rs.getLong("new_value"), rs.getTimestamp("requested_at").toInstant(),
                        rs.getTimestamp("effective_at").toInstant()))
                .list();
    }
}
