package com.tidewise.service;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.function.UnaryOperator;

import static org.assertj.core.api.Assertions.assertThat;

/** The "Day 18 of 31. Next payout ~GHS560 on 2 Dec" line on USSD option 1. */
class NextPayoutLineTest {

    static final LocalDate START = LocalDate.of(2026, 11, 2);  // Monday
    static final LocalDate END = LocalDate.of(2026, 12, 2);    // 31-day cycle
    static final BigDecimal DAILY = new BigDecimal("20.00");
    /** One-day-per-cycle fee, never more than what was saved. */
    static final UnaryOperator<BigDecimal> FEE = total -> DAILY.min(total);

    static String line(LocalDate today, String saved, boolean paidToday) {
        return UssdService.nextPayoutLine(today, START, END, new BigDecimal(saved), DAILY, paidToday, FEE);
    }

    @Test
    void midCycleProjectsTheRemainingMarketDays() {
        // 19 Nov to 2 Dec has 12 market days (two Sundays skipped): 340 + 12 x 20 = 580, minus the 20 fee
        assertThat(line(LocalDate.of(2026, 11, 19), "340.00", false)).isEqualTo("Day 18 of 31. Next payout ~GHS560 on 2 Dec");
        // Already paid today: today is no longer projected
        assertThat(line(LocalDate.of(2026, 11, 19), "360.00", true)).isEqualTo("Day 18 of 31. Next payout ~GHS560 on 2 Dec");
    }

    @Test
    void newSaverIsToldWhatDailySavingWouldGive() {
        // 27 market days x 20 = 540, minus the 20 fee
        assertThat(line(START, "0.00", false)).isEqualTo("Day 1 of 31. Save GHS20 a day for ~GHS520 on 2 Dec");
    }

    @Test
    void lastDayShowsTheExactPayout() {
        assertThat(line(END, "500.00", true)).isEqualTo("Last day of cycle. Payout GHS480 on 2 Dec");
        // Last day, not paid yet: one more day is still possible
        assertThat(line(END, "480.00", false)).isEqualTo("Day 31 of 31. Next payout ~GHS480 on 2 Dec");
    }
}
