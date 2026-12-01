package com.tidewise.sms;

import com.fasterxml.jackson.databind.JsonNode;
import com.tidewise.common.PhoneNumbers;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;

/**
 * Texts through Twilio (SMS_MODE=twilio), from our Twilio number. SmsConfig only hands it phones listed in
 * REAL_PHONES. A failure keeps Twilio's error code, not its message (the message can quote the number).
 */
public class TwilioSmsGateway implements SmsGateway {

    private static final Logger log = LoggerFactory.getLogger(TwilioSmsGateway.class);

    /** Sends one form to Twilio and returns its JSON; replaced in tests. */
    @FunctionalInterface
    interface Poster {
        JsonNode post(String path, MultiValueMap<String, String> form) throws Exception;
    }

    private final String accountSid;
    private final String fromNumber;
    private final Poster poster;

    public TwilioSmsGateway(String accountSid, String authToken, String fromNumber) {
        this(accountSid, fromNumber, realPoster(accountSid, authToken));
    }

    TwilioSmsGateway(String accountSid, String fromNumber, Poster poster) {
        this.accountSid = accountSid;
        this.fromNumber = fromNumber;
        this.poster = poster;
    }

    @Override
    public Result send(String toE164, String body) {
        MultiValueMap<String, String> form = new LinkedMultiValueMap<>();
        form.add("To", toE164);
        form.add("From", fromNumber);
        form.add("Body", body);
        try {
            JsonNode res = poster.post("/2010-04-01/Accounts/" + accountSid + "/Messages.json", form);
            String sid = res == null ? null : res.path("sid").asText(null);
            String status = res == null ? "" : res.path("status").asText("");
            boolean ok = sid != null && !"failed".equals(status) && !"undelivered".equals(status);
            return new Result(ok, false, sid, ok ? null : "Twilio status " + status);
        } catch (RestClientResponseException e) {
            String code = "";
            try {
                JsonNode err = e.getResponseBodyAs(JsonNode.class);
                if (err != null && err.has("code")) code = " code " + err.path("code").asText();
            } catch (Exception ignored) { /* no JSON body */ }
            log.warn("Twilio SMS to {} failed: HTTP {}{}", PhoneNumbers.mask(toE164), e.getStatusCode().value(), code);
            return new Result(false, false, null, "Twilio HTTP " + e.getStatusCode().value() + code);
        } catch (Exception e) {
            log.warn("Twilio SMS to {} failed: {}", PhoneNumbers.mask(toE164), e.getClass().getSimpleName());
            return new Result(false, false, null, e.getClass().getSimpleName());
        }
    }

    private static Poster realPoster(String accountSid, String authToken) {
        SimpleClientHttpRequestFactory f = new SimpleClientHttpRequestFactory();
        f.setConnectTimeout(8_000);
        f.setReadTimeout(10_000);
        RestClient http = RestClient.builder()
                .baseUrl("https://api.twilio.com")
                .requestFactory(f)
                .defaultHeaders(h -> h.setBasicAuth(accountSid, authToken))
                .build();
        return (path, form) -> http.post().uri(path)
                .accept(MediaType.APPLICATION_JSON)
                .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                .body(form)
                .retrieve()
                .body(JsonNode.class);
    }
}
