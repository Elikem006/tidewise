package com.tidewise.common;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * All TideWise settings in one place (application.properties prefix "tidewise").
 * Every external integration has a safe offline mode so the demo never depends
 * on venue Wi-Fi: sms.mode=log, momo.mode=simulated.
 */
@ConfigurationProperties(prefix = "tidewise")
public record TideWiseProperties(
        Jwt jwt,
        Sms sms,
        Momo momo,
        Ussd ussd,
        Demo demo,
        Seed seed,
        Cors cors,
        Nudge nudge
) {
    public record Jwt(String secret, long ttlHours) {}

    /** Missed-day SMS reminder at 18:00 Accra time. Off unless NUDGE_ENABLED=true. */
    public record Nudge(boolean enabled) {}

    /** mode: "log" (store in outbox only) or "africastalking". */
    public record Sms(String mode, String atUsername, String atApiKey, String senderId, boolean sandbox) {}

    /** mode: "simulated" or "mtn-sandbox". */
    public record Momo(String mode,
                       String baseUrl,
                       String environment,
                       String currency,
                       String callbackUrl,
                       String collectionSubscriptionKey,
                       String collectionApiUser,
                       String collectionApiKey,
                       String disbursementSubscriptionKey,
                       String disbursementApiUser,
                       String disbursementApiKey,
                       long simulatedApprovalSeconds) {}

    /** The short code shown in SMS messages, e.g. *384*7788#. */
    public record Ussd(String code) {}

    /** Exposes the SMS outbox and other demo-only helpers. Turn off for anything real. */
    public record Demo(boolean enabled) {}

    public record Seed(boolean enabled) {}

    public record Cors(String allowedOrigins) {}
}
