package com.tidewise.momo;

import java.math.BigDecimal;

/** Mobile money operations TideWise needs: collect a contribution, pay out a cycle. */
public interface MoMoGateway {

    enum Status { PENDING, SUCCESSFUL, FAILED }

    /** Ask the trader's wallet to pay (she approves with her MoMo PIN). Returns the reference id. */
    String requestToPay(String msisdn, BigDecimal amount, String note, String referenceId);

    Status paymentStatus(String referenceId);

    /** Send money to the trader's wallet. Returns the reference id. */
    String transfer(String msisdn, BigDecimal amount, String note, String referenceId);

    Status transferStatus(String referenceId);

    String mode();
}
