package com.tidewise.sms;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** Offline mode: nothing leaves the server; the message is visible in the demo outbox. */
public class LogOnlySmsGateway implements SmsGateway {

    private static final Logger log = LoggerFactory.getLogger(LogOnlySmsGateway.class);

    @Override
    public Result send(String toE164, String body) {
        log.info("[SMS simulated] to={} body={}", toE164, body);
        return new Result(true, true, null, null);
    }
}
