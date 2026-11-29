package com.tidewise.domain;

public enum FeePolicy {
    /** Traditional susu: the collector keeps one day's contribution per cycle. */
    ONE_DAY_PER_CYCLE,
    /** A percentage of what was saved in the cycle. */
    PERCENT
}
