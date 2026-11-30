package com.tidewise.service;

import com.tidewise.common.ApiException;
import com.tidewise.common.Money;
import com.tidewise.domain.*;
import com.tidewise.repo.ContributionRepository;
import com.tidewise.repo.PayoutRepository;
import com.tidewise.repo.SavingsCycleRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Optional;

/**
 * Susu cycles. Each trader always has at most one OPEN cycle. When its end date passes,
 * it becomes DUE (waiting for payout) and a new cycle opens the next day, so money is never
 * mixed between months.
 */
@Service
public class CycleService {

    private final SavingsCycleRepository cycles;
    private final ContributionRepository contributions;
    private final PayoutRepository payouts;
    private final Clock clock;

    public CycleService(SavingsCycleRepository cycles, ContributionRepository contributions, PayoutRepository payouts,
                        Clock clock) {
        this.cycles = cycles;
        this.contributions = contributions;
        this.payouts = payouts;
        this.clock = clock;
    }

    /** The cycle a payment made on {@code date} belongs to. Rolls cycles forward as needed. */
    @Transactional
    public SavingsCycle cycleFor(Trader trader, LocalDate date) {
        rollOver(trader, date);
        return cycles.findFirstByTraderIdAndStatusOrderByStartDateDesc(trader.getId(), CycleStatus.OPEN)
                .orElseGet(() -> open(trader, date));
    }

    /**
     * Marks ended OPEN cycles as DUE and opens the next one. Cycles stay back-to-back
     * (next starts the day after the last ended); a long absence skips whole empty cycles.
     */
    @Transactional
    public void rollOver(Trader trader, LocalDate today) {
        Optional<SavingsCycle> openOpt = cycles.findFirstByTraderIdAndStatusOrderByStartDateDesc(trader.getId(), CycleStatus.OPEN);
        if (openOpt.isEmpty()) return;
        SavingsCycle open = openOpt.get();
        if (!open.getEndDate().isBefore(today)) return;

        BigDecimal total = contributions.sumCompletedInCycle(open.getId());
        int len = trader.getCollector().getCycleLengthDays();
        LocalDate nextStart = open.getEndDate().plusDays(1);
        if (total.signum() == 0) {
            // Nothing saved: no payout is owed, so just stretch this empty cycle forward instead of creating debt.
            while (nextStart.plusDays(len - 1).isBefore(today)) nextStart = nextStart.plusDays(len);
            open.setStartDate(nextStart);
            open.setEndDate(nextStart.plusDays(len - 1));
            cycles.save(open);
            return;
        }
        open.setStatus(CycleStatus.DUE);
        open.setTotalSaved(Money.of(total));
        open.setFee(feeFor(trader, total));
        open.setPayoutAmount(Money.of(total.subtract(open.getFee())));
        cycles.save(open);

        while (nextStart.plusDays(len - 1).isBefore(today)) nextStart = nextStart.plusDays(len);
        open(trader, nextStart);
    }

    public SavingsCycle open(Trader trader, LocalDate start) {
        SavingsCycle c = new SavingsCycle();
        c.setTrader(trader);
        c.setStartDate(start);
        c.setEndDate(start.plusDays(trader.getCollector().getCycleLengthDays() - 1));
        c.setStatus(CycleStatus.OPEN);
        return cycles.save(c);
    }

    /** Collector's commission for a cycle. Never more than what was saved. */
    public BigDecimal feeFor(Trader trader, BigDecimal total) {
        if (total == null || total.signum() <= 0) return Money.ZERO;
        Collector col = trader.getCollector();
        BigDecimal fee;
        if (col.getFeePolicy() == FeePolicy.PERCENT && col.getFeePercent() != null) {
            fee = total.multiply(col.getFeePercent()).divide(BigDecimal.valueOf(100), 2, RoundingMode.HALF_UP);
        } else {
            fee = trader.getDailyAmount();
        }
        return Money.of(fee.min(total));
    }

    public Views.CycleView view(SavingsCycle c) {
        BigDecimal total = c.getStatus() == CycleStatus.OPEN || c.getTotalSaved() == null
                ? Money.of(contributions.sumCompletedInCycle(c.getId()))
                : c.getTotalSaved();
        long days = contributions.countDaysSavedInCycle(c.getId());
        BigDecimal fee = c.getFee() != null ? c.getFee() : feeFor(c.getTrader(), total);
        BigDecimal payout = c.getPayoutAmount() != null ? c.getPayoutAmount() : Money.of(total.subtract(fee));
        int daysLeft = c.getStatus() == CycleStatus.OPEN
                ? (int) Math.max(0, ChronoUnit.DAYS.between(LocalDate.now(clock), c.getEndDate()))
                : 0;
        // A DUE cycle may already have a payout under way (MoMo waiting for MTN): the app must not offer "Pay out" again.
        String payoutStatus = c.getStatus() == CycleStatus.OPEN || c.getId() == null ? null
                : payouts.findByCycleId(c.getId()).map(p -> p.getStatus().name()).orElse(null);
        return new Views.CycleView(c.getId(), c.getStartDate(), c.getEndDate(), c.getStatus().name(),
                total, days, fee, payout, daysLeft, payoutStatus);
    }

    /** Read-only: the open cycle if any (no rollover side effects) — used by USSD lookups. */
    public Optional<SavingsCycle> currentOpen(Long traderId) {
        return cycles.findFirstByTraderIdAndStatusOrderByStartDateDesc(traderId, CycleStatus.OPEN);
    }

    public List<SavingsCycle> due(Long traderId) {
        return cycles.findByTraderIdAndStatusOrderByStartDateAsc(traderId, CycleStatus.DUE);
    }

    public List<SavingsCycle> all(Long traderId) {
        return cycles.findByTraderIdOrderByStartDateAsc(traderId);
    }

    public int completedCount(Long traderId) {
        return (int) cycles.countByTraderIdAndStatus(traderId, CycleStatus.PAID_OUT);
    }

    /**
     * Picks what to pay out: the oldest DUE cycle, or — if none is due — the open cycle
     * closed early (a trader needing her money mid-month is normal in susu).
     */
    @Transactional
    public SavingsCycle closeForPayout(Trader trader, LocalDate today) {
        rollOver(trader, today);
        List<SavingsCycle> due = due(trader.getId());
        if (!due.isEmpty()) return due.get(0);

        SavingsCycle open = currentOpen(trader.getId())
                .orElseThrow(() -> ApiException.badRequest(trader.getName() + " has nothing saved to pay out yet."));
        BigDecimal total = contributions.sumCompletedInCycle(open.getId());
        if (total.signum() <= 0) throw ApiException.badRequest(trader.getName() + " has nothing saved to pay out yet.");
        open.setEndDate(today);
        open.setStatus(CycleStatus.DUE);
        open.setTotalSaved(Money.of(total));
        open.setFee(feeFor(trader, total));
        open.setPayoutAmount(Money.of(total.subtract(open.getFee())));
        cycles.save(open);
        open(trader, today); // anything she pays later today starts the new cycle
        return open;
    }

    public SavingsCycle save(SavingsCycle c) {
        return cycles.save(c);
    }
}
