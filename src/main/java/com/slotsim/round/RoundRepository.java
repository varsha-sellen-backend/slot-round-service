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

    public void insertStarted(UUID id, PlaceBetRequest request) {
        Timestamp now = Timestamp.from(clock.instant());
        jdbc.sql("""
                INSERT INTO rounds (id, player_id, game_id, bet_minor, state, created_at, updated_at)
                VALUES (:id, :player, :game, :bet, :state, :now, :now)
                """)
                .param("id", id)
                .param("player", request.playerId())
                .param("game", request.gameId())
                .param("bet", request.bet())
                .param("state", RoundState.STARTED.name())
                .param("now", now)
                .update();
    }

    /** Compare-and-set state change. Returns false if the round was not in the expected state. */
    public boolean changeState(UUID id, RoundState expected, RoundState next) {
        return jdbc.sql("UPDATE rounds SET state = :next, updated_at = :now WHERE id = :id AND state = :expected")
                .param("next", next.name())
                .param("now", Timestamp.from(clock.instant()))
                .param("id", id)
                .param("expected", expected.name())
                .update() == 1;
    }

    public void deleteStarted(UUID id) {
        jdbc.sql("DELETE FROM rounds WHERE id = :id AND state = 'STARTED'").param("id", id).update();
    }

    public void setWin(UUID id, long winMinor) {
        jdbc.sql("UPDATE rounds SET win_minor = :win, updated_at = :now WHERE id = :id")
                .param("win", winMinor)
                .param("now", Timestamp.from(clock.instant()))
                .param("id", id)
                .update();
    }

    public Optional<Round> findById(UUID id) {
        return jdbc.sql("SELECT * FROM rounds WHERE id = :id").param("id", id).query(RoundRepository::map).optional();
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
                toInstant(rs.getTimestamp("created_at")),
                toInstant(rs.getTimestamp("updated_at")));
    }

    private static Instant toInstant(Timestamp ts) {
        return ts == null ? null : ts.toInstant();
    }
}
