package com.tidewise.common;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Twilio account (prefix "tidewise.twilio"), used by VOICE_MODE=twilio and SMS_MODE=twilio.
 * Set only in the local start script, outside the repo.
 *
 * @param accountSid TWILIO_ACCOUNT_SID
 * @param authToken  TWILIO_AUTH_TOKEN: signs Twilio's webhooks to us and authorises our calls to Twilio
 * @param number     TWILIO_NUMBER: our Twilio number, the caller id for calls and texts (e.g. +1...)
 */
@ConfigurationProperties(prefix = "tidewise.twilio")
public record TwilioProperties(
        @DefaultValue("") String accountSid,
        @DefaultValue("") String authToken,
        @DefaultValue("") String number
) {
    public boolean configured() {
        return !accountSid.isBlank() && !authToken.isBlank() && !number.isBlank();
    }

    /** Never print the token. */
    @Override
    public String toString() {
        return "TwilioProperties[accountSid=" + (accountSid.isBlank() ? "" : accountSid.substring(0, Math.min(6, accountSid.length())) + "…")
                + ", authToken=" + (authToken.isBlank() ? "" : "***") + ", number=" + (number.isBlank() ? "" : "set") + "]";
    }
}
