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
