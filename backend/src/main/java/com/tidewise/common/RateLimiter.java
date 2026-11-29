package com.tidewise.common;

import org.springframework.stereotype.Component;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * In-memory rate limiter, carried over from Tally. Used for login attempts,
 * USSD PIN attempts and lender share-code lookups (so 6-digit codes can't be
 * brute-forced). Resets on restart; swap for Redis before running more than one instance.
 */
@Component
public class RateLimiter {

    private static final class Window {
        long start;
        int count;
    }

    private final Map<String, Window> windows = new ConcurrentHashMap<>();

    /** Counts this call; false once the limit for the window is used up. */
    public synchronized boolean allow(String key, int max, long windowMs) {
        Window w = current(key, windowMs);
        if (w.count >= max) return false;
        w.count++;
        return true;
    }

    public synchronized void recordFailure(String key, long windowMs) {
        current(key, windowMs).count++;
    }

    public synchronized boolean isBlocked(String key, int maxFailures, long windowMs) {
        Window w = windows.get(key);
        if (w == null) return false;
        if (System.currentTimeMillis() - w.start > windowMs) {
            windows.remove(key);
            return false;
        }
        return w.count >= maxFailures;
    }

    public void reset(String key) {
        windows.remove(key);
    }

    private Window current(String key, long windowMs) {
        long now = System.currentTimeMillis();
        Window w = windows.computeIfAbsent(key, k -> {
            Window n = new Window();
            n.start = now;
            return n;
        });
        if (now - w.start > windowMs) {
            w.start = now;
            w.count = 0;
        }
        return w;
    }
}
