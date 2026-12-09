package com.slotsim.settlement;

public enum ReconciliationReason {
    /** The win is stored but the operator never confirmed the credit. */
    CREDIT_FAILED,
    /** The debit had to be cancelled but the operator never confirmed the rollback. */
    ROLLBACK_FAILED
}
