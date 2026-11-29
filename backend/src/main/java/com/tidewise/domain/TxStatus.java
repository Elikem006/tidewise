package com.tidewise.domain;

public enum TxStatus {
    /** MoMo request sent, waiting for the trader to approve on her phone. */
    PENDING,
    COMPLETED,
    FAILED
}
