package com.slotsim.round;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;

/** Bet is in integer minor units (cents). Never floating point. */
public record PlaceBetRequest(
        @NotBlank @Size(max = 64) String playerId,
        @NotBlank @Size(max = 64) String gameId,
        @Positive long bet) {

    /** Stable hash of the request, used to detect a reused Idempotency-Key with a different body. */
    public String fingerprint() {
        String canonical = playerId + "|" + gameId + "|" + bet;
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(canonical.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
