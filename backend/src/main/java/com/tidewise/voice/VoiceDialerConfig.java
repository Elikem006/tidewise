package com.tidewise.voice;

import com.tidewise.common.TideWiseProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class VoiceDialerConfig {

    private static final Logger log = LoggerFactory.getLogger(VoiceDialerConfig.class);

    /**
     * Africa's Talking outbound calls only when VOICE_MODE=africastalking, an AT API key (the same one as SMS) and an
     * AT voice number are all set. Otherwise (the demo): no outbound calls, the browser phone polls for rings.
     */
    @Bean
    public VoiceDialer voiceDialer(VoiceProperties voice, TideWiseProperties props) {
        TideWiseProperties.Sms sms = props.sms();
        boolean keys = sms != null && sms.atApiKey() != null && !sms.atApiKey().isBlank();
        if (voice.africasTalking() && keys && !voice.atNumber().isBlank()) {
            log.info("Voice: Africa's Talking ({}), outbound calls from {}", sms.sandbox() ? "sandbox" : "live", voice.atNumber());
            return new AfricasTalkingVoiceDialer(sms.atUsername(), sms.atApiKey(), voice.atNumber(), sms.sandbox());
        }
        if (voice.africasTalking()) {
            log.warn("Voice: VOICE_MODE=africastalking but AT_API_KEY or VOICE_AT_NUMBER is missing: no outbound calls");
        } else {
            log.info("Voice: browser phone (rings are polled, no outbound calls)");
        }
        return phone -> { };
    }
}
