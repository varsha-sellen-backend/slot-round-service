package com.slotsim.round;

/**
 * The exact HTTP answer for a round request. Stored verbatim against the Idempotency-Key so a retry
 * gets a byte-identical response.
 */
public record RoundResult(int httpStatus, String contentType, String body, boolean replayed) {

    public RoundResult asReplay() {
        return new RoundResult(httpStatus, contentType, body, true);
    }
}
