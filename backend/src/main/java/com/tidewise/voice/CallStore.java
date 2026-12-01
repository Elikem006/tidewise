package com.tidewise.voice;

import com.tidewise.common.ApiException;
import org.springframework.http.HttpStatus;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/** In-memory calls and incoming rings. Fine for one instance and the stage demo; a restart drops them. */
@Component
class CallStore {

    static final Duration RING_TTL = Duration.ofMinutes(2);
    static final Duration IDLE_TTL = Duration.ofMinutes(15);
    private static final char[] ID_CHARS = "abcdefghjkmnpqrstuvwxyz23456789".toCharArray();
    private static final SecureRandom RNG = new SecureRandom();

    private final Map<String, Call> calls = new ConcurrentHashMap<>();
    /** phone (E.164) -> id of the call ringing on it */
    private final Map<String, String> ringing = new ConcurrentHashMap<>();
    private final Clock clock;

    CallStore(Clock clock) {
        this.clock = clock;
    }

    Call create(String phone) {
        Call c = new Call(newId(), phone, clock.instant());
        calls.put(c.id, c);
        return c;
    }

    /**
     * Rings her phone. One ring at a time, by priority: a cash-out approval (an agent is waiting) beats a
     * trusted-contact safety alert, which beats a money-received alert, which beats a free callback.
     * The safety alert wins over money received because nothing else replays it, while money received is kept
     * as unheard and read at the start of her next call. A ring that doesn't win returns the one already ringing.
     */
    synchronized Call ring(String phone, Call.IncomingReason reason, Long cashoutId) {
        Optional<Call> existing = incoming(phone);
        if (existing.isPresent()) {
            boolean wins = reason == Call.IncomingReason.CASHOUT_APPROVAL
                    || priority(reason) > priority(existing.get().incomingReason);
            if (!wins) return existing.get();
            existing.get().ended = true;
            ringing.remove(phone);
        }
        Call c = create(phone);
        c.state = CallState.RINGING;
        c.incomingReason = reason;
        c.cashoutId = cashoutId;
        c.ringExpiresAt = clock.instant().plus(RING_TTL);
        ringing.put(phone, c.id);
        return c;
    }

    private static int priority(Call.IncomingReason r) {
        return switch (r) {
            case CALLBACK -> 0;
            case RECEIVED -> 1;
            case HELPER_ALERT -> 2;
            case CASHOUT_APPROVAL -> 3;
        };
    }

    /** Is she on a call right now (answered, not ended, active in the last 2 minutes)? */
    boolean onCall(String phone) {
        Instant recent = clock.instant().minus(Duration.ofMinutes(2));
        return calls.values().stream().anyMatch(c -> c.phone.equals(phone) && !c.ended
                && c.state != CallState.RINGING && c.lastActivity.isAfter(recent));
    }

    /** Her calls that haven't ended: answered or still ringing. */
    java.util.List<Call> openFor(String phone) {
        return calls.values().stream().filter(c -> c.phone.equals(phone) && !c.ended).toList();
    }

    /** Tests only: forget every call and ring. */
    void clearAll() {
        calls.clear();
        ringing.clear();
    }

    /** The call ringing on this phone, if any and not expired. */
    Optional<Call> incoming(String phone) {
        String id = ringing.get(phone);
        if (id == null) return Optional.empty();
        Call c = calls.get(id);
        if (c == null || c.ended || c.state != CallState.RINGING || clock.instant().isAfter(c.ringExpiresAt)) {
            ringing.remove(phone, id);
            return Optional.empty();
        }
        return Optional.of(c);
    }

    /** She answered (or it stopped ringing): it is no longer incoming. */
    void stopRinging(Call c) {
        ringing.remove(c.phone, c.id);
    }

    /** A call she can still act on. 404 CALL_NOT_FOUND / 409 CALL_ENDED otherwise. */
    Call active(String id) {
        Call c = id == null ? null : calls.get(id);
        if (c == null) throw new ApiException(HttpStatus.NOT_FOUND, "CALL_NOT_FOUND", "No call with this id.");
        if (c.ended) throw new ApiException(HttpStatus.CONFLICT, "CALL_ENDED", "This call has ended.");
        c.lastActivity = clock.instant();
        return c;
    }

    Optional<Call> find(String id) {
        return Optional.ofNullable(id == null ? null : calls.get(id));
    }

    @Scheduled(fixedDelay = 60_000)
    void dropIdleCalls() {
        Instant cutoff = clock.instant().minus(IDLE_TTL);
        calls.values().removeIf(c -> c.lastActivity.isBefore(cutoff));
        ringing.values().removeIf(id -> !calls.containsKey(id));
    }

    private static String newId() {
        StringBuilder sb = new StringBuilder("c_");
        for (int i = 0; i < 10; i++) sb.append(ID_CHARS[RNG.nextInt(ID_CHARS.length)]);
        return sb.toString();
    }
}
