package com.tidewise.sms;

import com.fasterxml.jackson.databind.JsonNode;
import com.tidewise.common.PhoneNumbers;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;

import java.util.List;
import java.util.Map;

/**
 * Texts from a spare Android phone's own SIM (SMS_MODE=android), through the open-source "SMS Gateway for Android"
 * app (capcom6). In its Local Server mode the phone takes {@code POST http://<phone IP>:8080/message} with basic auth
 * and needs no internet: the laptop and the phone only share a Wi-Fi or the laptop's hotspot.
 *
 * SmsConfig only hands it phones listed in REAL_PHONES. A failure is logged with the number masked, and the
 * message stays in the demo outbox, marked failed.
 */
public class AndroidSmsGateway implements SmsGateway {

    private static final Logger log = LoggerFactory.getLogger(AndroidSmsGateway.class);

    /** Sends one JSON body to the phone and returns its JSON reply (may be null); replaced in tests. */
    @FunctionalInterface
    interface Poster {
        JsonNode post(Map<String, Object> body) throws Exception;
    }

    private final Poster poster;

    /** @param url the full send address, e.g. http://192.168.43.1:8080/message (local) */
    public AndroidSmsGateway(String url, String username, String password) {
        this(realPoster(url, username, password));
    }

    AndroidSmsGateway(Poster poster) {
        this.poster = poster;
    }

    @Override
    public Result send(String toE164, String body) {
        Map<String, Object> req = Map.of(
                "textMessage", Map.of("text", body),
                "phoneNumbers", List.of(toE164));
        try {
            JsonNode res = poster.post(req);
            String id = res == null ? null : res.path("id").asText(null);
            String state = res == null ? "" : res.path("state").asText("");
            boolean failed = "Failed".equalsIgnoreCase(state);
            if (failed) log.warn("Android SMS to {} failed on the phone", PhoneNumbers.mask(toE164));
            return new Result(!failed, false, id, failed ? "Android state Failed" : null);
        } catch (RestClientResponseException e) {
            log.warn("Android SMS to {} failed: HTTP {}", PhoneNumbers.mask(toE164), e.getStatusCode().value());
            return new Result(false, false, null, "Android HTTP " + e.getStatusCode().value());
        } catch (Exception e) {
            // e.g. the phone is off, on another Wi-Fi, or the app's service isn't started
            log.warn("Android SMS to {} failed: {} (is the phone on the same Wi-Fi with the app's Local Server started?)",
                    PhoneNumbers.mask(toE164), e.getClass().getSimpleName());
            return new Result(false, false, null, e.getClass().getSimpleName());
        }
    }

    private static Poster realPoster(String url, String username, String password) {
        SimpleClientHttpRequestFactory f = new SimpleClientHttpRequestFactory();
        f.setConnectTimeout(5_000);
        f.setReadTimeout(10_000);
        RestClient http = RestClient.builder()
                .requestFactory(f)
                .defaultHeaders(h -> h.setBasicAuth(username, password))
                .build();
        return body -> http.post().uri(url)
                .accept(MediaType.APPLICATION_JSON)
                .contentType(MediaType.APPLICATION_JSON)
                .body(body)
                .retrieve()
                .body(JsonNode.class);
    }
}
