package com.tidewise.voice;

/** Call states from docs/VOICE.md. RINGING and ENDED are bookkeeping states the phone never acts on. */
public enum CallState {
    RINGING,
    /** Her first call: English or Dagbani, before anything else. */
    LANGUAGE_FIRST,
    MAIN_MENU,
    BALANCE,
    SEND_NUMBER,
    SEND_AMOUNT,
    SEND_READBACK,
    /** A large send is waiting out its cooling-off time: 2 cancels it now. */
    SEND_HELD,
    CASHOUT_READBACK,
    PIN,
    PIN_LOCKED,
    HISTORY,
    LANGUAGE,
    DONE
}
