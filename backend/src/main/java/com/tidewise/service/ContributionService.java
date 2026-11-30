package com.tidewise.service;

import com.tidewise.common.ApiException;
import com.tidewise.common.Codes;
import com.tidewise.common.Money;
import com.tidewise.common.PhoneNumbers;
import com.tidewise.domain.*;
import com.tidewise.momo.MoMoException;
import com.tidewise.momo.MoMoGateway;
import com.tidewise.repo.CollectorRepository;
import com.tidewise.repo.ContributionRepository;
import com.tidewise.sms.SmsService;
import com.tidewise.sms.SmsTemplates;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/**
 * Recording a day's susu payment. Cash is final at once; MoMo waits for the trader to approve
 * on her phone. Either way, the trader gets an SMS receipt the moment the money is confirmed —
 * that receipt is what replaces the paper card.
 */
@Service
public class ContributionService {

    private static final Logger log = LoggerFactory.getLogger(ContributionService.class);
    private static final Duration MOMO_TIMEOUT = Duration.ofMinutes(10);

    public record RecordRequest(Long traderId, BigDecimal amount, String method, Boolean confirmExtra) {}

    private final ContributionRepository repo;
    private final CollectorRepository collectors;
    private final TraderService traders;
    private final CycleService cycles;
    private final MoMoGateway momo;
    private final SmsService sms;
    private final SmsTemplates templates;
    private final Clock clock;

    public ContributionService(ContributionRepository repo, CollectorRepository collectors, TraderService traders,
                               CycleService cycles, MoMoGateway momo, SmsService sms, SmsTemplates templates, Clock clock) {
        this.repo = repo;
        this.collectors = collectors;
        this.traders = traders;
        this.cycles = cycles;
        this.momo = momo;
        this.sms = sms;
        this.templates = templates;
        this.clock = clock;
    }

    @Transactional
    public Views.RecordResult record(Long collectorId, RecordRequest req) {
        if (req.traderId() == null) throw ApiException.badRequest("Choose a trader");
        Trader trader = traders.owned(collectorId, req.traderId());
        Collector collector = collectors.getReferenceById(collectorId);
        BigDecimal amount = req.amount() == null ? trader.getDailyAmount() : TraderService.validAmount(req.amount());
        PaymentMethod method = parseMethod(req.method());
        LocalDate today = LocalDate.now(clock);

        // Guard against the most common paper-card dispute: the same day recorded twice.
        List<Contribution> already = repo.findByTraderIdAndContributionDateAndStatusIn(
                trader.getId(), today, List.of(TxStatus.COMPLETED, TxStatus.PENDING));
        // A MoMo request still waiting for her approval: taking cash now could charge her twice,
        // so this is blocked even with confirmExtra. It resolves when she approves or declines,
        // or after 10 minutes (it can't be cancelled on MTN's side once sent).
        Contribution waiting = already.stream().filter(c -> c.getStatus() == TxStatus.PENDING).findFirst().orElse(null);
        if (waiting != null) {
            throw ApiException.conflict("MOMO_PENDING", Names.first(trader.getName()) + "'s MoMo payment of "
                    + Money.ghs(waiting.getAmount()) + " is still waiting for her approval. Wait for it to finish before"
                    + " recording another payment.");
        }
        if (!already.isEmpty() && !Boolean.TRUE.equals(req.confirmExtra())) {
            BigDecimal paid = already.stream().map(Contribution::getAmount).reduce(BigDecimal.ZERO, BigDecimal::add);
            throw ApiException.conflict("ALREADY_PAID_TODAY", Names.first(trader.getName()) + " has already paid "
                    + Money.ghs(paid) + " today. Record another payment anyway?");
        }

        SavingsCycle cycle = cycles.cycleFor(trader, today);
        Contribution c = new Contribution();
        c.setTrader(trader);
        c.setCollector(collector);
        c.setCycle(cycle);
        c.setAmount(amount);
        c.setMethod(method);
        c.setContributionDate(today);
        c.setRecordedAt(Instant.now(clock));
        c.setReceiptCode(uniqueReceipt());

        String message;
        if (method == PaymentMethod.CASH) {
            c.setStatus(TxStatus.COMPLETED);
            c = repo.save(c);
            message = "Saved. Receipt sent to " + Names.first(trader.getName()) + " by SMS.";
            sendReceipt(c);
        } else {
            c.setStatus(TxStatus.PENDING);
            c.setMomoReferenceId(UUID.randomUUID().toString());
            c = repo.save(c);
            try {
                momo.requestToPay(PhoneNumbers.toMsisdn(trader.getPhone()), amount,
                        "TideWise susu " + c.getReceiptCode(), c.getMomoReferenceId());
                message = "MoMo request sent. Ask " + Names.first(trader.getName()) + " to approve on her phone.";
            } catch (MoMoException e) {
                c.setStatus(TxStatus.FAILED);
                c.setFailureReason(e.getMessage());
                c = repo.save(c);
                message = "MoMo request failed: " + e.getMessage() + ". You can take cash instead.";
            }
        }

        String preview = c.getStatus() == TxStatus.COMPLETED ? receiptText(c) : null;
        return new Views.RecordResult(view(c), cycles.view(cycle), preview, message);
    }

    /** Re-checks a pending MoMo payment (the app polls this; the scheduler does it too). */
    @Transactional
    public Views.ContributionView refresh(Long collectorId, Long contributionId) {
        Contribution c = repo.findById(contributionId).orElseThrow(() -> ApiException.notFound("Payment not found"));
        if (!c.getCollector().getId().equals(collectorId)) throw ApiException.notFound("Payment not found");
        check(c);
        return view(c);
    }

    /**
     * The receipt for one payment, in the same shape as {@link #record}. The app calls this once a
     * pending MoMo payment completes, so the collector sees the same receipt screen as for cash.
     */
    @Transactional
    public Views.RecordResult receipt(Long collectorId, Long contributionId) {
        Contribution c = repo.findById(contributionId).orElseThrow(() -> ApiException.notFound("Payment not found"));
        if (!c.getCollector().getId().equals(collectorId)) throw ApiException.notFound("Payment not found");
        check(c);
        String first = Names.first(c.getTrader().getName());
        String message = switch (c.getStatus()) {
            case COMPLETED -> "Saved. Receipt sent to " + first + " by SMS.";
            case PENDING -> "Waiting for " + first + " to approve on her phone.";
            default -> c.getFailureReason() == null ? "This payment did not go through." : c.getFailureReason();
        };
        String preview = c.getStatus() == TxStatus.COMPLETED ? receiptText(c) : null;
        return new Views.RecordResult(view(c), cycles.view(c.getCycle()), preview, message);
    }

    @Transactional
    public void checkByReference(String ref) {
        repo.findByMomoReferenceId(ref).ifPresent(this::check);
    }

    @Transactional
    public List<Views.ContributionView> forDay(Long collectorId, LocalDate date) {
        return repo.findByCollectorIdAndContributionDateOrderByRecordedAtDesc(collectorId, date)
                .stream().map(ContributionService::view).toList();
    }

    /** Safety net for MoMo callbacks that never arrive (common in the sandbox). */
    @Scheduled(fixedDelay = 5_000, initialDelay = 10_000)
    @Transactional
    public void pollPending() {
        Instant cutoff = Instant.now(clock).minusSeconds(2);
        for (Contribution c : repo.findByStatusAndRecordedAtBefore(TxStatus.PENDING, cutoff)) {
            try {
                check(c);
            } catch (Exception e) {
                log.warn("Polling MoMo status failed for contribution {}: {}", c.getId(), e.getMessage());
            }
        }
    }

    private void check(Contribution c) {
        if (c.getStatus() != TxStatus.PENDING || c.getMomoReferenceId() == null) return;
        MoMoGateway.Status s = momo.paymentStatus(c.getMomoReferenceId());
        if (s == MoMoGateway.Status.SUCCESSFUL) {
            c.setStatus(TxStatus.COMPLETED);
            repo.save(c);
            sendReceipt(c);
        } else if (s == MoMoGateway.Status.FAILED) {
            fail(c, "The trader declined or MoMo rejected the payment");
        } else if (c.getRecordedAt().isBefore(Instant.now(clock).minus(MOMO_TIMEOUT))) {
            fail(c, "No approval within 10 minutes");
        }
    }

    private void fail(Contribution c, String reason) {
        c.setStatus(TxStatus.FAILED);
        c.setFailureReason(reason);
        repo.save(c);
        sms.queue(c.getTrader().getPhone(), "MOMO_FAILED", templates.momoFailed(c.getTrader().getLanguage(), Names.first(c.getTrader().getName()), c.getAmount()));
    }

    private void sendReceipt(Contribution c) {
        sms.queue(c.getTrader().getPhone(), "RECEIPT", receiptText(c));
    }

    private String receiptText(Contribution c) {
        Views.CycleView cv = cycles.view(c.getCycle());
        // Her very first completed payment: this receipt also says that TideWise never holds her money.
        boolean firstEver = repo.countByTraderIdAndStatus(c.getTrader().getId(), TxStatus.COMPLETED) == 1;
        return templates.receipt(c.getTrader().getLanguage(), Names.first(c.getTrader().getName()), c.getAmount(), c.getMethod() == PaymentMethod.MOMO,
                c.getRecordedAt(), cv.totalSaved(), cv.daysSaved(), c.getReceiptCode(),
                Names.first(c.getCollector().getName()), firstEver);
    }

    private String uniqueReceipt() {
        for (int i = 0; i < 10; i++) {
            String code = Codes.receipt();
            if (repo.findByReceiptCode(code).isEmpty()) return code;
        }
        throw new IllegalStateException("Could not generate a unique receipt code");
    }

    private static PaymentMethod parseMethod(String m) {
        if (m == null || m.isBlank()) return PaymentMethod.CASH;
        try {
            return PaymentMethod.valueOf(m.trim().toUpperCase());
        } catch (IllegalArgumentException e) {
            throw ApiException.badRequest("Payment method must be CASH or MOMO");
        }
    }

    static Views.ContributionView view(Contribution c) {
        return new Views.ContributionView(c.getId(), c.getTrader().getId(), c.getTrader().getName(), c.getAmount(),
                c.getMethod().name(), c.getStatus().name(), c.getContributionDate(), c.getRecordedAt(),
                c.getReceiptCode(), c.getFailureReason());
    }
}
