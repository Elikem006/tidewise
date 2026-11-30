package com.tidewise.service;

import com.tidewise.common.Money;
import com.tidewise.domain.Contribution;
import com.tidewise.domain.PaymentMethod;
import com.tidewise.domain.Trader;
import com.tidewise.domain.TxStatus;
import com.tidewise.repo.ContributionRepository;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.time.temporal.TemporalAdjusters;
import java.util.*;
import java.util.stream.Collectors;

/**
 * The TideWise score (0–100): how reliably a trader saves, from her last 6 months of susu records.
 *
 * Deliberately simple and explainable — a loan officer (or a judge) can check every point:
 *   Consistency  45  share of market days (Mon–Sat) she saved
 *   Regularity   20  how steady her weekly totals are
 *   Tenure       15  how long she has been saving (full marks at 6 months)
 *   Trend        10  saving as much as or more than before
 *   Cycles       10  susu cycles completed and paid out (full marks at 4)
 *
 * It describes saving behaviour. It is not a credit decision — the lender still decides.
 */
@Service
public class ScoreService {

    static final int WINDOW_DAYS = 180;
    static final int MIN_MARKET_DAYS = 24;  // ~4 weeks
    static final int MIN_DAYS_SAVED = 12;

    private final ContributionRepository contributions;
    private final CycleService cycles;
    private final DisputeService disputes;
    private final Clock clock;

    public ScoreService(ContributionRepository contributions, CycleService cycles, DisputeService disputes, Clock clock) {
        this.contributions = contributions;
        this.cycles = cycles;
        this.disputes = disputes;
        this.clock = clock;
    }

    public Views.ScoreResult score(Trader t) {
        LocalDate today = LocalDate.now(clock);
        LocalDate start = max(t.getJoinedOn(), today.minusDays(WINDOW_DAYS - 1));
        List<Contribution> list = contributions.findByTraderIdAndStatusAndContributionDateBetweenOrderByContributionDateAsc(
                t.getId(), TxStatus.COMPLETED, start, today);
        List<Contribution> counted = withoutDisputed(list, disputes.openPaymentIds(t.getId()));
        return compute(t.getJoinedOn(), start, today, counted, cycles.completedCount(t.getId()))
                .withDisputes(disputes.openCount(t.getId()), disputes.totalCount(t.getId()));
    }

    /** A payment the trader has reported (OPEN dispute) doesn't count until the collector resolves it. */
    static List<Contribution> withoutDisputed(List<Contribution> list, Set<Long> disputedIds) {
        if (disputedIds == null || disputedIds.isEmpty()) return list;
        return list.stream().filter(c -> !disputedIds.contains(c.getId())).toList();
    }

    /** Pure function of the inputs, so it is easy to unit test. */
    static Views.ScoreResult compute(LocalDate joinedOn, LocalDate start, LocalDate today,
                                     List<Contribution> completed, int cyclesCompleted) {
        Map<LocalDate, BigDecimal> byDay = new TreeMap<>();
        for (Contribution c : completed) byDay.merge(c.getContributionDate(), c.getAmount(), BigDecimal::add);
        Set<LocalDate> savedDays = byDay.keySet();
        boolean paidToday = savedDays.contains(today);

        // Today only counts against her once the day is over.
        LocalDate lastCounted = paidToday ? today : today.minusDays(1);
        // Market days are Mon–Sat, plus any Sunday she actually saved on (some markets open Sundays).
        List<LocalDate> marketDays = marketDays(start, lastCounted, savedDays);
        int daysSaved = (int) marketDays.stream().filter(savedDays::contains).count();
        double consistency = marketDays.isEmpty() ? 0 : (double) daysSaved / marketDays.size();

        // Streaks over market days.
        int longest = 0, run = 0;
        for (LocalDate d : marketDays) {
            run = savedDays.contains(d) ? run + 1 : 0;
            longest = Math.max(longest, run);
        }
        int current = 0;
        for (int i = marketDays.size() - 1; i >= 0 && savedDays.contains(marketDays.get(i)); i--) current++;

        // Weekly totals over full weeks only (Mon–Sun) inside the window.
        List<BigDecimal> weeks = new ArrayList<>();
        LocalDate wk = start.with(TemporalAdjusters.nextOrSame(DayOfWeek.MONDAY));
        while (!wk.plusDays(6).isAfter(today.minusDays(1))) {
            LocalDate from = wk, to = wk.plusDays(6);
            weeks.add(byDay.entrySet().stream()
                    .filter(e -> !e.getKey().isBefore(from) && !e.getKey().isAfter(to))
                    .map(Map.Entry::getValue).reduce(BigDecimal.ZERO, BigDecimal::add));
            wk = wk.plusWeeks(1);
        }

        double regularity = 0.5, cv = -1;
        if (weeks.size() >= 3) {
            double mean = weeks.stream().mapToDouble(BigDecimal::doubleValue).average().orElse(0);
            if (mean <= 0) {
                regularity = 0;
            } else {
                double var = weeks.stream().mapToDouble(w -> Math.pow(w.doubleValue() - mean, 2)).average().orElse(0);
                cv = Math.sqrt(var) / mean;
                regularity = clamp(1 - cv);
            }
        }

        double trend = 0.6, ratio = Double.NaN;
        if (weeks.size() >= 6) {
            int n = Math.min(8, weeks.size() / 2);
            double recent = avg(weeks.subList(weeks.size() - n, weeks.size()));
            double prior = avg(weeks.subList(weeks.size() - 2 * n, weeks.size() - n));
            ratio = prior <= 0 ? (recent > 0 ? 1.5 : 1.0) : recent / prior;
            trend = ratio >= 1 ? 1.0 : clamp(1 - (1 - ratio) * 2);
        }

        int tenureMonths = (int) ChronoUnit.MONTHS.between(joinedOn, today);
        double tenure = clamp(tenureMonths / 6.0);
        double cyclesScore = clamp(cyclesCompleted / 4.0);

        int pC = (int) Math.round(45 * consistency);
        int pR = (int) Math.round(20 * regularity);
        int pT = (int) Math.round(15 * tenure);
        int pTr = (int) Math.round(10 * trend);
        int pCy = (int) Math.round(10 * cyclesScore);
        int score = pC + pR + pT + pTr + pCy;

        BigDecimal savedInWindow = Money.of(byDay.values().stream().reduce(BigDecimal.ZERO, BigDecimal::add));
        long windowDays = ChronoUnit.DAYS.between(start, today) + 1;
        BigDecimal avgMonthly = windowDays <= 0 ? Money.ZERO
                : savedInWindow.multiply(BigDecimal.valueOf(30)).divide(BigDecimal.valueOf(windowDays), 2, RoundingMode.HALF_UP);
        int consistencyPct = (int) Math.round(consistency * 100);

        List<Views.ScoreFactor> factors = List.of(
                new Views.ScoreFactor("consistency", "Consistency",
                        "Saved on " + consistencyPct + "% of market days (" + daysSaved + " of " + marketDays.size() + ")", pC, 45),
                new Views.ScoreFactor("regularity", "Regularity", regularityText(weeks.size(), cv), pR, 20),
                new Views.ScoreFactor("tenure", "History length",
                        tenureMonths < 1 ? "Saving for less than a month" : "Saving for " + tenureMonths + " month" + (tenureMonths == 1 ? "" : "s"), pT, 15),
                new Views.ScoreFactor("trend", "Trend", trendText(ratio), pTr, 10),
                new Views.ScoreFactor("cycles", "Completed cycles",
                        cyclesCompleted + " susu cycle" + (cyclesCompleted == 1 ? "" : "s") + " completed and paid out", pCy, 10));

        boolean enough = marketDays.size() >= MIN_MARKET_DAYS && daysSaved >= MIN_DAYS_SAVED;
        String band, label;
        if (!enough) { band = "NEW"; label = "New saver"; }
        else if (score >= 85) { band = "A"; label = "Strong saver"; }
        else if (score >= 70) { band = "B"; label = "Reliable saver"; }
        else if (score >= 55) { band = "C"; label = "Building a record"; }
        else { band = "D"; label = "Irregular saver"; }

        String summary = enough
                ? "Saved on " + consistencyPct + "% of market days over " + Math.max(1, Math.round(windowDays / 30.0))
                  + " months, " + Money.ghs(savedInWindow) + " in total"
                : "Only " + daysSaved + " saving day" + (daysSaved == 1 ? "" : "s") + " so far. A score needs about 4 weeks of history.";

        Views.ScoreFactor weakest = factors.stream()
                .min(Comparator.comparingDouble(f -> (double) f.points() / f.maxPoints()))
                .orElseThrow();
        String tip = enough ? tipFor(weakest.key()) : "Keep paying every market day. Your score appears after about 4 weeks.";

        Views.ScoreMetrics metrics = new Views.ScoreMetrics(start, today, marketDays.size(), daysSaved, consistencyPct,
                current, longest, tenureMonths, savedInWindow, avgMonthly, cyclesCompleted);
        return new Views.ScoreResult(enough ? score : null, band, label, enough, summary, tip, factors, metrics,
                momoVerifiedPct(completed), 0, 0);
    }

    /**
     * Share of counted payments confirmed by MTN MoMo (the money really moved, with a MoMo reference),
     * as opposed to cash entries only the collector vouches for. null when nothing is counted yet.
     */
    static Integer momoVerifiedPct(List<Contribution> counted) {
        if (counted.isEmpty()) return null;
        long momo = counted.stream()
                .filter(c -> c.getMethod() == PaymentMethod.MOMO && c.getMomoReferenceId() != null)
                .count();
        return (int) Math.round(100.0 * momo / counted.size());
    }

    static List<LocalDate> marketDays(LocalDate from, LocalDate to, Set<LocalDate> savedDays) {
        List<LocalDate> days = new ArrayList<>();
        for (LocalDate d = from; !d.isAfter(to); d = d.plusDays(1)) {
            if (d.getDayOfWeek() != DayOfWeek.SUNDAY || savedDays.contains(d)) days.add(d);
        }
        return days;
    }

    private static String regularityText(int weeks, double cv) {
        if (weeks < 3) return "Not enough full weeks yet";
        if (cv < 0) return "No savings in recent weeks";
        if (cv <= 0.15) return "Weekly savings are very steady";
        if (cv <= 0.35) return "Weekly savings are fairly steady";
        if (cv <= 0.6) return "Weekly savings go up and down";
        return "Weekly savings vary a lot";
    }

    private static String trendText(double ratio) {
        if (Double.isNaN(ratio)) return "Not enough history to see a trend";
        int pct = (int) Math.round((ratio - 1) * 100);
        if (pct >= 10) return "Saving " + pct + "% more than in earlier weeks";
        if (pct > -10) return "Saving about the same as in earlier weeks";
        return "Saving " + (-pct) + "% less than in earlier weeks";
    }

    private static String tipFor(String key) {
        return switch (key) {
            case "consistency" -> "Pay every market day. Missed days lower the score the most.";
            case "regularity" -> "Try to save a similar amount every week.";
            case "tenure" -> "Keep going. The score grows as the history gets longer.";
            case "trend" -> "Savings dropped recently. Getting back to the usual amount will help.";
            default -> "Complete the full susu cycle before taking the payout.";
        };
    }

    private static double avg(List<BigDecimal> xs) {
        return xs.stream().mapToDouble(BigDecimal::doubleValue).average().orElse(0);
    }

    private static double clamp(double v) {
        return Math.max(0, Math.min(1, v));
    }

    private static LocalDate max(LocalDate a, LocalDate b) {
        return a.isAfter(b) ? a : b;
    }

    /** Groups for the statement: completed contributions by day. */
    static Map<LocalDate, BigDecimal> byDay(List<Contribution> list) {
        return list.stream().collect(Collectors.groupingBy(Contribution::getContributionDate, TreeMap::new,
                Collectors.reducing(BigDecimal.ZERO, Contribution::getAmount, BigDecimal::add)));
    }
}
