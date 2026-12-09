package com.slotsim.analytics;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
public class HourlyStatsRepository {

    public record HourlyStats(String gameId, Instant hourStart, long rounds, long totalBet, long totalWin) {
    }

    private final JdbcClient jdbc;
    private final Clock clock;

    public HourlyStatsRepository(JdbcClient jdbc, Clock clock) {
        this.jdbc = jdbc;
        this.clock = clock;
    }

    /** Returns false if this event was already processed. */
    public boolean markProcessed(UUID eventId) {
        return jdbc.sql("INSERT INTO processed_events (event_id, processed_at) VALUES (:id, :now) ON CONFLICT DO NOTHING")
                .param("id", eventId).param("now", Timestamp.from(clock.instant())).update() == 1;
    }

    public void add(String gameId, Instant settledAt, long bet, long win) {
        Instant hour = settledAt.truncatedTo(ChronoUnit.HOURS);
        jdbc.sql("""
                INSERT INTO game_hourly_stats (game_id, hour_start, rounds, total_bet_minor, total_win_minor)
                VALUES (:game, :hour, 1, :bet, :win)
                ON CONFLICT (game_id, hour_start) DO UPDATE SET
                    rounds = game_hourly_stats.rounds + 1,
                    total_bet_minor = game_hourly_stats.total_bet_minor + :bet,
                    total_win_minor = game_hourly_stats.total_win_minor + :win
                """)
                .param("game", gameId).param("hour", Timestamp.from(hour)).param("bet", bet).param("win", win)
                .update();
    }

    public Optional<HourlyStats> find(String gameId, Instant hourStart) {
        return jdbc.sql("SELECT * FROM game_hourly_stats WHERE game_id = :g AND hour_start = :h")
                .param("g", gameId).param("h", Timestamp.from(hourStart))
                .query((rs, i) -> new HourlyStats(rs.getString("game_id"), rs.getTimestamp("hour_start").toInstant(),
                        rs.getLong("rounds"), rs.getLong("total_bet_minor"), rs.getLong("total_win_minor")))
                .optional();
    }

    public java.util.List<HourlyStats> forGame(String gameId) {
        return jdbc.sql("SELECT * FROM game_hourly_stats WHERE game_id = :g ORDER BY hour_start")
                .param("g", gameId)
                .query((rs, i) -> new HourlyStats(rs.getString("game_id"), rs.getTimestamp("hour_start").toInstant(),
                        rs.getLong("rounds"), rs.getLong("total_bet_minor"), rs.getLong("total_win_minor")))
                .list();
    }
}
