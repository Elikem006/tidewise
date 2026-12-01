package com.tidewise.agent;

import com.tidewise.common.ApiException;
import com.tidewise.common.Money;
import com.tidewise.common.PhoneNumbers;
import com.tidewise.common.RateLimiter;
import com.tidewise.wallet.CashNotes;
import com.tidewise.wallet.WalletService;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;

/**
 * Agent cash-out requests. The agent starts one; only her approval on her own phone (read-back, 1, PIN)
 * moves money, through {@link WalletService#cashOut}. Ringing her phone is the caller's job
 * (see AgentController), so this service has no dependency on the voice package.
 */
@Service
public class CashoutService {

    static final Duration EXPIRY = Duration.ofMinutes(2);
    static final BigDecimal MAX = new BigDecimal("1000");
    private static final int MAX_REQUESTS = 5;
    private static final long REQUEST_WINDOW_MS = Duration.ofMinutes(10).toMillis();

    /**
     * What the agent screen sees: the notes to count out (the same list she hears), never her PIN, balance or why a
     * request was declined.
     */
    public record AgentView(Long id, String status, String customerFirstName, BigDecimal amount, String agentName,
                            List<CashNotes.NoteCount> notes) {}

    /** What her phone reads back, including the notes she will get. */
    public record Details(Long id, CashoutRequest.Status status, Long agentId, String agentFirstName,
                          String agentPlace, BigDecimal amount, String customerPhone, List<CashNotes.NoteCount> notes) {
        public boolean waiting() { return status == CashoutRequest.Status.WAITING_APPROVAL; }
    }

    /** Result of her PIN: the wallet outcome, or null when the request was no longer waiting. */
    public record Approval(CashoutRequest.Status status, WalletService.Outcome outcome) {}

    private final CashoutRepository requests;
    private final WalletService wallets;
    private final RateLimiter limiter;
    private final Clock clock;
    private final CashNotes cashNotes;

    public CashoutService(CashoutRepository requests, WalletService wallets, RateLimiter limiter, Clock clock,
                          CashNotes cashNotes) {
        this.requests = requests;
        this.wallets = wallets;
        this.limiter = limiter;
        this.clock = clock;
        this.cashNotes = cashNotes;
    }

    @Transactional
    public AgentView create(Long agentId, String customerPhone, BigDecimal amount) {
        WalletService.AgentView agent = wallets.agent(agentId);
        String phone = PhoneNumbers.normalize(customerPhone);
        WalletService.WalletView customer = wallets.find(phone).orElseThrow(() ->
                new ApiException(HttpStatus.NOT_FOUND, "WALLET_NOT_FOUND", "No TideWise wallet for this number."));
        if (amount == null || amount.signum() <= 0 || amount.stripTrailingZeros().scale() > 0 || amount.compareTo(MAX) > 0) {
            throw ApiException.badRequest("Amount must be whole cedis from 1 to 1000");
        }
        for (CashoutRequest r : requests.findByCustomerPhoneAndStatus(phone, CashoutRequest.Status.WAITING_APPROVAL)) {
            expireIfDue(r);
            if (r.getStatus() == CashoutRequest.Status.WAITING_APPROVAL) {
                throw ApiException.conflict("CASHOUT_PENDING", "This customer already has a cash-out waiting for approval.");
            }
        }
        // Stops anyone ringing her phone over and over.
        if (!limiter.allow("cashout-create:" + phone, MAX_REQUESTS, REQUEST_WINDOW_MS)) {
            throw ApiException.tooMany("Too many cash-out requests for this customer. Try again in a few minutes.");
        }

        CashoutRequest r = new CashoutRequest();
        r.setAgentId(agent.id());
        r.setCustomerPhone(phone);
        r.setAmount(Money.of(amount));
        Instant now = clock.instant();
        r.setCreatedAt(now);
        r.setExpiresAt(now.plus(EXPIRY));
        r = requests.save(r);
        return agentView(r, agent.name(), customer.firstName());
    }

    @Transactional
    public AgentView get(Long id) {
        CashoutRequest r = load(id);
        expireIfDue(r);
        String first = wallets.find(r.getCustomerPhone()).map(WalletService.WalletView::firstName).orElse("");
        return agentView(r, wallets.agent(r.getAgentId()).name(), first);
    }

    @Transactional
    public Details details(Long id) {
        CashoutRequest r = load(id);
        expireIfDue(r);
        WalletService.AgentView a = wallets.agent(r.getAgentId());
        return new Details(r.getId(), r.getStatus(), a.id(), a.firstName(), a.place(), r.getAmount(), r.getCustomerPhone(),
                cashNotes.breakdown(r.getAmount()));
    }

    /** Her PIN, after the read-back and her "1". */
    @Transactional
    public Approval approve(Long id, String pin) {
        CashoutRequest r = requests.lockById(id).orElseThrow(() -> ApiException.notFound("No cash-out with this id."));
        expireIfDue(r);
        if (r.getStatus() != CashoutRequest.Status.WAITING_APPROVAL) return new Approval(r.getStatus(), null);

        WalletService.Outcome o = wallets.cashOut(r.getCustomerPhone(), r.getAgentId(), r.getAmount(), pin);
        switch (o.status()) {
            case OK -> {
                decide(r, CashoutRequest.Status.APPROVED);
                r.setReceipt(o.receipt());
            }
            case PIN_LOCKED -> decide(r, CashoutRequest.Status.PIN_LOCKED);
            case INSUFFICIENT_FUNDS, OVER_LIMIT -> decide(r, CashoutRequest.Status.DECLINED);
            case WRONG_PIN -> { /* still waiting: she can try again */ }
        }
        return new Approval(r.getStatus(), o);
    }

    /** Demo only: refuse every cash-out still waiting for this customer. Returns how many. */
    @Transactional
    public int refuseAllWaiting(String customerPhone) {
        String phone = PhoneNumbers.normalize(customerPhone);
        int n = 0;
        for (CashoutRequest r : requests.findByCustomerPhoneAndStatus(phone, CashoutRequest.Status.WAITING_APPROVAL)) {
            CashoutRequest locked = requests.lockById(r.getId()).orElse(null);
            if (locked != null && locked.getStatus() == CashoutRequest.Status.WAITING_APPROVAL) {
                decide(locked, CashoutRequest.Status.REFUSED);
                n++;
            }
        }
        return n;
    }

    /** She pressed 2, declined, hung up or went silent. Does nothing if it was already decided. */
    @Transactional
    public void refuse(Long id) {
        requests.lockById(id).ifPresent(r -> {
            expireIfDue(r);
            if (r.getStatus() == CashoutRequest.Status.WAITING_APPROVAL) decide(r, CashoutRequest.Status.REFUSED);
        });
    }

    private void expireIfDue(CashoutRequest r) {
        if (r.getStatus() == CashoutRequest.Status.WAITING_APPROVAL && clock.instant().isAfter(r.getExpiresAt())) {
            decide(r, CashoutRequest.Status.EXPIRED);
        }
    }

    private void decide(CashoutRequest r, CashoutRequest.Status status) {
        r.setStatus(status);
        r.setDecidedAt(clock.instant());
    }

    private CashoutRequest load(Long id) {
        if (id == null) throw ApiException.notFound("No cash-out with this id.");
        return requests.findById(id).orElseThrow(() -> ApiException.notFound("No cash-out with this id."));
    }

    private AgentView agentView(CashoutRequest r, String agentName, String customerFirstName) {
        return new AgentView(r.getId(), r.getStatus().name(), customerFirstName, Money.of(r.getAmount()), agentName,
                cashNotes.breakdown(r.getAmount()));
    }
}
