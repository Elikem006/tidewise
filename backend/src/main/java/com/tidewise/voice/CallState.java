package com.tidewise.voice;

/** Call states from docs/VOICE.md. RINGING and ENDED are bookkeeping states the phone never acts on. */
public enum CallState {
    RINGING,
    /** Her first call: English or Dagbani, before anything else. */
    LANGUAGE_FIRST,
    /** Her first call, after the language: "press any key to practise the keypad, or wait to skip". */
    PRACTICE_OFFER,
    /** Keypad practice: no money, no PIN. Every key, even * 0 #, is a lesson answer. */
    PRACTICE,
    MAIN_MENU,
    BALANCE,
    SEND_NUMBER,
    SEND_AMOUNT,
    SEND_READBACK,
    /** A large send is waiting out its cooling-off time: 2 cancels it now. */
    SEND_HELD,
    /** She answered the call that rang because money arrived: who sent how much. */
    RECEIVE_ALERT,
    /** Her trusted contact answered a safety alert: who moved how much, to whom. */
    HELPER_ALERT,
    CASHOUT_READBACK,
    PIN,
    PIN_LOCKED,
    HISTORY,
    LANGUAGE,
    /** Asked once after her first send: may TideWise keep data to improve? Silence, 2 or # mean no. */
    DATA_OFFER,
    /** What is kept, then 1 both, 2 key presses only, 3 no. A yes goes to the PIN. */
    DATA_DETAIL,
    /** Main menu 8: what she shares now, and 1 to stop (no PIN) or to hear about sharing. */
    DATA_SETTINGS,
    DONE
}
