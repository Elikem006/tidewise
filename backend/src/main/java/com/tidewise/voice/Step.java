package com.tidewise.voice;

import com.fasterxml.jackson.annotation.JsonInclude;

import java.util.List;

/**
 * One step of a call (docs/VOICE.md): what to play, what keys to collect, whether to hang up.
 * Every voice endpoint returns this. It never contains a PIN or any digit she typed for one.
 *
 * @param state  a {@link CallState} name
 * @param lang   "en", "dag" or "twi": which recording folder the phone tries first
 * @param say    played in order
 * @param input  null when nothing is collected
 * @param end    true: play {@code say}, then hang up
 * @param stepId new on every response. The phone sends it back with /input and /timeout; an older one is
 *               rejected (409 STALE_STEP), so a repeated key press or a late timeout can't act on the next prompt.
 */
public record Step(String callId, String state, String lang, List<Say> say, Input input, boolean end, int stepId) {

    /** A step before it is sent: {@link VoiceFlowService} stamps the stepId on the way out. */
    public Step(String callId, String state, String lang, List<Say> say, Input input, boolean end) {
        this(callId, state, lang, say, input, end, 0);
    }

    Step withStepId(int id) {
        return new Step(callId, state, lang, say, input, end, id);
    }

    /**
     * One prompt. The phone plays {@code /voice/{lang}/{key}.mp3} if it exists, else speaks {@code text}.
     * {@code parts} is only present when the prompt has {placeholders}: recordings are split around them
     * ({@code send.readback.1}, then the spoken value as text, then {@code send.readback.2}, ...).
     */
    public record Say(String key, String text, @JsonInclude(JsonInclude.Include.NON_NULL) List<Part> parts) {}

    /**
     * A recorded piece ({@code key} set) or a filled-in value to speak ({@code key} null).
     * {@code amount} is set on money values ("280.00"), so the phone can play recorded number clips
     * (e.g. Dagbani "280" + "cedis") instead of speaking the English {@code text}. {@code notes} is set on a
     * cash-out's note breakdown ([{note:50,count:2}, ...]) for the same reason.
     */
    public record Part(String key, String text, @JsonInclude(JsonInclude.Include.NON_NULL) String amount,
                       @JsonInclude(JsonInclude.Include.NON_NULL) List<com.tidewise.wallet.CashNotes.NoteCount> notes) {
        public Part(String key, String text) { this(key, text, null, null); }
        public Part(String key, String text, String amount) { this(key, text, amount, null); }
    }

    /**
     * @param secret      true for the PIN: the phone beeps per key and never speaks or shows the digits
     * @param finishOnKey "#" while typing (a number, amount or PIN); null means submit as soon as maxDigits are pressed.
     *                    The phone always sends "*" at once, whatever the state: the backend repeats the prompt.
     */
    public record Input(int maxDigits, int timeoutSec, boolean secret, String finishOnKey) {
        /** Generous on purpose (FIN-B: USSD times out too fast). */
        static final int MENU_TIMEOUT = 15;
        static final int TYPING_TIMEOUT = 20;

        static Input menu() { return new Input(1, MENU_TIMEOUT, false, null); }
        static Input phoneNumber() { return new Input(10, TYPING_TIMEOUT, false, "#"); }
        static Input amount() { return new Input(5, TYPING_TIMEOUT, false, "#"); }
        /** A short wait: silence means "skip". */
        /** As long as a menu: a first-time caller needs time to find a key (8 s ran out in the Wednesday click-through). */
        static Input offer() { return new Input(1, MENU_TIMEOUT, false, null); }
        /** Sent after 4 digits; # alone cancels. */
        static Input pin() { return new Input(4, TYPING_TIMEOUT, true, "#"); }
    }
}
