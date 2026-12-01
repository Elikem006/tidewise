package com.tidewise.sms;

import com.tidewise.common.AndroidSmsProperties;
import com.tidewise.common.PhoneNumbers;
import com.tidewise.common.RealPhones;
import com.tidewise.common.TideWiseProperties;
import com.tidewise.common.TwilioProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class SmsConfig {

    private static final Logger log = LoggerFactory.getLogger(SmsConfig.class);

    /**
     * "log" (the default): the demo outbox only. "android" (a spare phone's SIM), "twilio" or "africastalking" live:
     * real texts, but only to phones
     * listed in REAL_PHONES (the sample numbers may belong to real people); anyone else stays in the outbox.
     * Africa's Talking sandbox only reaches AT's simulator, so it is not guarded.
     */
    @Bean
    public SmsGateway smsGateway(TideWiseProperties props, TwilioProperties twilio, AndroidSmsProperties android,
                                 RealPhones realPhones) {
        TideWiseProperties.Sms s = props.sms();
        if (s != null && "android".equalsIgnoreCase(s.mode())) {
            if (android.configured()) {
                log.info("SMS: Android phone at {}, only to the {} phone(s) in REAL_PHONES", android.url(), realPhones.size());
                return guarded(new AndroidSmsGateway(android.url(), android.username(), android.password()), realPhones);
            }
            log.warn("SMS: SMS_MODE=android but ANDROID_SMS_URL, ANDROID_SMS_USER or ANDROID_SMS_PASSWORD is missing: the demo outbox only");
            return new LogOnlySmsGateway();
        }
        if (s != null && "twilio".equalsIgnoreCase(s.mode())) {
            if (twilio.configured()) {
                log.info("SMS: Twilio, only to the {} phone(s) in REAL_PHONES", realPhones.size());
                return guarded(new TwilioSmsGateway(twilio.accountSid(), twilio.authToken(), twilio.number()), realPhones);
            }
            log.warn("SMS: SMS_MODE=twilio but the Twilio account or number is missing: the demo outbox only");
            return new LogOnlySmsGateway();
        }
        if (s != null && "africastalking".equalsIgnoreCase(s.mode())
                && s.atApiKey() != null && !s.atApiKey().isBlank()) {
            log.info("SMS: Africa's Talking ({})", s.sandbox() ? "sandbox" : "live");
            SmsGateway at = new AfricasTalkingSmsGateway(s.atUsername(), s.atApiKey(), s.senderId(), s.sandbox());
            return s.sandbox() ? at : guarded(at, realPhones);
        }
        log.info("SMS: offline mode — messages go to the demo outbox only");
        return new LogOnlySmsGateway();
    }

    /** Texts the real phone that stands for this sample number; anyone else is never texted. */
    static SmsGateway guarded(SmsGateway line, RealPhones realPhones) {
        return (to, body) -> realPhones.toReal(to)
                .map(real -> line.send(real, body))
                .orElseGet(() -> {
                    log.info("SMS: not texting {}: not in REAL_PHONES (kept in the outbox)", PhoneNumbers.mask(to));
                    return new SmsGateway.Result(false, true, null, null);
                });
    }
}
