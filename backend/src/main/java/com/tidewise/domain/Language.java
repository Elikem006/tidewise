package com.tidewise.domain;

/** The language a trader or wallet user gets her SMS and voice prompts in. EN is the default for everyone. */
public enum Language {
    EN,
    /** Dagbani, the main language of Tamale's markets. Texts are placeholders until a native speaker translates them. */
    DAG,
    /** Twi. Like Dagbani, every text and recording must come from a native speaker; until then, English. */
    TWI
}
