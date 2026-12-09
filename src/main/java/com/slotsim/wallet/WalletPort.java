package com.slotsim.wallet;

/**
 * The operator's wallet, seen from the round service. Every call carries a transaction reference that the
 * operator uses to de-duplicate: calling twice with the same reference has the effect of calling once.
 * Amounts are integer minor units.
 */
public interface WalletPort {

    /** Takes the bet. Throws {@link InsufficientFundsException} if the balance is too low. */
    void debit(String playerId, long amountMinor, String transactionRef);

    /** Pays a win. */
    void credit(String playerId, long amountMinor, String transactionRef);

    /**
     * Cancels an earlier debit identified by its reference. Rolling back a debit that never arrived is a
     * successful no-op, and the operator then refuses that debit if it arrives late.
     */
    void rollback(String playerId, String debitTransactionRef);

    long balance(String playerId);
}
