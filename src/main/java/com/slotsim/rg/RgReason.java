package com.slotsim.rg;

/** Reason codes returned to the game client when a bet is refused for responsible gaming. */
public enum RgReason {
    DAILY_LOSS_LIMIT_REACHED,
    SESSION_TIME_LIMIT_REACHED,
    SELF_EXCLUDED
}
