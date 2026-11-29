package com.tidewise.momo;

import com.tidewise.common.TideWiseProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.*;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.HttpStatusCodeException;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestTemplate;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.HashMap;
import java.util.Map;
import java.util.function.Supplier;

/**
 * MTN MoMo Open API (collections + disbursements). Ported from Tally's MoMoService, which
 * already ran against the MTN sandbox: same token caching (50 min), same retry-on-500/503.
 * Fix vs Tally: disbursements now use the configured environment/currency instead of hard-coded values.
 */
public class MtnMoMoGateway implements MoMoGateway {

    private static final Logger log = LoggerFactory.getLogger(MtnMoMoGateway.class);
    private static final long TOKEN_TTL_MS = 50 * 60 * 1000;

    private final TideWiseProperties.Momo cfg;
    private final RestTemplate rest;

    private String collectionToken;
    private long collectionTokenExpiry;
    private String disbursementToken;
    private long disbursementTokenExpiry;

    public MtnMoMoGateway(TideWiseProperties.Momo cfg) {
        this.cfg = cfg;
        SimpleClientHttpRequestFactory f = new SimpleClientHttpRequestFactory();
        f.setConnectTimeout(10_000);
        f.setReadTimeout(8_000);
        this.rest = new RestTemplate(f);
    }

    @Override
    public String mode() {
        return "mtn-" + cfg.environment();
    }

    // ── Collections ───────────────────────────────────────────────────────

    @Override
    public synchronized String requestToPay(String msisdn, BigDecimal amount, String note, String ref) {
        HttpHeaders h = bearer(collectionToken(), cfg.collectionSubscriptionKey());
        h.set("X-Reference-Id", ref);
        if (cfg.callbackUrl() != null && !cfg.callbackUrl().isBlank()) h.set("X-Callback-Url", cfg.callbackUrl());
        Map<String, Object> body = moneyBody(amount, ref, note);
        body.put("payer", Map.of("partyIdType", "MSISDN", "partyId", msisdn));
        post("/collection/v1_0/requesttopay", h, body);
        log.info("MoMo requestToPay accepted ref={}", ref);
        return ref;
    }

    @Override
    public Status paymentStatus(String ref) {
        return status("/collection/v1_0/requesttopay/" + ref, bearer(collectionToken(), cfg.collectionSubscriptionKey()));
    }

    // ── Disbursements ─────────────────────────────────────────────────────

    @Override
    public synchronized String transfer(String msisdn, BigDecimal amount, String note, String ref) {
        HttpHeaders h = bearer(disbursementToken(), cfg.disbursementSubscriptionKey());
        h.set("X-Reference-Id", ref);
        Map<String, Object> body = moneyBody(amount, ref, note);
        body.put("payee", Map.of("partyIdType", "MSISDN", "partyId", msisdn));
        post("/disbursement/v1_0/transfer", h, body);
        log.info("MoMo transfer accepted ref={} payee=***{}", ref, msisdn.substring(Math.max(0, msisdn.length() - 3)));
        return ref;
    }

    @Override
    public Status transferStatus(String ref) {
        return status("/disbursement/v1_0/transfer/" + ref, bearer(disbursementToken(), cfg.disbursementSubscriptionKey()));
    }

    // ── Plumbing ──────────────────────────────────────────────────────────

    private Map<String, Object> moneyBody(BigDecimal amount, String ref, String note) {
        Map<String, Object> body = new HashMap<>();
        body.put("amount", amount.setScale(2, RoundingMode.HALF_UP).toPlainString());
        body.put("currency", cfg.currency()); // the MTN sandbox only accepts EUR
        body.put("externalId", ref);
        body.put("payerMessage", note);
        body.put("payeeNote", note);
        return body;
    }

    private HttpHeaders bearer(String token, String subscriptionKey) {
        HttpHeaders h = new HttpHeaders();
        h.set("Authorization", "Bearer " + token);
        h.set("X-Target-Environment", cfg.environment());
        h.set("Ocp-Apim-Subscription-Key", subscriptionKey);
        h.setContentType(MediaType.APPLICATION_JSON);
        return h;
    }

    private void post(String path, HttpHeaders h, Map<String, Object> body) {
        try {
            ResponseEntity<String> r = withRetry(() -> rest.exchange(
                    cfg.baseUrl() + path, HttpMethod.POST, new HttpEntity<>(body, h), String.class));
            if (r.getStatusCode() != HttpStatus.ACCEPTED) {
                throw new MoMoException("MoMo returned " + r.getStatusCode());
            }
        } catch (HttpStatusCodeException e) {
            throw new MoMoException("MoMo rejected the request: " + e.getStatusCode() + " " + e.getResponseBodyAsString());
        } catch (ResourceAccessException e) {
            throw new MoMoException("MoMo is not reachable right now");
        }
    }

    @SuppressWarnings("rawtypes")
    private Status status(String path, HttpHeaders h) {
        try {
            ResponseEntity<Map> r = withRetry(() -> rest.exchange(
                    cfg.baseUrl() + path, HttpMethod.GET, new HttpEntity<>(h), Map.class));
            Object s = r.getBody() == null ? null : r.getBody().get("status");
            if ("SUCCESSFUL".equals(s)) return Status.SUCCESSFUL;
            if ("FAILED".equals(s) || "REJECTED".equals(s) || "TIMEOUT".equals(s)) return Status.FAILED;
            return Status.PENDING;
        } catch (HttpStatusCodeException | ResourceAccessException e) {
            log.warn("MoMo status check failed for {}: {}", path, e.getMessage());
            return Status.PENDING; // try again on the next poll
        }
    }

    private synchronized String collectionToken() {
        if (collectionToken == null || System.currentTimeMillis() > collectionTokenExpiry) {
            collectionToken = token("/collection/token/", cfg.collectionApiUser(), cfg.collectionApiKey(), cfg.collectionSubscriptionKey());
            collectionTokenExpiry = System.currentTimeMillis() + TOKEN_TTL_MS;
        }
        return collectionToken;
    }

    private synchronized String disbursementToken() {
        if (disbursementToken == null || System.currentTimeMillis() > disbursementTokenExpiry) {
            disbursementToken = token("/disbursement/token/", cfg.disbursementApiUser(), cfg.disbursementApiKey(), cfg.disbursementSubscriptionKey());
            disbursementTokenExpiry = System.currentTimeMillis() + TOKEN_TTL_MS;
        }
        return disbursementToken;
    }

    @SuppressWarnings("rawtypes")
    private String token(String path, String user, String key, String subscriptionKey) {
        HttpHeaders h = new HttpHeaders();
        String basic = Base64.getEncoder().encodeToString((user + ":" + key).getBytes(StandardCharsets.UTF_8));
        h.set("Authorization", "Basic " + basic);
        h.set("Ocp-Apim-Subscription-Key", subscriptionKey);
        try {
            ResponseEntity<Map> r = withRetry(() -> rest.exchange(
                    cfg.baseUrl() + path, HttpMethod.POST, new HttpEntity<>("", h), Map.class));
            Object t = r.getBody() == null ? null : r.getBody().get("access_token");
            if (t == null) throw new MoMoException("MoMo token response had no access_token");
            return t.toString();
        } catch (HttpStatusCodeException e) {
            throw new MoMoException("MoMo login failed: " + e.getStatusCode());
        } catch (ResourceAccessException e) {
            throw new MoMoException("MoMo is not reachable right now");
        }
    }

    /** Retries twice on sandbox 500/503 and timeouts — the MTN sandbox is flaky. */
    private <T> T withRetry(Supplier<T> call) {
        int attempt = 0;
        while (true) {
            try {
                return call.get();
            } catch (HttpStatusCodeException e) {
                int code = e.getStatusCode().value();
                if (++attempt >= 3 || (code != 500 && code != 503)) throw e;
            } catch (ResourceAccessException e) {
                if (++attempt >= 3) throw e;
            }
            try { Thread.sleep(1200); } catch (InterruptedException ie) { Thread.currentThread().interrupt(); }
        }
    }
}
