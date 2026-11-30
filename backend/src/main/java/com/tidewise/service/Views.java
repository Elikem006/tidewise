package com.tidewise.service;

import com.fasterxml.jackson.annotation.JsonInclude;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

/** Response shapes for the API. Records, so they are immutable and serialise cleanly. */
public final class Views {

    private Views() {}

    public record CollectorView(Long id, String name, String phone, String market,
                                String feePolicy, BigDecimal feePercent, int cycleLengthDays, long traderCount) {}

    public record AuthResponse(String token, long expiresInSeconds, CollectorView collector) {}

    /** payoutStatus: PENDING / COMPLETED / FAILED once a payout exists for this cycle; null otherwise. */
    public record CycleView(Long id, LocalDate startDate, LocalDate endDate, String status,
                            BigDecimal totalSaved, long daysSaved, BigDecimal fee, BigDecimal payoutAmount,
                            int daysLeft, String payoutStatus) {}

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record ContributionView(Long id, Long traderId, String traderName, BigDecimal amount, String method,
                                   String status, LocalDate date, Instant recordedAt, String receiptCode,
                                   String failureReason) {}

    public record TraderSummary(Long id, String name, String phone, String market, String goods,
                                BigDecimal dailyAmount, boolean paidToday, BigDecimal todayAmount,
                                String todayStatus, CycleView currentCycle, int cyclesDue,
                                Integer score, String scoreBand) {}

    public record TraderDetail(TraderSummary summary, LocalDate joinedOn, boolean pinSet,
                               BigDecimal totalSavedAllTime, List<ContributionView> recent,
                               List<CycleView> dueCycles, ScoreResult score) {}

    public record RecordResult(ContributionView contribution, CycleView cycle, String smsPreview, String message) {}

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record PayoutView(Long id, Long cycleId, BigDecimal grossAmount, BigDecimal fee, BigDecimal netAmount,
                             String method, String status, Instant createdAt, String message) {}

    public record DaySummary(LocalDate date, int tradersTotal, int tradersPaid, BigDecimal cashCollected,
                             BigDecimal momoCollected, BigDecimal pendingMomo, int contributions,
                             List<String> notYetPaid, List<ContributionView> entries) {}

    // ── Score ────────────────────────────────────────────────────────────

    public record ScoreFactor(String key, String label, String detail, int points, int maxPoints) {}

    public record ScoreMetrics(LocalDate windowStart, LocalDate windowEnd, int marketDays, int daysSaved,
                               int consistencyPct, int currentStreak, int longestStreak, int tenureMonths,
                               BigDecimal savedInWindow, BigDecimal avgMonthlySaved, int cyclesCompleted) {}

    /**
     * momoVerifiedPct: share of the counted payments (score window) confirmed through MTN MoMo rather than
     * recorded as cash by the collector; null when there are none. Informational only, not a score factor.
     * openDisputes / totalDisputes: the trader's problem reports. Payments with an OPEN report are left out
     * of the score until the collector resolves them.
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record ScoreResult(Integer score, String band, String bandLabel, boolean enoughHistory,
                              String summary, String tip, List<ScoreFactor> factors, ScoreMetrics metrics,
                              Integer momoVerifiedPct, int openDisputes, int totalDisputes) {

        public ScoreResult withDisputes(long open, long total) {
            return new ScoreResult(score, band, bandLabel, enoughHistory, summary, tip, factors, metrics,
                    momoVerifiedPct, (int) open, (int) total);
        }
    }

    // ── Disputes ─────────────────────────────────────────────────────────

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record DisputeView(Long id, Long contributionId, String receiptCode, BigDecimal amount, String method,
                              LocalDate paymentDate, Long traderId, String traderName, String reason,
                              String reasonLabel, String status, Instant createdAt, Instant resolvedAt,
                              String resolutionNote) {}

    // ── Statement (what a lender sees) ───────────────────────────────────

    public record MonthRow(String month, String label, int marketDays, int daysSaved, BigDecimal total) {}

    public record WeekRow(LocalDate weekStart, int daysSaved, BigDecimal total) {}

    /** One saved day — drawn as a ticked box on the digital susu card. */
    public record DayRow(LocalDate date, BigDecimal total) {}

    public record CycleRow(LocalDate startDate, LocalDate endDate, String status, BigDecimal totalSaved,
                           BigDecimal fee, BigDecimal payoutAmount, String payoutMethod) {}

    public record Statement(String statementRef, Instant generatedAt, String traderName, String phone,
                            String market, String goods, BigDecimal dailyAmount, LocalDate memberSince,
                            String collectorName, String collectorMarket, BigDecimal totalSavedAllTime,
                            ScoreResult score, List<MonthRow> months, List<WeekRow> weeks, List<DayRow> days,
                            List<CycleRow> cycles, String disclaimer) {}

    public record LenderView(Statement statement, Instant accessExpiresAt, int timesViewed) {}

    public record SmsView(Long id, String to, String kind, String body, String status, Instant createdAt) {}
}
