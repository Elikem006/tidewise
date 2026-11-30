package com.tidewise.wallet;

import java.math.BigDecimal;

/**
 * A large send or cash-out from a wallet that has a trusted contact (a family member or helper). Published inside
 * the payment's transaction; the voice side rings the contact after it commits. The contact only ever hears who
 * moved how much to whom: never her balance, never her PIN.
 *
 * @param contactPhone  E.164 of the trusted contact (they may not have a TideWise wallet)
 * @param ownerName     her full name, e.g. "Zuweira Abdulai"
 * @param cashOut       true for a cash-out at an agent, false for a send (immediate or held)
 * @param counterparty  the receiver's full name, or the agent as "Kofi at Aboabo Market"
 */
public record TrustedContactAlertEvent(String contactPhone, String ownerName, boolean cashOut, BigDecimal amount,
                                       String counterparty) {}
