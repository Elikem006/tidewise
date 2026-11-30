package com.tidewise.voice;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.client.RestClient;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Africa's Talking "make call" API: rings her phone from our AT voice number. Runs off the request thread, so a
 * slow AT response never delays the agent screen or the payment. A failure is logged; the SMS is still the backup.
 */
public class AfricasTalkingVoiceDialer implements VoiceDialer {

    private static final Logger log = LoggerFactory.getLogger(AfricasTalkingVoiceDialer.class);

    /** Sends one form to AT; replaced in tests. */
    @FunctionalInterface
    interface Poster {
        void post(String path, MultiValueMap<String, String> form) throws Exception;
    }

    private final String username;
    private final String fromNumber;
    private final Poster poster;
    private final ExecutorService pool = Executors.newFixedThreadPool(2);

    public AfricasTalkingVoiceDialer(String username, String apiKey, String fromNumber, boolean sandbox) {
        this(sandbox ? "sandbox" : username, fromNumber, realPoster(apiKey, sandbox));
    }

    AfricasTalkingVoiceDialer(String username, String fromNumber, Poster poster) {
        this.username = username;
        this.fromNumber = fromNumber;
        this.poster = poster;
    }

    @Override
    public void dial(String phoneE164) {
        pool.submit(() -> dialNow(phoneE164));
    }

    /** The request itself (also used by tests, without the thread). */
    void dialNow(String phoneE164) {
        MultiValueMap<String, String> form = new LinkedMultiValueMap<>();
        form.add("username", username);
        form.add("from", fromNumber);
        form.add("to", phoneE164);
        try {
            poster.post("/call", form);
        } catch (Exception e) {
            log.warn("Africa's Talking call to {} failed: {}", com.tidewise.common.PhoneNumbers.mask(phoneE164), e.getMessage());
        }
    }

    private static Poster realPoster(String apiKey, boolean sandbox) {
        SimpleClientHttpRequestFactory f = new SimpleClientHttpRequestFactory();
        f.setConnectTimeout(8_000);
        f.setReadTimeout(10_000);
        RestClient http = RestClient.builder()
                .baseUrl(sandbox ? "https://voice.sandbox.africastalking.com" : "https://voice.africastalking.com")
                .requestFactory(f)
                .build();
        return (path, form) -> http.post().uri(path)
                .header("apiKey", apiKey)
                .accept(MediaType.APPLICATION_JSON)
                .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                .body(form)
                .retrieve()
                .toBodilessEntity();
    }
}
