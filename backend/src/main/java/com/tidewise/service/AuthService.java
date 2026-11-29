package com.tidewise.service;

import com.tidewise.common.ApiException;
import com.tidewise.common.PhoneNumbers;
import com.tidewise.common.RateLimiter;
import com.tidewise.domain.Collector;
import com.tidewise.domain.FeePolicy;
import com.tidewise.repo.CollectorRepository;
import com.tidewise.repo.TraderRepository;
import com.tidewise.security.JwtService;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Duration;

@Service
public class AuthService {

    public record RegisterRequest(String name, String phone, String password, String market,
                                  String feePolicy, BigDecimal feePercent, Integer cycleLengthDays) {}

    public record LoginRequest(String phone, String password) {}

    private static final long LOCK_MS = Duration.ofMinutes(15).toMillis();

    private final CollectorRepository collectors;
    private final TraderRepository traders;
    private final PasswordEncoder encoder;
    private final JwtService jwt;
    private final RateLimiter limiter;

    public AuthService(CollectorRepository collectors, TraderRepository traders, PasswordEncoder encoder,
                       JwtService jwt, RateLimiter limiter) {
        this.collectors = collectors;
        this.traders = traders;
        this.encoder = encoder;
        this.jwt = jwt;
        this.limiter = limiter;
    }

    @Transactional
    public Views.AuthResponse register(RegisterRequest req) {
        if (req.name() == null || req.name().isBlank()) throw ApiException.badRequest("Name is required");
        if (req.password() == null || req.password().length() < 6) throw ApiException.badRequest("Password must be at least 6 characters");
        String phone = PhoneNumbers.normalize(req.phone());
        if (collectors.existsByPhone(phone)) throw ApiException.conflict("PHONE_TAKEN", "An account with this number already exists. Log in instead.");

        Collector c = new Collector();
        c.setName(req.name().trim());
        c.setPhone(phone);
        c.setPasswordHash(encoder.encode(req.password()));
        c.setMarket(req.market() == null ? null : req.market().trim());
        if ("PERCENT".equalsIgnoreCase(req.feePolicy())) {
            if (req.feePercent() == null || req.feePercent().signum() <= 0 || req.feePercent().compareTo(BigDecimal.valueOf(20)) > 0) {
                throw ApiException.badRequest("Fee percent must be between 0 and 20");
            }
            c.setFeePolicy(FeePolicy.PERCENT);
            c.setFeePercent(req.feePercent());
        }
        if (req.cycleLengthDays() != null) {
            if (req.cycleLengthDays() < 7 || req.cycleLengthDays() > 62) throw ApiException.badRequest("Cycle length must be 7 to 62 days");
            c.setCycleLengthDays(req.cycleLengthDays());
        }
        c = collectors.save(c);
        return new Views.AuthResponse(jwt.issue(c.getId(), c.getPhone()), jwt.ttlSeconds(), view(c));
    }

    public Views.AuthResponse login(LoginRequest req) {
        String phone = PhoneNumbers.tryNormalize(req.phone());
        if (phone == null || req.password() == null) throw ApiException.unauthorized("Wrong phone number or password");
        String key = "login:" + phone;
        if (limiter.isBlocked(key, 5, LOCK_MS)) throw ApiException.tooMany("Too many attempts. Try again in 15 minutes.");
        Collector c = collectors.findByPhone(phone).orElse(null);
        if (c == null || !encoder.matches(req.password(), c.getPasswordHash())) {
            limiter.recordFailure(key, LOCK_MS);
            throw ApiException.unauthorized("Wrong phone number or password");
        }
        limiter.reset(key);
        return new Views.AuthResponse(jwt.issue(c.getId(), c.getPhone()), jwt.ttlSeconds(), view(c));
    }

    public Views.CollectorView me(Long id) {
        return view(collectors.findById(id).orElseThrow(() -> ApiException.unauthorized("Please log in again.")));
    }

    private Views.CollectorView view(Collector c) {
        return new Views.CollectorView(c.getId(), c.getName(), PhoneNumbers.toLocal(c.getPhone()), c.getMarket(),
                c.getFeePolicy().name(), c.getFeePercent(), c.getCycleLengthDays(),
                c.getId() == null ? 0 : traders.countByCollectorIdAndActiveTrue(c.getId()));
    }
}
