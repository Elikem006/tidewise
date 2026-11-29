package com.tidewise.service;

import com.tidewise.common.Money;
import com.tidewise.common.PhoneNumbers;
import com.tidewise.domain.*;
import com.tidewise.repo.ContributionRepository;
import com.tidewise.repo.PayoutRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.time.format.TextStyle;
import java.time.temporal.TemporalAdjusters;
import java.util.*;

/** The verified savings history a trader can share with a bank or MFI. */
@Service
public class StatementService {

    private static final DateTimeFormatter REF = DateTimeFormatter.ofPattern("yyyyMMddHHmm");

    private final ContributionRepository contributions;
    private final PayoutRepository payouts;
    private final CycleService cycles;
    private final ScoreService scores;
    private final Clock clock;

    public StatementService(ContributionRepository contributions, PayoutRepository payouts, CycleService cycles,
                            ScoreService scores, Clock clock) {
        this.contributions = contributions;
        this.payouts = payouts;
        this.cycles = cycles;
        this.scores = scores;
        this.clock = clock;
    }

    @Transactional
    public Views.Statement build(Trader t) {
        LocalDate today = LocalDate.now(clock);
        cycles.rollOver(t, today);
        List<Contribution> all = contributions.findByTraderIdAndStatusAndContributionDateBetweenOrderByContributionDateAsc(
                t.getId(), TxStatus.COMPLETED, t.getJoinedOn(), today);
        Map<LocalDate, BigDecimal> byDay = ScoreService.byDay(all);

        // Month by month, from the month she joined.
        List<Views.MonthRow> months = new ArrayList<>();
        YearMonth ym = YearMonth.from(t.getJoinedOn());
        while (!ym.isAfter(YearMonth.from(today))) {
            LocalDate from = max(ym.atDay(1), t.getJoinedOn());
            LocalDate to = min(ym.atEndOfMonth(), today);
            int market = ScoreService.marketDays(from, to, byDay.keySet()).size();
            int saved = 0;
            BigDecimal total = BigDecimal.ZERO;
            for (var e : byDay.entrySet()) {
                if (!e.getKey().isBefore(from) && !e.getKey().isAfter(to)) {
                    saved++;
                    total = total.add(e.getValue());
                }
            }
            months.add(new Views.MonthRow(ym.toString(),
                    ym.getMonth().getDisplayName(TextStyle.SHORT, Locale.ENGLISH) + " " + ym.getYear(),
                    market, saved, Money.of(total)));
            ym = ym.plusMonths(1);
        }

        // Last 26 weeks, for the chart.
        List<Views.WeekRow> weeks = new ArrayList<>();
        LocalDate firstWeek = max(today.minusWeeks(25).with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)),
                t.getJoinedOn().with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)));
        for (LocalDate wk = firstWeek; !wk.isAfter(today); wk = wk.plusWeeks(1)) {
            LocalDate from = wk, to = wk.plusDays(6);
            int saved = 0;
            BigDecimal total = BigDecimal.ZERO;
            for (var e : byDay.entrySet()) {
                if (!e.getKey().isBefore(from) && !e.getKey().isAfter(to)) {
                    saved++;
                    total = total.add(e.getValue());
                }
            }
            weeks.add(new Views.WeekRow(wk, saved, Money.of(total)));
        }

        LocalDate cardStart = weeks.isEmpty() ? today : weeks.get(0).weekStart();
        List<Views.DayRow> days = byDay.entrySet().stream()
                .filter(e -> !e.getKey().isBefore(cardStart))
                .map(e -> new Views.DayRow(e.getKey(), Money.of(e.getValue())))
                .toList();

        Map<Long, Payout> payoutByCycle = new HashMap<>();
        for (Payout p : payouts.findByTraderIdOrderByCreatedAtAsc(t.getId())) payoutByCycle.put(p.getCycle().getId(), p);
        List<Views.CycleRow> cycleRows = cycles.all(t.getId()).stream().map(c -> {
            Views.CycleView v = cycles.view(c);
            Payout p = payoutByCycle.get(c.getId());
            return new Views.CycleRow(c.getStartDate(), c.getEndDate(), c.getStatus().name(), v.totalSaved(), v.fee(),
                    v.payoutAmount(), p == null || p.getStatus() != TxStatus.COMPLETED ? null : p.getMethod().name());
        }).toList();

        BigDecimal totalAll = Money.of(byDay.values().stream().reduce(BigDecimal.ZERO, BigDecimal::add));
        Collector col = t.getCollector();
        return new Views.Statement(
                "TWS-" + t.getId() + "-" + REF.format(LocalDateTime.now(clock)),
                Instant.now(clock), t.getName(), PhoneNumbers.mask(t.getPhone()), t.getMarket(), t.getGoods(),
                t.getDailyAmount(), t.getJoinedOn(), col.getName(), col.getMarket(), totalAll,
                scores.score(t), months, weeks, days, cycleRows,
                "Each payment was recorded by the collector when it was made and confirmed to the trader by SMS. "
                        + "The TideWise score describes saving behaviour only; it is not a credit decision.");
    }

    private static LocalDate max(LocalDate a, LocalDate b) { return a.isAfter(b) ? a : b; }
    private static LocalDate min(LocalDate a, LocalDate b) { return a.isBefore(b) ? a : b; }
}
