package com.slotsim.outbox;

import java.time.Instant;
import java.util.UUID;

/** Payload of round.settled. Amounts in minor units. */
public record RoundSettledEvent(
        UUID eventId,
        UUID roundId,
        String playerId,
        String gameId,
        long bet,
        long win,
        Instant settledAt) {

    public static final String TYPE = "round.settled";
}
