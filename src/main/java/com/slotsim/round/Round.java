package com.slotsim.round;

import java.time.Instant;
import java.util.UUID;

/** One row of the rounds table. outcomeJson is the stored SpinOutcome, null until the spin ran. */
public record Round(
        UUID id,
        String playerId,
        String gameId,
        long betMinor,
        Long winMinor,
        RoundState state,
        long seed,
        String paytableVersion,
        String outcomeJson,
        boolean needsReconciliation,
        String reconciliationReason,
        Instant createdAt,
        Instant updatedAt) {
}
