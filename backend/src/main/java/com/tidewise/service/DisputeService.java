package com.tidewise.service;

import com.tidewise.common.ApiException;
import com.tidewise.domain.Contribution;
import com.tidewise.domain.Dispute;
import com.tidewise.domain.Trader;
import com.tidewise.repo.DisputeRepository;
import com.tidewise.sms.SmsService;
import com.tidewise.sms.SmsTemplates;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Set;

/**
 * Payment disputes. A trader reports a problem with one receipt on USSD; her collector is told by SMS
 * and resolves it in the app. While a dispute is open, that payment does not count towards her score.
 */
@Service
public class DisputeService {

    /** Each trader may have at most this many open reports, so the channel can't be flooded. */
    public static final int MAX_OPEN_PER_TRADER = 3;
    private static final int NOTE_MAX = 300;

    private final DisputeRepository disputes;
    private final SmsService sms;
    private final SmsTemplates templates;
    private final Clock clock;

    public DisputeService(DisputeRepository disputes, SmsService sms, SmsTemplates templates, Clock clock) {
        this.disputes = disputes;
        this.sms = sms;
        this.templates = templates;
        this.clock = clock;
    }

    public long openCount(Long traderId) {
        return disputes.countByTraderIdAndStatus(traderId, Dispute.Status.OPEN);
    }

    public long totalCount(Long traderId) {
        return disputes.countByTraderId(traderId);
    }

    public Set<Long> openPaymentIds(Long traderId) {
        return disputes.openPaymentIds(traderId);
    }

    /** The open dispute on this payment, if she already reported it. */
    public java.util.Optional<Dispute> openFor(Long contributionId) {
        return disputes.findFirstByPaymentIdAndStatus(contributionId, Dispute.Status.OPEN);
    }

    /** Opens a dispute and texts the collector. The caller has already checked the receipt is hers. */
    @Transactional
    public Dispute open(Trader trader, Contribution payment, Dispute.Reason reason) {
        if (!payment.getTrader().getId().equals(trader.getId())) {
            throw ApiException.notFound("Receipt not found on this account");
        }
        if (openCount(trader.getId()) >= MAX_OPEN_PER_TRADER) {
            throw ApiException.conflict("DISPUTE_LIMIT", "You already have " + MAX_OPEN_PER_TRADER + " open reports.");
        }
        if (openFor(payment.getId()).isPresent()) {
            throw ApiException.conflict("DISPUTE_EXISTS", "This payment is already reported.");
        }
        Dispute d = new Dispute();
        d.setPayment(payment);
        d.setTrader(trader);
        d.setCollector(payment.getCollector());
        d.setReason(reason);
        d.setStatus(Dispute.Status.OPEN);
        d.setCreatedAt(Instant.now(clock));
        d = disputes.save(d);

        sms.queue(payment.getCollector().getPhone(), "DISPUTE_OPENED", templates.disputeOpened(
                Names.first(trader.getName()), payment.getReceiptCode(), payment.getAmount(),
                payment.getContributionDate(), reason.label(), d.getId()));
        return d;
    }

    @Transactional
    public List<Views.DisputeView> list(Long collectorId, Long traderId, String status) {
        Dispute.Status wanted = parseStatus(status);
        List<Dispute> list = traderId == null
                ? disputes.findByCollectorIdOrderByCreatedAtDesc(collectorId)
                : disputes.findByCollectorIdAndTraderIdOrderByCreatedAtDesc(collectorId, traderId);
        return list.stream()
                .filter(d -> wanted == null || d.getStatus() == wanted)
                .map(DisputeService::view)
                .toList();
    }

    @Transactional
    public Views.DisputeView resolve(Long collectorId, Long disputeId, String note) {
        Dispute d = disputes.findById(disputeId).orElseThrow(() -> ApiException.notFound("Report not found"));
        // Collectors only ever see their own traders' reports.
        if (!d.getCollector().getId().equals(collectorId)) throw ApiException.notFound("Report not found");
        if (d.getStatus() == Dispute.Status.RESOLVED) {
            throw ApiException.conflict("ALREADY_RESOLVED", "This report is already resolved.");
        }
        String clean = note == null ? "" : note.trim();
        if (clean.isEmpty()) throw ApiException.badRequest("Write a short note on how it was resolved");
        if (clean.length() > NOTE_MAX) throw ApiException.badRequest("The note is too long (max " + NOTE_MAX + " characters)");
        d.setStatus(Dispute.Status.RESOLVED);
        d.setResolvedAt(Instant.now(clock));
        d.setResolutionNote(clean);
        return view(disputes.save(d));
    }

    private static Dispute.Status parseStatus(String s) {
        if (s == null || s.isBlank() || s.equalsIgnoreCase("ALL")) return null;
        try {
            return Dispute.Status.valueOf(s.trim().toUpperCase());
        } catch (IllegalArgumentException e) {
            throw ApiException.badRequest("Status must be OPEN, RESOLVED or ALL");
        }
    }

    static Views.DisputeView view(Dispute d) {
        Contribution c = d.getPayment();
        return new Views.DisputeView(d.getId(), c.getId(), c.getReceiptCode(), c.getAmount(), c.getMethod().name(),
                c.getContributionDate(), d.getTrader().getId(), d.getTrader().getName(), d.getReason().name(),
                d.getReason().label(), d.getStatus().name(), d.getCreatedAt(), d.getResolvedAt(), d.getResolutionNote());
    }
}
