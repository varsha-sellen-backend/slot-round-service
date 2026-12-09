package com.slotsim.round;

public class IllegalStateTransitionException extends RuntimeException {

    public IllegalStateTransitionException(RoundState from, RoundState to) {
        super("Illegal round transition " + from + " -> " + to);
    }

    public IllegalStateTransitionException(String message) {
        super(message);
    }
}
