package com.tidewise.security;

import com.tidewise.common.TideWiseProperties;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import org.springframework.stereotype.Service;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Date;

/** Issues and checks collector session tokens. Same idea as Tally's JwtUtil, on the jjwt 0.12 API. */
@Service
public class JwtService {

    private final SecretKey key;
    private final Duration ttl;

    public JwtService(TideWiseProperties props) {
        String secret = props.jwt().secret();
        if (secret == null || secret.getBytes(StandardCharsets.UTF_8).length < 32) {
            throw new IllegalStateException("tidewise.jwt.secret must be at least 32 characters");
        }
        this.key = Keys.hmacShaKeyFor(secret.getBytes(StandardCharsets.UTF_8));
        this.ttl = Duration.ofHours(props.jwt().ttlHours() > 0 ? props.jwt().ttlHours() : 72);
    }

    public String issue(Long collectorId, String phone) {
        Date now = new Date();
        return Jwts.builder()
                .subject(String.valueOf(collectorId))
                .claim("phone", phone)
                .claim("role", "COLLECTOR")
                .issuedAt(now)
                .expiration(new Date(now.getTime() + ttl.toMillis()))
                .signWith(key)
                .compact();
    }

    /** Returns the collector id, or null when the token is missing, tampered with or expired. */
    public Long verify(String token) {
        try {
            Claims c = Jwts.parser().verifyWith(key).build().parseSignedClaims(token).getPayload();
            return Long.valueOf(c.getSubject());
        } catch (JwtException | IllegalArgumentException e) {
            return null;
        }
    }

    public long ttlSeconds() {
        return ttl.toSeconds();
    }
}
