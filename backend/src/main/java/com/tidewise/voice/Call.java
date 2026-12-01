package com.tidewise.voice;

import java.math.BigDecimal;
import java.time.Instant;

/**
 * One call in progress, held in memory (a prototype: a restart drops calls in progress).
 * It never holds a PIN: the digits go straight from the request to the wallet's check.
 */
final class Call {

    enum IncomingReason { CALLBACK, CASHOUT_APPROVAL, RECEIVED, HELPER_ALERT }

    final String id;
    /** E.164 */
    final String phone;

    CallState state;
    String lang = "en";
    boolean ended;
    Instant lastActivity;

    /** Set while ringing (she flashed, or an agent asked for a cash-out). */
    IncomingReason incomingReason;
    Instant ringExpiresAt;

    /** Consecutive silences in the current prompt; any key press resets it. */
    int timeouts;
    /** The stepId of the last Step sent; input or a timeout for any other id is stale. */
    int stepId;
    /** Wrong keys in a row on the current prompt; the third adds the help. */
    int wrongKeys;
    /**
     * True after a typed entry was sent automatically at its last digit (no #). The prompt said "then press hash",
     * so a lone # may follow: it belongs to the entry just sent, not to the next prompt, and is ignored once.
     */
    boolean strayHash;
    /** Keypad practice: which lesson, and wrong tries on it. */
    int lesson;
    int practiceWrong;
    /** The last step without any one-off feedback ("Sorry, that key..."), for 9 = repeat and for timeouts. */
    Step repeatable;

    /** Set on a trusted-contact alert call: what to tell them. */
    com.tidewise.wallet.TrustedContactAlertEvent helperAlert;

    /** Set on a cash-out approval call. */
    Long cashoutId;
    /** What the PIN step approves. VIEW opens balance and history for the rest of the call. */
    enum PinFor { SEND, CASHOUT, VIEW, CONSENT }
    PinFor pinFor = PinFor.SEND;
    /** Where a VIEW PIN leads once it is right. */
    CallState viewTarget;
    /** True once she has typed a correct PIN in this call. Balance and history need it; money needs it every time. */
    boolean pinVerified;

    /** Her first call (the language was chosen in it), a call we rang, or already asked: no data-sharing question. */
    boolean noDataOffer;
    /** The sharing level she picked, waiting for her PIN. */
    com.tidewise.wallet.ConsentEvent.Level consentChoice;

    // Send in progress
    String sendTo;
    String sendToName;
    String sendToPlace;
    BigDecimal sendAmount;
    /** The send held in this call, if any. */
    Long heldTransferId;

    Call(String id, String phone, Instant now) {
        this.id = id;
        this.phone = phone;
        this.lastActivity = now;
    }

    void clearSend() {
        sendTo = null;
        sendToName = null;
        sendToPlace = null;
        sendAmount = null;
    }
}
