package com.tidewise.sms;

/** Anything that can deliver a text message. */
public interface SmsGateway {

    record Result(boolean delivered, boolean simulated, String providerMessageId, String error) {}

    Result send(String toE164, String body);
}
