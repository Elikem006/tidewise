package com.tidewise.voice;

import com.tidewise.common.PhoneNumbers;
import com.tidewise.common.RealPhones;
import com.tidewise.common.TideWiseProperties;
import com.tidewise.common.TwilioProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class VoiceDialerConfig {

    private static final Logger log = LoggerFactory.getLogger(VoiceDialerConfig.class);

    /**
     * Outbound calls on a real line:
     * - VOICE_MODE=twilio with the Twilio account, number and PUBLIC_URL set;
     * - VOICE_MODE=africastalking with an AT API key (the same one as SMS) and an AT voice number.
     * A real line only ever rings phones listed in REAL_PHONES (sandbox AT only reaches AT's simulator, so it is
     * not guarded). Otherwise (the demo): no outbound calls, the browser phone polls for rings.
     */
    @Bean
    public VoiceDialer voiceDialer(VoiceProperties voice, TideWiseProperties props, TwilioProperties twilio,
                                   RealPhones realPhones) {
        if (voice.twilio()) {
            if (twilio.configured() && !voice.publicUrl().isBlank()) {
                log.info("Voice: Twilio, outbound calls only to the {} phone(s) in REAL_PHONES", realPhones.size());
                return guarded(new TwilioVoiceDialer(twilio.accountSid(), twilio.authToken(), twilio.number(),
                        voice.publicUrl()), realPhones);
            }
            log.warn("Voice: VOICE_MODE=twilio but TWILIO_ACCOUNT_SID, TWILIO_AUTH_TOKEN, TWILIO_NUMBER or PUBLIC_URL is missing: no outbound calls");
            return phone -> { };
        }
        TideWiseProperties.Sms sms = props.sms();
        boolean keys = sms != null && sms.atApiKey() != null && !sms.atApiKey().isBlank();
        if (voice.africasTalking() && keys && !voice.atNumber().isBlank()) {
            log.info("Voice: Africa's Talking ({}), outbound calls from {}", sms.sandbox() ? "sandbox" : "live", voice.atNumber());
            VoiceDialer at = new AfricasTalkingVoiceDialer(sms.atUsername(), sms.atApiKey(), voice.atNumber(), sms.sandbox());
            return sms.sandbox() ? at : guarded(at, realPhones);
        }
        if (voice.africasTalking()) {
            log.warn("Voice: VOICE_MODE=africastalking but AT_API_KEY or VOICE_AT_NUMBER is missing: no outbound calls");
        } else {
            log.info("Voice: browser phone (rings are polled, no outbound calls)");
        }
        return phone -> { };
    }

    /** Rings the real phone that stands for this sample number; anyone else is never called. */
    static VoiceDialer guarded(VoiceDialer line, RealPhones realPhones) {
        return phone -> realPhones.toReal(phone).ifPresentOrElse(line::dial,
                () -> log.info("Voice: not calling {}: not in REAL_PHONES", PhoneNumbers.mask(phone)));
    }
}
