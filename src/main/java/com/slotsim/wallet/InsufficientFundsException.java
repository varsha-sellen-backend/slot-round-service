package com.slotsim.wallet;

public class InsufficientFundsException extends RuntimeException {

    private final long balanceMinor;
    private final long requestedMinor;

    public InsufficientFundsException(long balanceMinor, long requestedMinor) {
        super("Balance " + balanceMinor + " is lower than bet " + requestedMinor);
        this.balanceMinor = balanceMinor;
        this.requestedMinor = requestedMinor;
    }

    public long balanceMinor() {
        return balanceMinor;
    }

    public long requestedMinor() {
        return requestedMinor;
    }
}
