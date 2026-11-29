package com.tidewise.domain;

public enum CycleStatus {
    /** Collecting contributions now. */
    OPEN,
    /** Cycle end date has passed; waiting for the collector to pay the trader out. */
    DUE,
    /** Paid out; closed for good and part of the trader's history. */
    PAID_OUT
}
