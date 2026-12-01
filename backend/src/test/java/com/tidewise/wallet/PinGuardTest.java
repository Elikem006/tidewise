package com.tidewise.wallet;

import com.tidewise.common.RateLimiter;
import org.junit.jupiter.api.Test;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;

import java.math.BigDecimal;
import java.time.Duration;
import java.util.concurrent.atomic.AtomicLong;

import static org.assertj.core.api.Assertions.assertThat;

/** 3 wrong PINs lock voice payments for 15 minutes, then they open again (AGENTS.md). */
class PinGuardTest {

    final AtomicLong now = new AtomicLong(1_000_000L);
    final BCryptPasswordEncoder encoder = new BCryptPasswordEncoder(4);
    final PinGuard guard = new PinGuard(new RateLimiter(now::get), encoder,
            new WalletProperties(new BigDecimal("500"), new BigDecimal("200"), 3, Duration.ofMinutes(15), "1234",
                    new BigDecimal("200"), Duration.ofMinutes(2),
                    java.util.List.of(200, 100, 50, 20, 10, 5, 2, 1), java.util.List.of(1)));

    Wallet wallet() {
        Wallet w = new Wallet();
        w.setPhone("+233245100001");
        w.setPinHash(encoder.encode("1234"));
        return w;
    }

    @Test
    void locksAfterThreeWrongAndOpensAfterFifteenMinutes() {
        Wallet w = wallet();
        assertThat(guard.check(w, "1111")).isEqualTo(new PinGuard.Check(PinGuard.Result.WRONG, 2));
        assertThat(guard.check(w, "2222")).isEqualTo(new PinGuard.Check(PinGuard.Result.WRONG, 1));
        assertThat(guard.check(w, "3333").result()).isEqualTo(PinGuard.Result.LOCKED);
        assertThat(guard.check(w, "1234").result()).isEqualTo(PinGuard.Result.LOCKED);

        now.addAndGet(Duration.ofMinutes(14).toMillis());
        assertThat(guard.isLocked(w.getPhone())).isTrue();

        now.addAndGet(Duration.ofMinutes(1).toMillis() + 1);
        assertThat(guard.isLocked(w.getPhone())).isFalse();
        assertThat(guard.check(w, "1234").ok()).isTrue();
    }

    @Test
    void theLockLasts15MinutesFromTheThirdWrongPinNotTheFirst() {
        Wallet w = wallet();
        guard.check(w, "1111");                              // 10:00
        now.addAndGet(Duration.ofMinutes(14).toMillis());
        guard.check(w, "2222");                              // 10:14
        now.addAndGet(Duration.ofSeconds(30).toMillis());
        assertThat(guard.check(w, "3333").result()).isEqualTo(PinGuard.Result.LOCKED);   // 10:14:30, locked
        now.addAndGet(Duration.ofSeconds(31).toMillis());    // 10:15:01: still locked (was open here before the fix)
        assertThat(guard.isLocked(w.getPhone())).isTrue();
        now.addAndGet(Duration.ofMinutes(15).toMillis());
        assertThat(guard.check(w, "1234").ok()).isTrue();
    }

    @Test
    void parallelGuessesCannotSlipPastTheLock() throws Exception {
        Wallet w = wallet();
        int n = 12;
        java.util.concurrent.ExecutorService pool = java.util.concurrent.Executors.newFixedThreadPool(n);
        java.util.concurrent.CountDownLatch go = new java.util.concurrent.CountDownLatch(1);
        java.util.List<java.util.concurrent.Future<PinGuard.Check>> results = new java.util.ArrayList<>();
        for (int i = 0; i < n; i++) {
            String guess = String.format("%04d", 5000 + i);            // all wrong
            results.add(pool.submit(() -> { go.await(); return guard.check(w, guess); }));
        }
        go.countDown();
        long wrong = 0;
        for (var f : results) if (f.get().result() == PinGuard.Result.WRONG) wrong++;
        pool.shutdown();
        assertThat(wrong).isEqualTo(2);                                // tries 1 and 2; every other guess was refused
        assertThat(guard.check(w, "1234").result()).isEqualTo(PinGuard.Result.LOCKED);   // even the right PIN, now
    }

    @Test
    void anythingThatIsNotFourDigitsIsWrong() {
        Wallet w = wallet();
        assertThat(guard.check(w, null).result()).isEqualTo(PinGuard.Result.WRONG);
        assertThat(guard.check(w, "12345").result()).isEqualTo(PinGuard.Result.WRONG);
        assertThat(guard.check(w, "12a4").result()).isEqualTo(PinGuard.Result.LOCKED);
    }

    @Test
    void aWalletWithNoPinCanNeverPay() {
        Wallet w = wallet();
        w.setPinHash(null);
        assertThat(guard.check(w, "1234").ok()).isFalse();
    }
}
