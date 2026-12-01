package com.tidewise.wallet;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.math.BigDecimal;
import java.time.Duration;

/**
 * Wallet settings (prefix "tidewise.wallet"). Defaults follow AGENTS.md: 3 wrong PINs lock voice payments
 * for 15 minutes.
 *
 * @param dailyLimit     most a user may send plus cash out per day (Accra time), unless her wallet sets its own
 * @param alertThreshold amounts at or above this text her trusted contact, unless her wallet sets its own
 * @param pinMaxFailures wrong PINs before voice payments lock
 * @param pinLock        how long they stay locked
 * @param demoPin        PIN given to the SAMPLE wallets by the seeder. Prototype only; never logged.
 * @param coolingOffThreshold sends OVER this amount wait {@code coolingOff} before the receiver gets them
 * @param coolingOff     how long a large send waits, during which she can cancel it
 * @param cashNotes      cedi pieces for the cash-out breakdown, any order; must include 1
 * @param cashCoins      which of those are spoken as coins ("one 1-cedi coin")
 */
@ConfigurationProperties(prefix = "tidewise.wallet")
public record WalletProperties(
        @DefaultValue("500") BigDecimal dailyLimit,
        @DefaultValue("200") BigDecimal alertThreshold,
        @DefaultValue("3") int pinMaxFailures,
        @DefaultValue("15m") Duration pinLock,
        @DefaultValue("1234") String demoPin,
        @DefaultValue("200") BigDecimal coolingOffThreshold,
        @DefaultValue("2m") Duration coolingOff,
        @DefaultValue({"200", "100", "50", "20", "10", "5", "2", "1"}) java.util.List<Integer> cashNotes,
        @DefaultValue("1") java.util.List<Integer> cashCoins
) {}
