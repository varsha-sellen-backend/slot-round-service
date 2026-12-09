package com.slotsim.round;

import java.time.Instant;
import java.util.UUID;

public record Round(
        UUID id,
        String playerId,
        String gameId,
        long betMinor,
        Long winMinor,
        RoundState state,
        Instant createdAt,
        Instant updatedAt) {
}
