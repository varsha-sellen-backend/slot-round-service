package com.slotsim.rg;

import java.time.Instant;

/** The limits in force now. Null means no limit. */
public record PlayerLimits(String playerId, Long dailyLossLimitMinor, Integer sessionTimeLimitSeconds,
                           Instant selfExcludedUntil) {
}
