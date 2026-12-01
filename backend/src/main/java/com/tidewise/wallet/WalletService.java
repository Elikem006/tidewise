package com.tidewise.wallet;

import com.tidewise.TideWiseApplication;
import com.tidewise.common.ApiException;
import com.tidewise.common.Codes;
import com.tidewise.common.Money;
import com.tidewise.common.PhoneNumbers;
import com.tidewise.domain.Language;
import com.tidewise.service.Names;
import com.tidewise.sms.SmsService;
import com.tidewise.sms.SmsTemplates;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * PROTOTYPE simulated wallet: balance, send, cash-out, history and the daily limit.
 *
 * Rules it enforces (AGENTS.md):
 * - No money moves without a correct PIN: {@link #send} and {@link #cashOut} take the PIN and check it first,
 *   so no caller can move money around the check. The voice flow must still read the amount and name back
 *   and get a "1" before it calls them.
 * - Funds and the daily limit are only checked after the PIN, so nothing about her balance is revealed
 *   to someone who doesn't have it.
 * - Problems she should hear (wrong PIN, locked, not enough money, over the limit) come back as an
 *   {@link Outcome}, not an exception, so the voice flow can speak them. Exceptions are for bad calls
 *   (unknown wallet, invalid amount).
 * - SMS receipts are queued inside the transaction and sent only after it commits.
 */
@Service
public class WalletService {

    public enum Status { OK, WRONG_PIN, PIN_LOCKED, INSUFFICIENT_FUNDS, OVER_LIMIT }

    /**
     * @param attemptsLeft for WRONG_PIN: tries left before the lock
     * @param balanceAfter only set when OK
     * @param counterparty as she hears it: "Rabi at Aboabo, Tamale" or "Kofi at Aboabo Market"
     * @param transferId   and {@code releaseAt}: set when a large send is held for its cooling-off wait
     */
    public record Outcome(Status status, int attemptsLeft, BigDecimal amount, BigDecimal balanceAfter,
                          String receipt, String counterparty, Long transferId, Instant releaseAt) {
        public Outcome(Status status, int attemptsLeft, BigDecimal amount, BigDecimal balanceAfter,
                       String receipt, String counterparty) {
            this(status, attemptsLeft, amount, balanceAfter, receipt, counterparty, null, null);
        }
        public boolean ok() { return status == Status.OK; }
        public boolean held() { return transferId != null; }
    }

    /** What the voice flow needs to read a wallet back. No PIN, no hash. {@code name} is the full name. */
    public record WalletView(String phone, String firstName, String name, String place, BigDecimal balance, String lang,
                             boolean languageChosen, boolean locked) {}

    /** A send she has waiting, as she hears it: amount and the receiver's full name. */
    public record HeldView(Long id, BigDecimal amount, String toName, Instant releaseAt) {}

    /** A held send she cancelled. */
    public record Cancelled(BigDecimal amount, String toName, BigDecimal balanceAfter) {}

    /** Money she received but hasn't heard about yet: who sent how much. */
    public record ReceivedView(Long txId, BigDecimal amount, String fromName, Instant at) {}

    public record TxView(String type, BigDecimal amount, String counterparty, BigDecimal balanceAfter,
                         Instant at, String receipt) {}

    public record AgentView(Long id, String name, String firstName, String place) {}

    private static final Set<WalletTx.Type> OUTGOING = Set.of(WalletTx.Type.SEND_OUT, WalletTx.Type.CASHOUT);
    private static final BigDecimal MAX_SINGLE = new BigDecimal("10000");

    private final WalletRepository wallets;
    private final WalletTxRepository txs;
    private final PendingTransferRepository transfers;
    private final AgentRepository agents;
    private final PinGuard pins;
    private final SmsService sms;
    private final SmsTemplates templates;
    private final WalletProperties props;
    private final Clock clock;
    private final ApplicationEventPublisher events;
    private final CashNotes cashNotes;
    private final ConsentEventRepository consents;

    /** The wording version she heard for the data-sharing question (docs/VOICE.md). Bump it when the prompts change. */
    public static final String CONSENT_SCRIPT = "data-v2";
    /** The data-sharing question is put to her at most this many times, then never again unless she asks (menu 8). */
    static final int MAX_DATA_OFFERS = 2;

    /** Her current choice, for the demo consent panel. Never a PIN, never her payments. */
    public record ConsentView(String phone, String firstName, String level, String purposes, String scriptVersion,
                              String lang, Instant at) {}

    /** The kinds of data a future training job may ask for. */
    public enum TrainingData { USAGE, VOICE }

    public WalletService(WalletRepository wallets, WalletTxRepository txs, PendingTransferRepository transfers,
                         AgentRepository agents, PinGuard pins, SmsService sms, SmsTemplates templates,
                         WalletProperties props, Clock clock, ApplicationEventPublisher events, CashNotes cashNotes,
                         ConsentEventRepository consents) {
        this.wallets = wallets;
        this.txs = txs;
        this.transfers = transfers;
        this.agents = agents;
        this.pins = pins;
        this.sms = sms;
        this.templates = templates;
        this.props = props;
        this.clock = clock;
        this.events = events;
        this.cashNotes = cashNotes;
        this.consents = consents;
    }

    // ── Reads ──────────────────────────────────────────────────────────

    /** Empty when the number has no wallet (e.g. a send to someone not on TideWise). */
    @Transactional(readOnly = true)
    public Optional<WalletView> find(String phone) {
        String e164 = PhoneNumbers.tryNormalize(phone);
        return e164 == null ? Optional.empty() : wallets.findByPhone(e164).map(this::view);
    }

    @Transactional(readOnly = true)
    public List<WalletView> all() {
        return wallets.findAllByOrderByIdAsc().stream().map(this::view).toList();
    }

    @Transactional(readOnly = true)
    public BigDecimal balance(String phone) {
        return Money.of(load(phone).getBalance());
    }

    /** Newest first. */
    @Transactional(readOnly = true)
    public List<TxView> history(String phone, int count) {
        Wallet w = load(phone);
        return txs.findByWalletIdOrderByIdDesc(w.getId(), PageRequest.of(0, Math.max(1, Math.min(count, 20)))).stream()
                .map(t -> new TxView(historyType(t), Money.of(t.getAmount()), t.getCounterpartyName(),
                        Money.of(t.getBalanceAfter()), t.getCreatedAt(), t.getReceipt()))
                .toList();
    }

    /** A held send is told as waiting, sent (once released) or cancelled. */
    private String historyType(WalletTx t) {
        if (t.getType() != WalletTx.Type.SEND_HELD || t.getTransferId() == null) return t.getType().name();
        PendingTransfer.Status s = transfers.findById(t.getTransferId()).map(PendingTransfer::getStatus)
                .orElse(PendingTransfer.Status.RELEASED);
        return switch (s) {
            case HELD -> "SEND_HELD";
            case RELEASED -> "SEND_OUT";
            case CANCELLED -> "SEND_CANCELLED";
        };
    }

    /** Money she received but hasn't heard about yet, oldest first. */
    @Transactional(readOnly = true)
    public List<ReceivedView> unheard(String phone) {
        Wallet w = load(phone);
        return txs.findByWalletIdAndTypeAndAnnouncedFalseOrderByIdAsc(w.getId(), WalletTx.Type.SEND_IN).stream()
                .map(t -> new ReceivedView(t.getId(), Money.of(t.getAmount()),
                        t.getCounterpartyFullName() != null ? t.getCounterpartyFullName() : t.getCounterpartyName(),
                        t.getCreatedAt()))
                .toList();
    }

    /** Her voice alert for these payments has been spoken. */
    @Transactional
    public void markHeard(List<Long> txIds) {
        txs.findAllById(txIds).forEach(t -> t.setAnnounced(true));
    }

    /** Sends she has waiting, oldest first. */
    @Transactional(readOnly = true)
    public List<HeldView> held(String phone) {
        String e164 = PhoneNumbers.normalize(phone);
        return transfers.findByFromPhoneAndStatusOrderByCreatedAtAsc(e164, PendingTransfer.Status.HELD).stream()
                .map(p -> new HeldView(p.getId(), Money.of(p.getAmount()), p.getToName(), p.getReleaseAt()))
                .toList();
    }

    /** How much more she can send or cash out today. */
    @Transactional(readOnly = true)
    public BigDecimal remainingToday(String phone) {
        Wallet w = load(phone);
        return Money.of(limitOf(w).subtract(usedToday(w)).max(BigDecimal.ZERO));
    }

    /** Checks her PIN without moving money (for hearing the balance). Same tries and lock as payments. */
    @Transactional(readOnly = true)
    public PinGuard.Check checkPin(String phone, String pin) {
        return pins.check(load(phone), pin);
    }

    public boolean isLocked(String phone) {
        return pins.isLocked(PhoneNumbers.normalize(phone));
    }

    @Transactional(readOnly = true)
    public List<AgentView> agents() {
        return agents.findAllByOrderByIdAsc().stream().map(WalletService::view).toList();
    }

    @Transactional(readOnly = true)
    public AgentView agent(Long id) {
        return view(loadAgent(id));
    }

    // ── Writes ─────────────────────────────────────────────────────────

    /** Demo only: her next call is a first call again (language choice, then keypad practice). */
    @Transactional
    public void resetFirstCall(String phone) {
        Wallet w = load(phone);
        w.setLanguageChosen(false);
        // A fresh tester also gets a fresh data-sharing question (prototype only: real choices are never erased)
        w.setDataOffers(0);
        consents.deleteByPhone(w.getPhone());
    }

    // ── Data-sharing consent (docs/VOICE.md "Data sharing"): only her choice is stored ──

    /** Her current choice; NONE until she says yes. */
    @Transactional(readOnly = true)
    public ConsentEvent.Level dataConsent(String phone) {
        String e164 = PhoneNumbers.tryNormalize(phone);
        if (e164 == null) return ConsentEvent.Level.NONE;
        return consents.findFirstByPhoneOrderByIdDesc(e164).map(ConsentEvent::getLevel).orElse(ConsentEvent.Level.NONE);
    }

    /** Ask her? Only if she has never answered, and it hasn't been put to her twice already. */
    @Transactional(readOnly = true)
    public boolean shouldOfferData(String phone) {
        Optional<Wallet> w = wallets.findByPhone(PhoneNumbers.normalize(phone));
        return w.isPresent() && w.get().getDataOffers() < MAX_DATA_OFFERS && !consents.existsByPhone(w.get().getPhone());
    }

    /** The question was put to her (counted whether or not she answers). */
    @Transactional
    public void markDataOffered(String phone) {
        Wallet w = load(phone);
        w.setDataOffers(w.getDataOffers() + 1);
    }

    /** Appends her choice. The voice flow only calls this for a yes after her PIN, or for a no or a stop. */
    @Transactional
    public void recordConsent(String phone, ConsentEvent.Level level, String lang) {
        Wallet w = load(phone);
        consents.save(new ConsentEvent(w.getPhone(), level, CONSENT_SCRIPT, lang == null ? "en" : lang, "voice", clock.instant()));
    }

    /**
     * The one check any future model-training job must make before using someone's data: her LATEST choice must cover
     * model training, and, for her recordings, speech recordings too. A stop (NONE) or no answer means no.
     */
    @Transactional(readOnly = true)
    public boolean mayUseForTraining(String phone, TrainingData kind) {
        String e164 = PhoneNumbers.tryNormalize(phone);
        if (e164 == null) return false;
        return consents.findFirstByPhoneOrderByIdDesc(e164)
                .filter(e -> e.covers(ConsentEvent.MODEL_TRAINING))
                .filter(e -> kind != TrainingData.VOICE || e.covers(ConsentEvent.SPEECH_RECORDINGS))
                .isPresent();
    }

    /** Demo: the latest choice of every wallet that has made one. */
    @Transactional(readOnly = true)
    public List<ConsentView> consents() {
        java.util.Map<String, ConsentEvent> latest = new java.util.LinkedHashMap<>();
        for (ConsentEvent e : consents.findAllByOrderByIdAsc()) latest.put(e.getPhone(), e);
        List<ConsentView> out = new java.util.ArrayList<>();
        latest.values().forEach(e -> out.add(new ConsentView(PhoneNumbers.toLocal(e.getPhone()),
                wallets.findByPhone(e.getPhone()).map(w -> Names.first(w.getName())).orElse(""),
                e.getLevel().name(), e.getPurposes(), e.getScriptVersion(), e.getLang(), e.getCreatedAt())));
        return out;
    }

    @Transactional
    public void setLanguage(String phone, Language lang) {
        Wallet w = load(phone);
        w.setLanguage(lang == null ? Language.EN : lang);
        w.setLanguageChosen(true);
    }

    /** Sends money from one wallet to another. Call only after the read-back and her "1". */
    @Transactional
    public Outcome send(String fromPhone, String toPhone, BigDecimal amount, String pin) {
        BigDecimal amt = validAmount(amount);
        Long fromId = idOf(fromPhone);
        Long toId = idOf(toPhone);
        if (fromId.equals(toId)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "SEND_TO_SELF", "You cannot send money to your own number.");
        }

        // Lock both rows, lower id first, so two sends between the same pair can't deadlock.
        Wallet first = wallets.lockById(Math.min(fromId, toId)).orElseThrow();
        Wallet second = wallets.lockById(Math.max(fromId, toId)).orElseThrow();
        Wallet src = first.getId().equals(fromId) ? first : second;
        Wallet dst = src == first ? second : first;
        String toLabel = label(dst);

        Outcome refused = checkPin(src, pin, amt, toLabel);
        if (refused != null) return refused;
        return completeSend(src, dst, amt, toLabel);
    }

    /**
     * DEMO ONLY (the controller refuses unless demo mode is on): a sample payment as if the sender had confirmed it
     * on their own phone, so the stage can show the receiver's voice alert. Skips the sender's PIN, nothing else:
     * funds, the daily limit and cooling-off all still apply.
     */
    @Transactional
    public Outcome demoSend(String fromPhone, String toPhone, BigDecimal amount) {
        BigDecimal amt = validAmount(amount);
        Long fromId = idOf(fromPhone);
        Long toId = idOf(toPhone);
        if (fromId.equals(toId)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "SEND_TO_SELF", "You cannot send money to your own number.");
        }
        Wallet first = wallets.lockById(Math.min(fromId, toId)).orElseThrow();
        Wallet second = wallets.lockById(Math.max(fromId, toId)).orElseThrow();
        Wallet src = first.getId().equals(fromId) ? first : second;
        Wallet dst = src == first ? second : first;
        return completeSend(src, dst, amt, label(dst));
    }

    /** After the PIN: funds and limit, then either the cooling-off hold or the money moves now. */
    private Outcome completeSend(Wallet src, Wallet dst, BigDecimal amt, String toLabel) {
        Outcome refused = checkFundsAndLimit(src, amt, toLabel);
        if (refused != null) return refused;

        if (amt.compareTo(props.coolingOffThreshold()) > 0) return hold(src, dst, amt, toLabel);

        Instant now = clock.instant();
        String ref = newReceipt();
        String fromLabel = label(src);
        src.setBalance(Money.of(src.getBalance().subtract(amt)));
        dst.setBalance(Money.of(dst.getBalance().add(amt)));
        record(src, WalletTx.Type.SEND_OUT, amt, toLabel, dst.getPhone(), null, ref, now);
        received(record(dst, WalletTx.Type.SEND_IN, amt, fromLabel, src.getPhone(), null, ref, now), src.getName());

        sms.queue(src.getPhone(), "WALLET_SENT",
                templates.walletSent(src.getLanguage(), amt, toLabel, now, src.getBalance(), ref));
        sms.queue(dst.getPhone(), "WALLET_RECEIVED",
                templates.walletReceived(dst.getLanguage(), amt, fromLabel, now, dst.getBalance(), ref));
        if (alerts(src, amt)) {
            sms.queue(src.getTrustedContactPhone(), "WALLET_ALERT",
                    templates.walletAlertSend(src.getLanguage(), Names.first(src.getName()), amt, toLabel, now));
            events.publishEvent(new TrustedContactAlertEvent(src.getTrustedContactPhone(), src.getName(), false, amt,
                    dst.getName()));
        }
        return new Outcome(Status.OK, 0, amt, Money.of(src.getBalance()), ref, toLabel);
    }

    /**
     * A large send starts its cooling-off wait: the money leaves her balance now (so it can't be spent twice), the
     * receiver gets it at {@code releaseAt}. Her trusted contact is alerted now, while there's still time to call her.
     */
    private Outcome hold(Wallet src, Wallet dst, BigDecimal amt, String toLabel) {
        Instant now = clock.instant();
        String ref = newReceipt();
        src.setBalance(Money.of(src.getBalance().subtract(amt)));

        PendingTransfer p = new PendingTransfer();
        p.setFromPhone(src.getPhone());
        p.setToPhone(dst.getPhone());
        p.setToName(dst.getName());
        p.setToLabel(toLabel);
        p.setFromLabel(label(src));
        p.setFromName(src.getName());
        p.setAmount(amt);
        p.setCreatedAt(now);
        p.setReleaseAt(now.plus(props.coolingOff()));
        p.setReceipt(ref);
        p = transfers.save(p);
        record(src, WalletTx.Type.SEND_HELD, amt, toLabel, dst.getPhone(), null, ref, now).setTransferId(p.getId());

        sms.queue(src.getPhone(), "WALLET_HELD",
                templates.walletHeld(src.getLanguage(), amt, toLabel, p.getReleaseAt(), ref));
        if (alerts(src, amt)) {
            sms.queue(src.getTrustedContactPhone(), "WALLET_ALERT",
                    templates.walletAlertSend(src.getLanguage(), Names.first(src.getName()), amt, toLabel, now));
            events.publishEvent(new TrustedContactAlertEvent(src.getTrustedContactPhone(), src.getName(), false, amt,
                    dst.getName()));
        }
        return new Outcome(Status.OK, 0, amt, Money.of(src.getBalance()), ref, toLabel, p.getId(), p.getReleaseAt());
    }

    /** The cooling-off wait is over: the receiver gets the money. False if it was already released or cancelled. */
    @Transactional
    public boolean release(Long transferId) {
        PendingTransfer p = transfers.lockById(transferId).orElse(null);
        if (p == null || p.getStatus() != PendingTransfer.Status.HELD) return false;
        Wallet dst = wallets.lockById(idOf(p.getToPhone())).orElseThrow();
        Instant now = clock.instant();
        dst.setBalance(Money.of(dst.getBalance().add(p.getAmount())));
        WalletTx in = record(dst, WalletTx.Type.SEND_IN, p.getAmount(), p.getFromLabel(), p.getFromPhone(), null,
                p.getReceipt(), now);
        in.setTransferId(p.getId());
        received(in, p.getFromName() != null ? p.getFromName() : p.getFromLabel());
        p.setStatus(PendingTransfer.Status.RELEASED);
        p.setDecidedAt(now);

        Wallet src = wallets.findByPhone(p.getFromPhone()).orElseThrow();
        sms.queue(src.getPhone(), "WALLET_SENT",
                templates.walletSent(src.getLanguage(), p.getAmount(), p.getToLabel(), now, src.getBalance(), p.getReceipt()));
        sms.queue(dst.getPhone(), "WALLET_RECEIVED",
                templates.walletReceived(dst.getLanguage(), p.getAmount(), p.getFromLabel(), now, dst.getBalance(), p.getReceipt()));
        return true;
    }

    /**
     * She cancels a send that is still waiting; the money goes straight back to her. No PIN needed: it only returns
     * her own money, which is the safe thing to allow if someone is pressuring her. Null if it's too late.
     */
    @Transactional
    public Cancelled cancelHeld(String phone, Long transferId) {
        String e164 = PhoneNumbers.normalize(phone);
        PendingTransfer p = transferId == null ? null : transfers.lockById(transferId).orElse(null);
        if (p == null || !p.getFromPhone().equals(e164) || p.getStatus() != PendingTransfer.Status.HELD) return null;
        Wallet src = wallets.lockById(idOf(e164)).orElseThrow();
        Instant now = clock.instant();
        src.setBalance(Money.of(src.getBalance().add(p.getAmount())));
        record(src, WalletTx.Type.SEND_REFUND, p.getAmount(), p.getToLabel(), p.getToPhone(), null, p.getReceipt(), now)
                .setTransferId(p.getId());
        p.setStatus(PendingTransfer.Status.CANCELLED);
        p.setDecidedAt(now);
        sms.queue(src.getPhone(), "WALLET_HELD_CANCELLED",
                templates.walletHeldCancelled(src.getLanguage(), p.getAmount(), p.getToLabel(), src.getBalance(), p.getReceipt()));
        return new Cancelled(Money.of(p.getAmount()), p.getToName(), Money.of(src.getBalance()));
    }

    /**
     * Takes cash out at an agent: debits her wallet, the agent hands over the cash. Call only after the agent's
     * name, place and amount were read back on HER phone and she pressed 1. The agent never sees her PIN.
     */
    @Transactional
    public Outcome cashOut(String phone, Long agentId, BigDecimal amount, String pin) {
        BigDecimal amt = validAmount(amount);
        if (amt.stripTrailingZeros().scale() > 0) {
            throw ApiException.badRequest("Cash comes in whole cedis");   // and every whole amount has a note breakdown
        }
        Long id = idOf(phone);
        Agent agent = loadAgent(agentId);
        String agentLabel = Names.first(agent.getName()) + " at " + agent.getPlace();

        Wallet locked = wallets.lockById(id).orElseThrow();
        Outcome refused = checkPin(locked, pin, amt, agentLabel);
        if (refused != null) return refused;
        refused = checkFundsAndLimit(locked, amt, agentLabel);
        if (refused != null) return refused;

        Instant now = clock.instant();
        String ref = newReceipt();
        locked.setBalance(Money.of(locked.getBalance().subtract(amt)));
        record(locked, WalletTx.Type.CASHOUT, amt, agentLabel, agent.getPhone(), agent.getId(), ref, now);

        sms.queue(locked.getPhone(), "WALLET_CASHOUT",
                templates.walletCashout(locked.getLanguage(), amt, agentLabel, now, locked.getBalance(), ref,
                        CashNotes.sms(cashNotes.breakdown(amt))));
        if (alerts(locked, amt)) {
            sms.queue(locked.getTrustedContactPhone(), "WALLET_ALERT",
                    templates.walletAlertCashout(locked.getLanguage(), Names.first(locked.getName()), amt, agentLabel, now));
            events.publishEvent(new TrustedContactAlertEvent(locked.getTrustedContactPhone(), locked.getName(), true, amt,
                    agentLabel));
        }
        return new Outcome(Status.OK, 0, amt, Money.of(locked.getBalance()), ref, agentLabel);
    }

    // ── Helpers ────────────────────────────────────────────────────────

    /** null when the PIN is right; otherwise the outcome to speak. */
    private Outcome checkPin(Wallet w, String pin, BigDecimal amt, String counterparty) {
        PinGuard.Check c = pins.check(w, pin);
        return switch (c.result()) {
            case OK -> null;
            case WRONG -> new Outcome(Status.WRONG_PIN, c.attemptsLeft(), amt, null, null, counterparty);
            case LOCKED -> new Outcome(Status.PIN_LOCKED, 0, amt, null, null, counterparty);
        };
    }

    private Outcome checkFundsAndLimit(Wallet w, BigDecimal amt, String counterparty) {
        if (w.getBalance().compareTo(amt) < 0) {
            return new Outcome(Status.INSUFFICIENT_FUNDS, 0, amt, null, null, counterparty);
        }
        if (usedToday(w).add(amt).compareTo(limitOf(w)) > 0) {
            return new Outcome(Status.OVER_LIMIT, 0, amt, null, null, counterparty);
        }
        return null;
    }

    /** Sends and cash-outs today (Accra time), including held sends unless she cancelled them. */
    private BigDecimal usedToday(Wallet w) {
        Instant since = LocalDate.now(clock).atStartOfDay(TideWiseApplication.ZONE).toInstant();
        return txs.sumSince(w.getId(), OUTGOING, since).add(txs.sumHeldSince(w.getId(), since));
    }

    private BigDecimal limitOf(Wallet w) {
        return w.getDailyLimit() != null ? w.getDailyLimit() : props.dailyLimit();
    }

    private boolean alerts(Wallet w, BigDecimal amt) {
        if (w.getTrustedContactPhone() == null || w.getTrustedContactPhone().isBlank()) return false;
        BigDecimal threshold = w.getAlertThreshold() != null ? w.getAlertThreshold() : props.alertThreshold();
        return amt.compareTo(threshold) >= 0;
    }

    private WalletTx record(Wallet w, WalletTx.Type type, BigDecimal amt, String counterparty, String counterpartyPhone,
                            Long agentId, String ref, Instant at) {
        WalletTx t = new WalletTx();
        t.setWallet(w);
        t.setType(type);
        t.setAmount(amt);
        t.setBalanceAfter(Money.of(w.getBalance()));
        t.setCounterpartyName(counterparty);
        t.setCounterpartyPhone(counterpartyPhone);
        t.setAgentId(agentId);
        t.setReceipt(ref);
        t.setCreatedAt(at);
        return txs.save(t);
    }

    /** A SEND_IN row: not heard yet, and her phone should ring once this commits. */
    private void received(WalletTx in, String fromName) {
        in.setCounterpartyFullName(fromName);
        in.setAnnounced(false);
        events.publishEvent(new MoneyReceivedEvent(in.getWallet().getPhone(), in.getId()));
    }

    private String newReceipt() {
        for (int i = 0; i < 10; i++) {
            String r = Codes.receipt();
            if (!txs.existsByReceipt(r)) return r;
        }
        throw new IllegalStateException("Could not make a unique receipt code");
    }

    private static BigDecimal validAmount(BigDecimal amount) {
        if (amount == null || amount.signum() <= 0) throw ApiException.badRequest("Amount must be more than 0");
        if (amount.stripTrailingZeros().scale() > 2) throw ApiException.badRequest("Amount can have at most 2 decimal places");
        if (amount.compareTo(MAX_SINGLE) > 0) throw ApiException.badRequest("Amount is too large");
        return Money.of(amount);
    }

    private Wallet load(String phone) {
        String e164 = PhoneNumbers.normalize(phone);
        return wallets.findByPhone(e164).orElseThrow(() ->
                new ApiException(HttpStatus.NOT_FOUND, "WALLET_NOT_FOUND", "No TideWise wallet for this number."));
    }

    private Long idOf(String phone) {
        String e164 = PhoneNumbers.normalize(phone);
        return wallets.findIdByPhone(e164).orElseThrow(() ->
                new ApiException(HttpStatus.NOT_FOUND, "WALLET_NOT_FOUND", "No TideWise wallet for this number."));
    }

    private Agent loadAgent(Long id) {
        if (id == null) throw ApiException.badRequest("Agent is required");
        return agents.findById(id).orElseThrow(() ->
                new ApiException(HttpStatus.NOT_FOUND, "AGENT_NOT_FOUND", "No agent with this id."));
    }

    /** "Rabi at Aboabo, Tamale", or just "Rabi" with no place. */
    private static String label(Wallet w) {
        String first = Names.first(w.getName());
        return w.getPlace() == null || w.getPlace().isBlank() ? first : first + " at " + w.getPlace();
    }

    private WalletView view(Wallet w) {
        return new WalletView(PhoneNumbers.toLocal(w.getPhone()), Names.first(w.getName()), w.getName(), w.getPlace(),
                Money.of(w.getBalance()), w.getLanguage().name().toLowerCase(), w.isLanguageChosen(),
                pins.isLocked(w.getPhone()));
    }

    private static AgentView view(Agent a) {
        return new AgentView(a.getId(), a.getName(), Names.first(a.getName()), a.getPlace());
    }
}
