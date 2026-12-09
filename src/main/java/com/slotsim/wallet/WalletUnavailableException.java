package com.slotsim.wallet;

/**
 * The wallet call failed for a technical reason (timeout, 5xx, connection reset). The caller does not know
 * whether the operation was applied, so it must retry with the same reference or cancel it.
 */
public class WalletUnavailableException extends RuntimeException {

    public WalletUnavailableException(String message) {
        super(message);
    }
}
