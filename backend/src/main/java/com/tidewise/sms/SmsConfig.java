package com.tidewise.sms;

import com.tidewise.common.TideWiseProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class SmsConfig {

    private static final Logger log = LoggerFactory.getLogger(SmsConfig.class);

    @Bean
    public SmsGateway smsGateway(TideWiseProperties props) {
        TideWiseProperties.Sms s = props.sms();
        if (s != null && "africastalking".equalsIgnoreCase(s.mode())
                && s.atApiKey() != null && !s.atApiKey().isBlank()) {
            log.info("SMS: Africa's Talking ({})", s.sandbox() ? "sandbox" : "live");
            return new AfricasTalkingSmsGateway(s.atUsername(), s.atApiKey(), s.senderId(), s.sandbox());
        }
        log.info("SMS: offline mode — messages go to the demo outbox only");
        return new LogOnlySmsGateway();
    }
}
