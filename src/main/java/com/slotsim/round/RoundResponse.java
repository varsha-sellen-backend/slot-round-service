package com.slotsim.round;

import com.slotsim.engine.SpinOutcome;
import java.util.List;
import java.util.UUID;

public record RoundResponse(
        UUID roundId,
        String playerId,
        String gameId,
        long bet,
        long win,
        RoundState state,
        boolean reconciliationPending,
        List<List<String>> grid,
        List<SpinOutcome.LineWin> lineWins) {

    static RoundResponse from(Round round, SpinOutcome outcome) {
        return new RoundResponse(round.id(), round.playerId(), round.gameId(), round.betMinor(),
                round.winMinor() == null ? 0 : round.winMinor(), round.state(),
                round.needsReconciliation(),
                outcome == null ? List.of() : outcome.grid(),
                outcome == null ? List.of() : outcome.lineWins());
    }
}
