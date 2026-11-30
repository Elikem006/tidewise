package com.tidewise.voice;

/** Call states from docs/VOICE.md. RINGING and ENDED are bookkeeping states the phone never acts on. */
public enum CallState {
    RINGING,
    MAIN_MENU,
    BALANCE,
    SEND_NUMBER,
    SEND_AMOUNT,
    SEND_READBACK,
    CASHOUT_READBACK,
    PIN,
    PIN_LOCKED,
    HISTORY,
    LANGUAGE,
    DONE
}
