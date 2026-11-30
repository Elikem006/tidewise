package com.tidewise.service;

import com.tidewise.common.ApiException;
import com.tidewise.common.PhoneNumbers;
import com.tidewise.domain.*;
import com.tidewise.momo.MoMoException;
import com.tidewise.momo.MoMoGateway;
import com.tidewise.repo.PayoutRepository;
import com.tidewise.sms.SmsService;
import com.tidewise.sms.SmsTemplates;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

/** End of cycle: the trader gets her savings back, minus the collector's fee. */
@Service
public class PayoutService {

    private static final Logger log = LoggerFactory.getLogger(PayoutService.class);

    public record PayoutRequest(String method) {}

    private final PayoutRepository payouts;
    private final TraderService traders;
    private final CycleService cycles;
    private final MoMoGateway momo;
    private final SmsService sms;
    private final SmsTemplates templates;
    private final Clock clock;

    public PayoutService(PayoutRepository payouts, TraderService traders, CycleService cycles, MoMoGateway momo,
                         SmsService sms, SmsTemplates templates, Clock clock) {
        this.payouts = payouts;
        this.traders = traders;
        this.cycles = cycles;
        this.momo = momo;
        this.sms = sms;
        this.templates = templates;
        this.clock = clock;
    }

    @Transactional
    public Views.PayoutView payout(Long collectorId, Long traderId, PayoutRequest req) {
        Trader t = traders.owned(collectorId, traderId);
        PaymentMethod method;
        try {
            method = req == null || req.method() == null ? PaymentMethod.CASH
                    : PaymentMethod.valueOf(req.method().trim().toUpperCase());
        } catch (IllegalArgumentException e) {
            throw ApiException.badRequest("Payout method must be CASH or MOMO");
        }
        LocalDate today = LocalDate.now(clock);
        SavingsCycle cycle = cycles.closeForPayout(t, today);

        Payout p = payouts.findByCycleId(cycle.getId()).orElse(null);
        if (p != null && p.getStatus() != TxStatus.FAILED) {
            throw ApiException.conflict("PAYOUT_IN_PROGRESS", "A payout for this cycle is already " + p.getStatus().name().toLowerCase() + ".");
        }
        if (p == null) {
            p = new Payout();
            p.setCycle(cycle);
            p.setTrader(t);
        }
        p.setGrossAmount(cycle.getTotalSaved());
        p.setFee(cycle.getFee());
        p.setNetAmount(cycle.getPayoutAmount());
        p.setMethod(method);
        p.setCreatedAt(Instant.now(clock));

        String message;
        if (method == PaymentMethod.CASH) {
            p.setStatus(TxStatus.COMPLETED);
            p = payouts.save(p);
            complete(p);
            message = "Paid out in cash. " + Names.first(t.getName()) + " has been sent an SMS confirmation.";
        } else {
            p.setStatus(TxStatus.PENDING);
            p.setMomoReferenceId(UUID.randomUUID().toString());
            p = payouts.save(p);
            try {
                momo.transfer(PhoneNumbers.toMsisdn(t.getPhone()), p.getNetAmount(), "TideWise susu payout", p.getMomoReferenceId());
                message = "MoMo payout sent. It usually lands within a minute.";
            } catch (MoMoException e) {
                p.setStatus(TxStatus.FAILED);
                p = payouts.save(p);
                message = "MoMo payout failed: " + e.getMessage() + ". You can pay in cash instead.";
            }
        }
        return view(p, message);
    }

    @Scheduled(fixedDelay = 7_000, initialDelay = 12_000)
    @Transactional
    public void pollPending() {
        for (Payout p : payouts.findByStatusAndCreatedAtBefore(TxStatus.PENDING, Instant.now(clock).minusSeconds(2))) {
            try {
                check(p);
            } catch (Exception e) {
                log.warn("Polling payout {} failed: {}", p.getId(), e.getMessage());
            }
        }
    }

    @Transactional
    public void checkByReference(String ref) {
        payouts.findByMomoReferenceId(ref).ifPresent(this::check);
    }

    private void check(Payout p) {
        if (p.getStatus() != TxStatus.PENDING) return;
        MoMoGateway.Status s = momo.transferStatus(p.getMomoReferenceId());
        if (s == MoMoGateway.Status.SUCCESSFUL) {
            p.setStatus(TxStatus.COMPLETED);
            payouts.save(p);
            complete(p);
        } else if (s == MoMoGateway.Status.FAILED) {
            p.setStatus(TxStatus.FAILED);
            payouts.save(p);
        }
    }

    private void complete(Payout p) {
        SavingsCycle c = p.getCycle();
        c.setStatus(CycleStatus.PAID_OUT);
        c.setClosedAt(Instant.now(clock));
        cycles.save(c);
        Trader t = p.getTrader();
        sms.queue(t.getPhone(), "PAYOUT", templates.payout(t.getLanguage(), Names.first(t.getName()), p.getNetAmount(), p.getGrossAmount(),
                p.getFee(), p.getMethod() == PaymentMethod.MOMO, LocalDate.now(clock)));
    }

    static Views.PayoutView view(Payout p, String message) {
        return new Views.PayoutView(p.getId(), p.getCycle().getId(), p.getGrossAmount(), p.getFee(), p.getNetAmount(),
                p.getMethod().name(), p.getStatus().name(), p.getCreatedAt(), message);
    }
}
