package com.tidewise.wallet;

import com.tidewise.common.RateLimiter;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

/**
 * Checks a wallet PIN against its BCrypt hash and locks voice payments after too many wrong tries.
 *
 * The PIN itself is never stored, logged, returned or echoed: callers only learn OK, WRONG (with tries left)
 * or LOCKED. Its lock is separate from the old USSD sharing PIN lock (different key), so one never trips the other.
 */
@Component
public class PinGuard {

    public enum Result { OK, WRONG, LOCKED }

    /** attemptsLeft is only meaningful for WRONG. */
    public record Check(Result result, int attemptsLeft) {
        public boolean ok() { return result == Result.OK; }
    }

    private final RateLimiter limiter;
    private final PasswordEncoder encoder;
    private final int maxFailures;
    private final long lockMs;
    /** One check at a time per phone: parallel guesses can't all slip in before the first failure is counted. */
    private final java.util.Map<String, Object> perPhone = new java.util.concurrent.ConcurrentHashMap<>();
    /** When a lock ends: 15 minutes from the wrong try that caused it (not from the first wrong try). */
    private final java.util.Map<String, Long> lockedUntil = new java.util.concurrent.ConcurrentHashMap<>();

    public PinGuard(RateLimiter limiter, PasswordEncoder encoder, WalletProperties props) {
        this.limiter = limiter;
        this.encoder = encoder;
        this.maxFailures = props.pinMaxFailures();
        this.lockMs = props.pinLock().toMillis();
    }

    public Check check(Wallet w, String pin) {
        String key = key(w.getPhone());
        synchronized (perPhone.computeIfAbsent(key, k -> new Object())) {
            if (locked(key)) return new Check(Result.LOCKED, 0);
            boolean right = pin != null && pin.matches("\\d{4}") && w.getPinHash() != null
                    && encoder.matches(pin, w.getPinHash());
            if (right) {
                limiter.reset(key);
                return new Check(Result.OK, maxFailures);
            }
            limiter.recordFailure(key, lockMs);
            int left = maxFailures - limiter.count(key, lockMs);
            if (left > 0) return new Check(Result.WRONG, left);
            lockedUntil.put(key, limiter.now() + lockMs);
            limiter.reset(key);
            return new Check(Result.LOCKED, 0);
        }
    }

    public boolean isLocked(String phoneE164) {
        return locked(key(phoneE164));
    }

    private boolean locked(String key) {
        Long until = lockedUntil.get(key);
        if (until == null) return false;
        if (limiter.now() > until) {
            lockedUntil.remove(key, until);
            return false;
        }
        return true;
    }

    /** Demo console only: lets the presenter clear a lock between rehearsals. */
    public void unlock(String phoneE164) {
        String key = key(phoneE164);
        lockedUntil.remove(key);
        limiter.reset(key);
    }

    private static String key(String phoneE164) {
        return "wallet-pin:" + phoneE164;
    }
}
