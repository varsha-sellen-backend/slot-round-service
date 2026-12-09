package com.slotsim.round;

import java.util.EnumSet;
import java.util.Set;

/**
 * STARTED -> DEBITED -> SETTLED is the happy path.
 * STARTED -> FAILED when the debit was refused or the wallet was unreachable (no money taken).
 * DEBITED -> ROLLED_BACK when something failed after the debit and the debit was cancelled.
 * SETTLED, ROLLED_BACK and FAILED are terminal.
 */
public enum RoundState {
    STARTED,
    DEBITED,
    SETTLED,
    ROLLED_BACK,
    FAILED;

    public Set<RoundState> allowedNext() {
        return switch (this) {
            case STARTED -> EnumSet.of(DEBITED, FAILED);
            case DEBITED -> EnumSet.of(SETTLED, ROLLED_BACK);
            case SETTLED, ROLLED_BACK, FAILED -> EnumSet.noneOf(RoundState.class);
        };
    }

    public boolean canMoveTo(RoundState next) {
        return allowedNext().contains(next);
    }

    public boolean isTerminal() {
        return allowedNext().isEmpty();
    }

    /** Throws if the transition is not in the table. */
    public void checkTransition(RoundState next) {
        if (!canMoveTo(next)) {
            throw new IllegalStateTransitionException(this, next);
        }
    }
}
