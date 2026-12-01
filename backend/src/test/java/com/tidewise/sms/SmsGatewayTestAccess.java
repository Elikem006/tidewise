package com.tidewise.sms;

import com.fasterxml.jackson.databind.JsonNode;
import com.tidewise.common.RealPhones;
import org.springframework.util.MultiValueMap;

/** Lets tests in other packages reach the package-private SMS pieces. */
public final class SmsGatewayTestAccess {

    private SmsGatewayTestAccess() {}

    public interface Reply {
        JsonNode to(MultiValueMap<String, String> form) throws Exception;
    }

    public static SmsGateway guarded(SmsGateway line, RealPhones realPhones) {
        return SmsConfig.guarded(line, realPhones);
    }

    public static SmsGateway twilio(String sid, String from, Reply reply) {
        return new TwilioSmsGateway(sid, from, (path, form) -> reply.to(form));
    }
}
