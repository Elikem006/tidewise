package com.tidewise.voice;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Twilio "create call": rings the real phone from our Twilio number. When she answers, Twilio fetches our webhook
 * ({@code /api/voice/twilio}), which answers the ring waiting for her; the status callback tells us when she hangs up.
 * Runs off the request thread, so a slow Twilio never delays the agent screen. A failure is logged (number masked,
 * no response body: it can quote the number); the ring stays answerable on the browser phone.
 *
 * It dials exactly the number it is given: VoiceDialerConfig only hands it phones listed in REAL_PHONES.
 */
public class TwilioVoiceDialer implements VoiceDialer {

    private static final Logger log = LoggerFactory.getLogger(TwilioVoiceDialer.class);

    /** Sends one form to Twilio; replaced in tests. */
    @FunctionalInterface
    interface Poster {
        void post(String path, MultiValueMap<String, String> form) throws Exception;
    }

    private final String accountSid;
    private final String fromNumber;
    private final String base;
    private final Poster poster;
    private final ExecutorService pool = Executors.newFixedThreadPool(2);

    public TwilioVoiceDialer(String accountSid, String authToken, String fromNumber, String publicUrl) {
        this(accountSid, fromNumber, publicUrl, realPoster(accountSid, authToken));
    }

    TwilioVoiceDialer(String accountSid, String fromNumber, String publicUrl, Poster poster) {
        this.accountSid = accountSid;
        this.fromNumber = fromNumber;
        this.base = publicUrl.replaceAll("/+$", "");
        this.poster = poster;
    }

    @Override
    public void dial(String phoneE164) {
        pool.submit(() -> dialNow(phoneE164));
    }

    /** The request itself (also used by tests, without the thread). */
    void dialNow(String phoneE164) {
        MultiValueMap<String, String> form = new LinkedMultiValueMap<>();
        form.add("To", phoneE164);
        form.add("From", fromNumber);
        form.add("Url", base + "/api/voice/twilio");
        form.add("Method", "POST");
        form.add("StatusCallback", base + "/api/voice/twilio/status");
        form.add("StatusCallbackMethod", "POST");
        form.add("Timeout", "30");                     // seconds of ringing before Twilio gives up
        try {
            poster.post("/2010-04-01/Accounts/" + accountSid + "/Calls.json", form);
            log.info("Voice: Twilio is ringing {}", com.tidewise.common.PhoneNumbers.mask(phoneE164));
        } catch (RestClientResponseException e) {
            log.warn("Twilio call to {} failed: HTTP {}", com.tidewise.common.PhoneNumbers.mask(phoneE164), e.getStatusCode().value());
        } catch (Exception e) {
            log.warn("Twilio call to {} failed: {}", com.tidewise.common.PhoneNumbers.mask(phoneE164), e.getClass().getSimpleName());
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
                .toBodilessEntity();
    }
}
