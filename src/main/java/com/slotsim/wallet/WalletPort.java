package com.slotsim.wallet;

/**
 * The operator's wallet, seen from the round service. Every call carries a transaction reference that the
 * operator uses to de-duplicate: calling twice with the same reference has the effect of calling once.
 */
public interface WalletPort {

    void debit(String playerId, long amountMinor, String transactionRef);
}
