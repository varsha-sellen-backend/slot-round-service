package com.slotsim.round;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
public class RoundRepository {

    private final JdbcClient jdbc;
    private final Clock clock;

    public RoundRepository(JdbcClient jdbc, Clock clock) {
        this.jdbc = jdbc;
        this.clock = clock;
    }

    public void insertStarted(UUID id, PlaceBetRequest request, long seed, String paytableVersion) {
        Timestamp now = Timestamp.from(clock.instant());
        jdbc.sql("""
                INSERT INTO rounds (id, player_id, game_id, bet_minor, state, seed, paytable_version, created_at, updated_at)
                VALUES (:id, :player, :game, :bet, :state, :seed, :version, :now, :now)
                """)
                .param("seed", seed)
                .param("version", paytableVersion)
                .param("id", id)
                .param("player", request.playerId())
                .param("game", request.gameId())
                .param("bet", request.bet())
                .param("state", RoundState.STARTED.name())
                .param("now", now)
                .update();
    }

    /**
     * Moves a round from expected to next. Rejects transitions that are not in the state table, and
     * rejects the change if another writer moved the round first (compare-and-set on the state column).
     * Every accepted change is written to round_transitions. Call inside a transaction.
     */
    public void transition(UUID id, RoundState expected, RoundState next) {
        expected.checkTransition(next);
        Timestamp now = Timestamp.from(clock.instant());
        int updated = jdbc.sql("UPDATE rounds SET state = :next, updated_at = :now WHERE id = :id AND state = :expected")
                .param("next", next.name())
                .param("now", now)
                .param("id", id)
                .param("expected", expected.name())
                .update();
        if (updated != 1) {
            RoundState actual = findById(id).map(Round::state).orElse(null);
            throw new IllegalStateTransitionException(
                    "Round " + id + " expected " + expected + " but was " + actual + ", cannot move to " + next);
        }
        jdbc.sql("INSERT INTO round_transitions (round_id, from_state, to_state, at) VALUES (:id, :from, :to, :at)")
                .param("id", id)
                .param("from", expected.name())
                .param("to", next.name())
                .param("at", now)
                .update();
    }

    public java.util.List<String> transitionsOf(UUID id) {
        return jdbc.sql("SELECT from_state || '->' || to_state FROM round_transitions WHERE round_id = :id ORDER BY id")
                .param("id", id)
                .query(String.class)
                .list();
    }

    public void deleteStarted(UUID id) {
        jdbc.sql("DELETE FROM rounds WHERE id = :id AND state = 'STARTED'").param("id", id).update();
    }

    public void storeOutcome(UUID id, long winMinor, String outcomeJson) {
        jdbc.sql("UPDATE rounds SET win_minor = :win, outcome = CAST(:outcome AS jsonb), updated_at = :now WHERE id = :id")
                .param("win", winMinor)
                .param("outcome", outcomeJson)
                .param("now", Timestamp.from(clock.instant()))
                .param("id", id)
                .update();
    }

    public void flagForReconciliation(UUID id, String reason) {
        jdbc.sql("UPDATE rounds SET needs_reconciliation = TRUE, reconciliation_reason = :reason, updated_at = :now WHERE id = :id")
                .param("reason", reason)
                .param("now", Timestamp.from(clock.instant()))
                .param("id", id)
                .update();
    }

    public void clearReconciliation(UUID id) {
        jdbc.sql("UPDATE rounds SET needs_reconciliation = FALSE, reconciliation_reason = NULL, updated_at = :now WHERE id = :id")
                .param("now", Timestamp.from(clock.instant()))
                .param("id", id)
                .update();
    }

    public long countNeedingReconciliation() {
        return jdbc.sql("SELECT count(*) FROM rounds WHERE needs_reconciliation").query(Long.class).single();
    }

    public java.util.List<Round> findNeedingReconciliation(int limit) {
        return jdbc.sql("SELECT * FROM rounds WHERE needs_reconciliation ORDER BY updated_at LIMIT :limit")
                .param("limit", limit)
                .query(RoundRepository::map)
                .list();
    }

    public Optional<Round> findById(UUID id) {
        return jdbc.sql("SELECT * FROM rounds WHERE id = :id").param("id", id).query(RoundRepository::map).optional();
    }

    /** Newest first. id breaks ties so pages are stable when two rounds share a timestamp. */
    public java.util.List<Round> findPageForPlayer(String playerId, int page, int size) {
        return jdbc.sql("""
                SELECT * FROM rounds WHERE player_id = :p
                ORDER BY created_at DESC, id DESC
                LIMIT :size OFFSET :offset
                """)
                .param("p", playerId)
                .param("size", size)
                .param("offset", (long) page * size)
                .query(RoundRepository::map)
                .list();
    }

    public int countForPlayer(String playerId) {
        return jdbc.sql("SELECT count(*) FROM rounds WHERE player_id = :p").param("p", playerId).query(Integer.class).single();
    }

    static Round map(ResultSet rs, int row) throws SQLException {
        long win = rs.getLong("win_minor");
        return new Round(
                rs.getObject("id", UUID.class),
                rs.getString("player_id"),
                rs.getString("game_id"),
                rs.getLong("bet_minor"),
                rs.wasNull() ? null : win,
                RoundState.valueOf(rs.getString("state")),
                rs.getLong("seed"),
                rs.getString("paytable_version"),
                rs.getString("outcome"),
                rs.getBoolean("needs_reconciliation"),
                rs.getString("reconciliation_reason"),
                toInstant(rs.getTimestamp("created_at")),
                toInstant(rs.getTimestamp("updated_at")));
    }

    private static Instant toInstant(Timestamp ts) {
        return ts == null ? null : ts.toInstant();
    }
}
