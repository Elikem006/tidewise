package com.tidewise.voice;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Voice line settings (prefix "tidewise.voice").
 *
 * @param mode       "browser" (the stage demo: the browser phone polls for rings), "africastalking" or "twilio"
 *                   (a real phone line: the provider calls our webhook, and rings become outbound calls)
 * @param atNumber   the Africa's Talking voice number, the caller id for outbound calls (e.g. +233302xxxxxx)
 * @param publicUrl  the address Africa's Talking reaches us at (e.g. https://tidewise.onrender.com); callback and
 *                   recording URLs in the XML are built from it. Blank: taken from the incoming request.
 * @param promptsFile the voice lane's wording file (see {@link Prompts}); blank = built-in English only
 */
@ConfigurationProperties(prefix = "tidewise.voice")
public record VoiceProperties(
        @DefaultValue("browser") String mode,
        @DefaultValue("") String atNumber,
        @DefaultValue("") String publicUrl,
        @DefaultValue(Prompts.FILE) String promptsFile
) {
    public boolean africasTalking() {
        return "africastalking".equalsIgnoreCase(mode);
    }

    /** "twilio": a real phone line through Twilio (see TwilioVoiceController and docs/REAL-PHONE.md). */
    public boolean twilio() {
        return "twilio".equalsIgnoreCase(mode);
    }
}
