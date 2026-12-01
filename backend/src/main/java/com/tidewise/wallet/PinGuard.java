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

    public PinGuard(RateLimiter limiter, PasswordEncoder encoder, WalletProperties props) {
        this.limiter = limiter;
        this.encoder = encoder;
        this.maxFailures = props.pinMaxFailures();
        this.lockMs = props.pinLock().toMillis();
    }

    public Check check(Wallet w, String pin) {
        String key = key(w.getPhone());
        if (limiter.isBlocked(key, maxFailures, lockMs)) return new Check(Result.LOCKED, 0);
        boolean right = pin != null && pin.matches("\\d{4}") && w.getPinHash() != null
                && encoder.matches(pin, w.getPinHash());
        if (right) {
            limiter.reset(key);
            return new Check(Result.OK, maxFailures);
        }
        limiter.recordFailure(key, lockMs);
        int left = maxFailures - limiter.count(key, lockMs);
        return left <= 0 ? new Check(Result.LOCKED, 0) : new Check(Result.WRONG, left);
    }

    public boolean isLocked(String phoneE164) {
        return limiter.isBlocked(key(phoneE164), maxFailures, lockMs);
    }

    /** Demo console only: lets the presenter clear a lock between rehearsals. */
    public void unlock(String phoneE164) {
        limiter.reset(key(phoneE164));
    }

    private static String key(String phoneE164) {
        return "wallet-pin:" + phoneE164;
    }
}
