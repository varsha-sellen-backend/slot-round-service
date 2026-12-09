package com.slotsim.round;

import java.util.UUID;

public record RoundResponse(
        UUID roundId,
        String playerId,
        String gameId,
        long bet,
        long win,
        RoundState state) {

    static RoundResponse from(Round round) {
        return new RoundResponse(round.id(), round.playerId(), round.gameId(), round.betMinor(),
                round.winMinor() == null ? 0 : round.winMinor(), round.state());
    }
}
