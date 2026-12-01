package com.tidewise.voice;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Base64;
import java.util.Map;
import java.util.TreeMap;

/**
 * Checks that a webhook really came from Twilio (the X-Twilio-Signature header), so nobody who finds the tunnel
 * address can press keys on her call. Twilio's scheme: the full URL it called (query string included), then every
 * POST parameter name followed by its value, sorted by name; HMAC-SHA1 with the account's auth token; Base64.
 */
final class TwilioSignature {

    private TwilioSignature() {}

    static String compute(String authToken, String url, Map<String, String[]> formParams) {
        StringBuilder data = new StringBuilder(url);
        for (Map.Entry<String, String[]> e : new TreeMap<>(formParams).entrySet()) {
            String[] values = e.getValue().clone();
            java.util.Arrays.sort(values);
            for (String v : values) data.append(e.getKey()).append(v);
        }
        try {
            Mac mac = Mac.getInstance("HmacSHA1");
            mac.init(new SecretKeySpec(authToken.getBytes(StandardCharsets.UTF_8), "HmacSHA1"));
            return Base64.getEncoder().encodeToString(mac.doFinal(data.toString().getBytes(StandardCharsets.UTF_8)));
        } catch (Exception e) {
            throw new IllegalStateException("HMAC-SHA1 unavailable", e);
        }
    }

    /** Like Twilio's own validator, accepts the URL with or without its default port (Twilio signs either way). */
    static boolean valid(String authToken, String url, Map<String, String[]> formParams, String header) {
        if (authToken == null || authToken.isBlank() || header == null || header.isBlank()) return false;
        byte[] got = header.getBytes(StandardCharsets.UTF_8);
        for (String u : new java.util.LinkedHashSet<>(java.util.List.of(url, withPort(url), withoutPort(url)))) {
            if (MessageDigest.isEqual(compute(authToken, u, formParams).getBytes(StandardCharsets.UTF_8), got)) return true;
        }
        return false;
    }

    static String withPort(String url) {
        java.net.URI u = java.net.URI.create(url);
        if (u.getPort() != -1) return url;
        int port = "https".equalsIgnoreCase(u.getScheme()) ? 443 : 80;
        return u.getScheme() + "://" + u.getRawAuthority() + ":" + port + (u.getRawPath() == null ? "" : u.getRawPath())
                + (u.getRawQuery() == null ? "" : "?" + u.getRawQuery());
    }

    static String withoutPort(String url) {
        java.net.URI u = java.net.URI.create(url);
        if (u.getPort() == -1) return url;
        return u.getScheme() + "://" + u.getHost() + (u.getRawPath() == null ? "" : u.getRawPath())
                + (u.getRawQuery() == null ? "" : "?" + u.getRawQuery());
    }
}
