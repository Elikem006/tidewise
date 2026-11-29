package com.tidewise.sms;

import com.fasterxml.jackson.databind.JsonNode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.client.RestClient;

/**
 * Africa's Talking bulk SMS API. Works on Ghanaian networks; the sandbox delivers to the
 * AT simulator (simulator.africastalking.com) so it costs nothing during the hackathon.
 */
public class AfricasTalkingSmsGateway implements SmsGateway {

    private static final Logger log = LoggerFactory.getLogger(AfricasTalkingSmsGateway.class);

    private final RestClient http;
    private final String username;
    private final String apiKey;
    private final String senderId;

    public AfricasTalkingSmsGateway(String username, String apiKey, String senderId, boolean sandbox) {
        SimpleClientHttpRequestFactory f = new SimpleClientHttpRequestFactory();
        f.setConnectTimeout(8_000);
        f.setReadTimeout(10_000);
        this.http = RestClient.builder()
                .baseUrl(sandbox ? "https://api.sandbox.africastalking.com" : "https://api.africastalking.com")
                .requestFactory(f)
                .build();
        this.username = sandbox ? "sandbox" : username;
        this.apiKey = apiKey;
        this.senderId = senderId;
    }

    @Override
    public Result send(String toE164, String body) {
        MultiValueMap<String, String> form = new LinkedMultiValueMap<>();
        form.add("username", username);
        form.add("to", toE164);
        form.add("message", body);
        if (senderId != null && !senderId.isBlank()) form.add("from", senderId);
        try {
            JsonNode res = http.post()
                    .uri("/version1/messaging")
                    .header("apiKey", apiKey)
                    .accept(MediaType.APPLICATION_JSON)
                    .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                    .body(form)
                    .retrieve()
                    .body(JsonNode.class);
            JsonNode r = res == null ? null : res.path("SMSMessageData").path("Recipients").path(0);
            if (r == null || r.isMissingNode()) {
                String msg = res == null ? "empty response" : res.path("SMSMessageData").path("Message").asText();
                return new Result(false, false, null, msg);
            }
            int code = r.path("statusCode").asInt();
            boolean ok = code >= 100 && code <= 102; // Processed / Sent / Queued
            return new Result(ok, false, r.path("messageId").asText(null), ok ? null : r.path("status").asText());
        } catch (Exception e) {
            log.warn("Africa's Talking SMS failed: {}", e.getMessage());
            return new Result(false, false, null, e.getMessage());
        }
    }
}
