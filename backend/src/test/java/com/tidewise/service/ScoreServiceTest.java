package com.tidewise.service;

import com.tidewise.domain.Contribution;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;

import static org.assertj.core.api.Assertions.assertThat;

class ScoreServiceTest {

    static final LocalDate TODAY = LocalDate.of(2026, 11, 30); // a Monday

    static List<Contribution> history(LocalDate from, LocalDate toExclusive, double p, long seed) {
        Random r = new Random(seed);
        List<Contribution> out = new ArrayList<>();
        for (LocalDate d = from; d.isBefore(toExclusive); d = d.plusDays(1)) {
            if (d.getDayOfWeek() == DayOfWeek.SUNDAY || r.nextDouble() > p) continue;
            Contribution c = new Contribution();
            c.setContributionDate(d);
            c.setAmount(new BigDecimal("20.00"));
            out.add(c);
        }
        return out;
    }

    Views.ScoreResult score(LocalDate joined, List<Contribution> list, int cycles) {
        LocalDate start = joined.isAfter(TODAY.minusDays(179)) ? joined : TODAY.minusDays(179);
        return ScoreService.compute(joined, start, TODAY, list, cycles);
    }

    @Test
    void steadySaverScoresStrong() {
        LocalDate joined = TODAY.minusDays(200);
        var s = score(joined, history(joined, TODAY, 1.0, 1), 6);
        assertThat(s.enoughHistory()).isTrue();
        assertThat(s.score()).isGreaterThanOrEqualTo(95);
        assertThat(s.band()).isEqualTo("A");
        assertThat(s.metrics().consistencyPct()).isEqualTo(100);
    }

    @Test
    void irregularSaverScoresLowerThanSteadyOne() {
        LocalDate joined = TODAY.minusDays(200);
        var steady = score(joined, history(joined, TODAY, 0.95, 2), 5);
        var irregular = score(joined, history(joined, TODAY, 0.45, 3), 5);
        assertThat(irregular.score()).isLessThan(steady.score() - 20);
        assertThat(irregular.tip()).contains("every market day");
    }

    @Test
    void newSaverHasNoScoreYet() {
        LocalDate joined = TODAY.minusDays(10);
        var s = score(joined, history(joined, TODAY, 1.0, 4), 0);
        assertThat(s.enoughHistory()).isFalse();
        assertThat(s.score()).isNull();
        assertThat(s.band()).isEqualTo("NEW");
    }

    @Test
    void notPayingYetTodayIsNotPenalised() {
        LocalDate joined = TODAY.minusDays(90);
        var list = history(joined, TODAY, 1.0, 5); // everything up to yesterday, nothing today
        assertThat(score(joined, list, 2).metrics().consistencyPct()).isEqualTo(100);
    }

    @Test
    void savingOnSundayCountsAsAMarketDayNotAsAnExtra() {
        LocalDate joined = TODAY.minusDays(60);
        var list = history(joined, TODAY, 1.0, 6);
        Contribution sunday = new Contribution();
        sunday.setContributionDate(TODAY.minusDays(1)); // 29 Nov 2026 is a Sunday
        sunday.setAmount(new BigDecimal("20.00"));
        list.add(sunday);
        var m = score(joined, list, 1).metrics();
        assertThat(m.daysSaved()).isLessThanOrEqualTo(m.marketDays());
        assertThat(m.consistencyPct()).isEqualTo(100);
    }

    @Test
    void paymentsWithAnOpenDisputeAreLeftOutOfTheScore() {
        LocalDate joined = TODAY.minusDays(60);
        var list = history(joined, TODAY, 1.0, 9);
        long id = 1;
        for (Contribution c : list) c.setId(id++);
        // Dispute the last 10 payments: those days no longer count as saved
        java.util.Set<Long> disputed = new java.util.HashSet<>();
        for (int i = list.size() - 10; i < list.size(); i++) disputed.add(list.get(i).getId());

        var full = score(joined, list, 1);
        var counted = ScoreService.withoutDisputed(list, disputed);
        var withDispute = score(joined, counted, 1);

        assertThat(counted).hasSize(list.size() - 10);
        assertThat(withDispute.metrics().daysSaved()).isEqualTo(full.metrics().daysSaved() - 10);
        assertThat(withDispute.metrics().consistencyPct()).isLessThan(full.metrics().consistencyPct());
        assertThat(ScoreService.withoutDisputed(list, java.util.Set.of())).isSameAs(list);
    }

    @Test
    void momoVerifiedPctIsTheShareOfCountedPaymentsConfirmedByMoMo() {
        LocalDate joined = TODAY.minusDays(60);
        var list = history(joined, TODAY, 1.0, 10);
        for (int i = 0; i < list.size(); i++) {
            Contribution c = list.get(i);
            if (i % 4 == 0) { // every 4th payment came in by MoMo, with an MTN reference
                c.setMethod(com.tidewise.domain.PaymentMethod.MOMO);
                c.setMomoReferenceId("ref-" + i);
            } else {
                c.setMethod(com.tidewise.domain.PaymentMethod.CASH);
            }
        }
        long momo = list.stream().filter(c -> c.getMethod() == com.tidewise.domain.PaymentMethod.MOMO).count();
        var s = score(joined, list, 1);
        assertThat(s.momoVerifiedPct()).isEqualTo((int) Math.round(100.0 * momo / list.size()));
        // Informational only: the same history scores the same whether paid by cash or MoMo
        list.forEach(c -> { c.setMethod(com.tidewise.domain.PaymentMethod.CASH); c.setMomoReferenceId(null); });
        var cash = score(joined, list, 1);
        assertThat(cash.momoVerifiedPct()).isZero();
        assertThat(cash.score()).isEqualTo(s.score());
        // Nothing counted yet: no ratio
        assertThat(score(TODAY.minusDays(3), List.of(), 0).momoVerifiedPct()).isNull();
    }

    @Test
    void scoreScreenOnUssdStaysUnder160EvenWithTheLongestTexts() {
        var base = score(TODAY.minusDays(200), history(TODAY.minusDays(200), TODAY, 1.0, 11), 6);
        var worst = new Views.ScoreResult(100, "C", "Building a record", true, base.summary(),
                "Savings dropped recently. Getting back to the usual amount will help.", base.factors(),
                new Views.ScoreMetrics(base.metrics().windowStart(), base.metrics().windowEnd(), 1, 1, 100, 1, 1, 6,
                        base.metrics().savedInWindow(), base.metrics().avgMonthlySaved(), 6), 100, 0, 0);
        String screen = "END " + UssdService.scoreScreen(worst);
        assertThat(screen.length()).isLessThan(160);
        assertThat(screen).contains("100% verified by MoMo");
    }

    @Test
    void decliningSaverLosesTrendPoints() {
        LocalDate joined = TODAY.minusDays(180);
        var list = history(joined, TODAY.minusDays(56), 1.0, 7);
        list.addAll(history(TODAY.minusDays(56), TODAY, 0.4, 8));
        var trend = score(joined, list, 4).factors().stream().filter(f -> f.key().equals("trend")).findFirst().orElseThrow();
        assertThat(trend.points()).isLessThan(5);
        assertThat(trend.detail()).contains("less");
    }
}
