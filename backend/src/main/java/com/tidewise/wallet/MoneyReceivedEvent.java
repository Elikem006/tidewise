package com.tidewise.wallet;

/**
 * Money has landed in a wallet (an immediate send, or a held send once released). Published inside the payment's
 * transaction; listeners act after it commits, so a payment that rolled back never rings anyone.
 * Keeps the wallet free of any dependency on the voice package.
 *
 * @param toPhone E.164 of the receiver
 */
public record MoneyReceivedEvent(String toPhone, Long txId) {}
