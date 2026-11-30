package com.tidewise.service;

import com.tidewise.common.Codes;
import com.tidewise.common.Money;
import com.tidewise.common.PhoneNumbers;
import com.tidewise.common.RateLimiter;
import com.tidewise.domain.*;
import com.tidewise.repo.ContributionRepository;
import com.tidewise.repo.PayoutRepository;
import com.tidewise.repo.TraderRepository;
import com.tidewise.sms.SmsService;
import com.tidewise.sms.SmsTemplates;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.DayOfWeek;
import java.time.Duration;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.function.UnaryOperator;

/**
 * The trader's side of TideWise, on any phone. Africa's Talking sends the whole input path
 * so far in "text" (e.g. "4*1*1234*2"), and we answer "CON ..." (keep the session open)
 * or "END ..." (close it). Every screen stays under 160 characters (one SMS-sized page on any phone).
 *
 *   1 My savings      — this cycle's total, fee and payout date
 *   2 Last payments   — last 5 payments with receipt codes
 *   3 Check a receipt — confirms a receipt code is real (stops fake or missing entries)
 *   4 Share with bank — PIN-protected: create a share code, stop sharing, see who viewed
 *   5 My score        — TideWise score and one tip
 *   6 Report a problem — dispute one payment by its receipt code; the collector is told by SMS
 */
@Service
public class UssdService {

    /** Screens must stay under 160 characters, including the "CON "/"END " prefix. */
    static final int MAX_LEN = 159;
    private static final int PIN_MAX_FAILURES = 3;
    private static final long PIN_LOCK_MS = Duration.ofMinutes(30).toMillis();
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("dd/MM");
    private static final DateTimeFormatter PAYOUT_DAY = DateTimeFormatter.ofPattern("d MMM", Locale.ENGLISH);
    private static final DateTimeFormatter DAY_TIME = DateTimeFormatter.ofPattern("dd/MM HH:mm").withZone(ZoneId.of("Africa/Accra"));

    private final TraderRepository traders;
    private final ContributionRepository contributions;
    private final PayoutRepository payouts;
    private final CycleService cycles;
    private final ScoreService scores;
    private final ShareService shares;
    private final DisputeService disputes;
    private final SmsService sms;
    private final SmsTemplates templates;
    private final PasswordEncoder encoder;
    private final RateLimiter limiter;
    private final Clock clock;

    public UssdService(TraderRepository traders, ContributionRepository contributions, PayoutRepository payouts, CycleService cycles,
                       ScoreService scores, ShareService shares, DisputeService disputes, SmsService sms, SmsTemplates templates,
                       PasswordEncoder encoder, RateLimiter limiter, Clock clock) {
        this.traders = traders;
        this.contributions = contributions;
        this.payouts = payouts;
        this.cycles = cycles;
        this.scores = scores;
        this.shares = shares;
        this.disputes = disputes;
        this.sms = sms;
        this.templates = templates;
        this.encoder = encoder;
        this.limiter = limiter;
        this.clock = clock;
    }

    @Transactional
    public String handle(String phoneNumber, String text) {
        String phone = PhoneNumbers.tryNormalize(phoneNumber);
        Optional<Trader> found = phone == null ? Optional.empty() : traders.findByPhone(phone);
        if (found.isEmpty() || !found.get().isActive()) {
            return end("This number is not registered with TideWise. Ask your susu collector to register you.");
        }
        Trader t = found.get();
        cycles.rollOver(t, LocalDate.now(clock));

        String[] in = (text == null || text.isBlank()) ? new String[0] : text.trim().split("\\*", -1);
        if (in.length == 0) return mainMenu(t);

        return switch (in[0]) {
            case "1" -> balance(t);
            case "2" -> recent(t);
            case "3" -> receipt(t, in);
            case "4" -> sharing(t, in);
            case "5" -> score(t);
            case "6" -> report(t, in);
            default -> end("Invalid choice. Please dial again.");
        };
    }

    private String mainMenu(Trader t) {
        return con("TideWise Susu - " + Names.first(t.getName()) + "\n1. My savings\n2. Last payments\n3. Check a receipt\n4. Share with a bank\n5. My score\n6. Report a problem");
    }

    // ── 1. Balance ──────────────────────────────────────────────────────

    private String balance(Trader t) {
        StringBuilder sb = new StringBuilder();
        LocalDate today = LocalDate.now(clock);
        Optional<SavingsCycle> open = cycles.currentOpen(t.getId());
        if (open.isPresent()) {
            Views.CycleView v = cycles.view(open.get());
            sb.append("Cycle ").append(DAY.format(v.startDate())).append("-").append(DAY.format(v.endDate())).append(": ");
            if (v.totalSaved().signum() == 0) sb.append("nothing saved yet");
            else sb.append(Money.ghsShort(v.totalSaved())).append(" in ").append(v.daysSaved())
                    .append(v.daysSaved() == 1 ? " day" : " days").append(", fee ").append(Money.ghsShort(v.fee()));
            boolean paidToday = !contributions.findByTraderIdAndContributionDateAndStatusIn(
                    t.getId(), today, List.of(TxStatus.COMPLETED, TxStatus.PENDING)).isEmpty();
            sb.append("\n").append(nextPayoutLine(today, v.startDate(), v.endDate(), v.totalSaved(), t.getDailyAmount(),
                    paidToday, total -> cycles.feeFor(t, total)));
        }
        // Finished cycles: either waiting for the collector, or a MoMo payout already on its way.
        BigDecimal ready = BigDecimal.ZERO, sending = BigDecimal.ZERO;
        for (SavingsCycle c : cycles.due(t.getId())) {
            boolean inProgress = payouts.findByCycleId(c.getId()).map(p -> p.getStatus() == TxStatus.PENDING).orElse(false);
            if (inProgress) sending = sending.add(c.getPayoutAmount());
            else ready = ready.add(c.getPayoutAmount());
        }
        if (sending.signum() > 0) {
            sb.append(sb.isEmpty() ? "" : "\n").append("Payout ").append(Money.ghsShort(sending)).append(" is on its way to your MoMo.");
        }
        if (ready.signum() > 0) {
            sb.append(sb.isEmpty() ? "" : "\n").append("Ready to collect: ").append(Money.ghsShort(ready)).append(". Ask your collector.");
        }
        if (sb.isEmpty()) sb.append("No savings recorded yet.");
        return end(sb.toString());
    }

    /**
     * "Day 18 of 31. Next payout ~GHS540 on 12 Dec": where she is in the cycle and what she gets at the end
     * if she keeps paying her daily amount every remaining market day (Mon-Sat), after the collector's fee.
     */
    static String nextPayoutLine(LocalDate today, LocalDate start, LocalDate end, BigDecimal saved, BigDecimal daily,
                                 boolean paidToday, UnaryOperator<BigDecimal> feeFor) {
        int len = (int) ChronoUnit.DAYS.between(start, end) + 1;
        int day = (int) Math.max(1, Math.min(len, ChronoUnit.DAYS.between(start, today) + 1));
        int marketDaysLeft = 0;
        for (LocalDate d = today; !d.isAfter(end); d = d.plusDays(1)) {
            if (d.getDayOfWeek() == DayOfWeek.SUNDAY) continue;
            if (d.equals(today) && paidToday) continue;
            marketDaysLeft++;
        }
        BigDecimal gross = saved.add(daily.multiply(BigDecimal.valueOf(marketDaysLeft)));
        BigDecimal net = gross.subtract(feeFor.apply(gross)).max(BigDecimal.ZERO);
        String when = PAYOUT_DAY.format(end);
        if (saved.signum() == 0) {
            return "Day " + day + " of " + len + ". Save " + Money.ghsShort(daily) + " a day for ~" + Money.ghsShort(net) + " on " + when;
        }
        if (marketDaysLeft == 0) {
            return (today.equals(end) ? "Last day of cycle. " : "Day " + day + " of " + len + ". ")
                    + "Payout " + Money.ghsShort(net) + " on " + when;
        }
        return "Day " + day + " of " + len + ". Next payout ~" + Money.ghsShort(net) + " on " + when;
    }

    // ── 2. Recent payments ──────────────────────────────────────────────

    private String recent(Trader t) {
        List<Contribution> last = contributions.findTop5ByTraderIdAndStatusOrderByRecordedAtDesc(t.getId(), TxStatus.COMPLETED);
        if (last.isEmpty()) return end("No payments recorded yet.");
        StringBuilder sb = new StringBuilder("Last payments:");
        for (Contribution c : last) {
            sb.append("\n").append(DAY.format(c.getContributionDate())).append(" ")
              .append(Money.ghsShort(c.getAmount())).append(" ").append(c.getReceiptCode());
        }
        return end(sb.toString());
    }

    // ── 3. Receipt check ────────────────────────────────────────────────

    private String receipt(Trader t, String[] in) {
        if (in.length == 1) return con("Enter the receipt code from your SMS\n(e.g. TW7K3P9):");
        String code = Codes.cleanReceipt(in[1]);
        Optional<Contribution> c = contributions.findByReceiptCode(code);
        // Only her own receipts — a code never reveals someone else's payment.
        if (c.isEmpty() || !c.get().getTrader().getId().equals(t.getId())) {
            return end("Receipt " + code + " was NOT found on your account. If you paid, ask your collector for the SMS receipt, or report it to TideWise.");
        }
        Contribution x = c.get();
        String status = switch (x.getStatus()) {
            case COMPLETED -> "Valid";
            case PENDING -> "Waiting for MoMo";
            case FAILED -> "Failed - not counted";
        };
        return end(status + ": " + code + "\n" + Money.ghsShort(x.getAmount()) + " on " + DAY_TIME.format(x.getRecordedAt())
                + "\n" + (x.getMethod() == PaymentMethod.MOMO ? "Paid by MoMo" : "Paid in cash")
                + "\nCollector: " + Names.first(x.getCollector().getName()));
    }

    // ── 4. Sharing (PIN protected) ──────────────────────────────────────

    private String sharing(Trader t, String[] in) {
        if (t.getPinHash() == null) return createPin(t, in);
        if (in.length == 1) return con("Share with a bank\n1. Create a share code\n2. Stop all sharing\n3. Who viewed my record");
        String choice = in[1];
        if (!List.of("1", "2", "3").contains(choice)) return end("Invalid choice. Please dial again.");
        if (in.length == 2) return con("Enter your 4-digit PIN:");
        String pinCheck = checkPin(t, in[2]);
        if (pinCheck != null) return pinCheck;

        switch (choice) {
            case "1" -> {
                if (in.length == 3) return con("Share for how long?\n1. 7 days\n2. 30 days");
                int days = "1".equals(in[3]) ? 7 : "2".equals(in[3]) ? 30 : -1;
                if (days < 0) return end("Invalid choice. Please dial again.");
                ShareGrant g = shares.create(t, days);
                return end("Your share code: " + g.getCode() + "\nGive it only to the bank you choose. Valid " + days
                        + " days. We sent it by SMS too. You will get an SMS each time it is used.");
            }
            case "2" -> {
                int n = shares.revokeAll(t);
                return end(n == 0 ? "You were not sharing your record with anyone." : "Done. " + n + " share code" + (n == 1 ? "" : "s") + " stopped. No bank can see your record now.");
            }
            default -> {
                List<LenderAccess> views = shares.recentViews(t);
                if (views.isEmpty()) return end("No bank has viewed your record.");
                StringBuilder sb = new StringBuilder("Viewed by:");
                views.stream().limit(4).forEach(v -> sb.append("\n").append(DAY.format(v.getViewedAt().atZone(ZoneId.of("Africa/Accra"))))
                        .append(" ").append(v.getLenderName()));
                return end(sb.toString());
            }
        }
    }

    private String createPin(Trader t, String[] in) {
        if (in.length == 1) return con("To protect your record, create a 4-digit PIN.\nDo not use your MoMo PIN.\nEnter new PIN:");
        if (!in[1].matches("\\d{4}")) return end("A PIN must be 4 digits. Please dial again.");
        if (in.length == 2) return con("Enter the same PIN again:");
        if (!in[1].equals(in[2])) return end("The PINs did not match. Please dial again.");
        t.setPinHash(encoder.encode(in[1]));
        traders.save(t);
        sms.queue(t.getPhone(), "PIN_SET", templates.pinSet(t.getLanguage()));
        return end("PIN saved. Dial again and choose 4 to share your record with a bank.");
    }

    /** null when the PIN is right; otherwise the END screen to show. */
    private String checkPin(Trader t, String pin) {
        String key = "pin:" + t.getPhone();
        if (limiter.isBlocked(key, PIN_MAX_FAILURES, PIN_LOCK_MS)) {
            return end("Too many wrong PINs. Sharing is locked for 30 minutes.");
        }
        if (pin == null || !pin.matches("\\d{4}") || !encoder.matches(pin, t.getPinHash())) {
            limiter.recordFailure(key, PIN_LOCK_MS);
            return end("Wrong PIN. Please dial again.");
        }
        limiter.reset(key);
        return null;
    }

    // ── 5. Score ────────────────────────────────────────────────────────

    private String score(Trader t) {
        Views.ScoreResult s = scores.score(t);
        if (!s.enoughHistory()) return end("Your TideWise score is not ready yet. " + s.tip());
        return end(scoreScreen(s));
    }

    /** Kept under 160 characters even with the longest band label and tip. */
    static String scoreScreen(Views.ScoreResult s) {
        return "Score " + s.score() + "/100: " + s.bandLabel()
                + "\nSaved " + s.metrics().consistencyPct() + "% of market days"
                + (s.momoVerifiedPct() == null ? "" : "\n" + s.momoVerifiedPct() + "% verified by MoMo")
                + "\nTip: " + s.tip();
    }

    // ── 6. Report a problem (dispute a payment) ─────────────────────────

    private String report(Trader t, String[] in) {
        String limitReached = "You already have " + DisputeService.MAX_OPEN_PER_TRADER
                + " open reports. Your collector must resolve one before you report another.";
        if (in.length == 1) {
            if (disputes.openCount(t.getId()) >= DisputeService.MAX_OPEN_PER_TRADER) return end(limitReached);
            return con("Report a problem\nEnter the receipt code from your SMS\n(e.g. TW7K3P9):");
        }
        String code = Codes.cleanReceipt(in[1]);
        if (code.isEmpty()) return end("No receipt code entered. Please dial again.");
        Optional<Contribution> found = contributions.findByReceiptCode(code);
        // Only her own receipts: a code never reveals or touches someone else's payment.
        if (found.isEmpty() || !found.get().getTrader().getId().equals(t.getId())) {
            return end("Receipt " + code + " is not on your account. Check the code in your SMS and dial again.");
        }
        Contribution c = found.get();
        Optional<Dispute> existing = disputes.openFor(c.getId());
        if (existing.isPresent()) {
            return end("You already reported " + code + ". Ref " + existing.get().getId() + ". Your collector has been told.");
        }
        if (disputes.openCount(t.getId()) >= DisputeService.MAX_OPEN_PER_TRADER) return end(limitReached);
        if (in.length == 2) {
            return con(code + ": " + Money.ghsShort(c.getAmount()) + " on " + DAY.format(c.getContributionDate())
                    + "\nWhat is wrong?\n1. Not paid\n2. Wrong amount\n3. Other");
        }
        Dispute.Reason reason = switch (in[2]) {
            case "1" -> Dispute.Reason.NOT_PAID;
            case "2" -> Dispute.Reason.WRONG_AMOUNT;
            case "3" -> Dispute.Reason.OTHER;
            default -> null;
        };
        if (reason == null) return end("Invalid choice. Please dial again.");
        try {
            Dispute d = disputes.open(t, c, reason);
            return end("Report sent. Ref " + d.getId() + ".");
        } catch (com.tidewise.common.ApiException e) {
            return end(e.getMessage() + " Please dial again later.");
        }
    }

    // ── helpers ─────────────────────────────────────────────────────────

    private static String con(String s) {
        return "CON " + cap(s);
    }

    private static String end(String s) {
        return "END " + cap(s);
    }

    private static String cap(String s) {
        int max = MAX_LEN - 4; // the limit includes the "CON "/"END " prefix
        return s.length() <= max ? s : s.substring(0, max - 3) + "...";
    }
}
