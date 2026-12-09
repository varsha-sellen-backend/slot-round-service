package com.slotsim.rg;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
public class LimitsRepository {

    private final JdbcClient jdbc;
    private final Clock clock;

    public LimitsRepository(JdbcClient jdbc, Clock clock) {
        this.jdbc = jdbc;
        this.clock = clock;
    }

    /**
     * Reads the player's limits and locks the row until the transaction ends. Bets for one player are
     * therefore checked one at a time, so two parallel bets cannot both slip under the loss limit.
     */
    public PlayerLimits lockForBet(String playerId) {
        ensureRow(playerId);
        return jdbc.sql("SELECT * FROM player_limits WHERE player_id = :p FOR UPDATE")
                .param("p", playerId).query(LimitsRepository::map).single();
    }

    public PlayerLimits get(String playerId) {
        return jdbc.sql("SELECT * FROM player_limits WHERE player_id = :p")
                .param("p", playerId).query(LimitsRepository::map).optional()
                .orElse(new PlayerLimits(playerId, null, null, null));
    }

    public void setDailyLossLimit(String playerId, Long limitMinor) {
        ensureRow(playerId);
        jdbc.sql("UPDATE player_limits SET daily_loss_limit_minor = :v, updated_at = :now WHERE player_id = :p")
                .param("v", limitMinor).param("now", now()).param("p", playerId).update();
    }

    public void setSessionTimeLimit(String playerId, Integer seconds) {
        ensureRow(playerId);
        jdbc.sql("UPDATE player_limits SET session_time_limit_seconds = :v, updated_at = :now WHERE player_id = :p")
                .param("v", seconds).param("now", now()).param("p", playerId).update();
    }

    public void setSelfExcludedUntil(String playerId, Instant until) {
        ensureRow(playerId);
        jdbc.sql("UPDATE player_limits SET self_excluded_until = :v, updated_at = :now WHERE player_id = :p")
                .param("v", Timestamp.from(until)).param("now", now()).param("p", playerId).update();
    }

    /**
     * Net loss today: bets minus wins of every round that has not been cancelled. A round without a stored
     * win yet counts its whole bet as lost, the cautious reading.
     */
    public long netLossSince(String playerId, Instant from) {
        return jdbc.sql("""
                SELECT COALESCE(SUM(bet_minor - COALESCE(win_minor, 0)), 0) FROM rounds
                WHERE player_id = :p AND created_at >= :from AND state IN ('STARTED', 'DEBITED', 'SETTLED')
                """)
                .param("p", playerId).param("from", Timestamp.from(from)).query(Long.class).single();
    }

    void ensureRow(String playerId) {
        jdbc.sql("INSERT INTO player_limits (player_id, updated_at) VALUES (:p, :now) ON CONFLICT DO NOTHING")
                .param("p", playerId).param("now", now()).update();
    }

    private Timestamp now() {
        return Timestamp.from(clock.instant());
    }

    private static PlayerLimits map(java.sql.ResultSet rs, int i) throws java.sql.SQLException {
        long loss = rs.getLong("daily_loss_limit_minor");
        Long lossLimit = rs.wasNull() ? null : loss;
        int session = rs.getInt("session_time_limit_seconds");
        Integer sessionLimit = rs.wasNull() ? null : session;
        Timestamp excluded = rs.getTimestamp("self_excluded_until");
        return new PlayerLimits(rs.getString("player_id"), lossLimit, sessionLimit,
                excluded == null ? null : excluded.toInstant());
    }
}
