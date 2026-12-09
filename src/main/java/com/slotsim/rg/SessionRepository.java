package com.slotsim.rg;

import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** A session starts at the first bet and ends after a period with no accepted bets. */
@Repository
public class SessionRepository {

    private final JdbcClient jdbc;

    public SessionRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /** Start of the current session, or now if the previous one has gone idle (or there was none). */
    public Instant currentSessionStart(String playerId, Instant now, Duration idleTimeout) {
        return jdbc.sql("SELECT started_at, last_activity_at FROM player_sessions WHERE player_id = :p")
                .param("p", playerId)
                .query((rs, i) -> {
                    Instant last = rs.getTimestamp("last_activity_at").toInstant();
                    return last.plus(idleTimeout).isBefore(now) ? now : rs.getTimestamp("started_at").toInstant();
                })
                .optional()
                .orElse(now);
    }

    public void recordBet(String playerId, Instant sessionStart, Instant now) {
        jdbc.sql("""
                INSERT INTO player_sessions (player_id, started_at, last_activity_at) VALUES (:p, :start, :now)
                ON CONFLICT (player_id) DO UPDATE SET started_at = :start, last_activity_at = :now
                """)
                .param("p", playerId)
                .param("start", Timestamp.from(sessionStart))
                .param("now", Timestamp.from(now))
                .update();
    }
}
