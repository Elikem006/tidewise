package com.tidewise.voice;

import com.tidewise.agent.CashoutService;
import com.tidewise.common.ApiException;
import com.tidewise.common.RateLimiter;
import com.tidewise.common.Money;
import com.tidewise.common.PhoneNumbers;
import com.tidewise.domain.Language;
import com.tidewise.wallet.CashNotes;
import com.tidewise.wallet.MoneyReceivedEvent;
import com.tidewise.wallet.PinGuard;
import com.tidewise.wallet.TrustedContactAlertEvent;
import com.tidewise.wallet.WalletProperties;
import com.tidewise.wallet.WalletService;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Runs a call as a series of {@link Step}s (docs/VOICE.md). The backend interprets every key press, so the
 * browser phone and a real Africa's Talking line behave the same.
 *
 * Keys (FIN-B brief):
 * - * repeats the current prompt, everywhere (while typing, it also throws away what was typed).
 * - 0 gives help on every menu. While typing a number, amount or PIN, 0 is a digit, so help comes
 *   on the second silence instead.
 * - # alone goes back: to the main menu from a menu or while typing; it cancels at a send read-back or the PIN.
 * - 9 on the main menu plays her last transactions.
 * - A wrong key gets a gentle "sorry" and the same prompt; three in a row also play the help. Never a hang-up.
 * - Silence: first the prompt again, then the help, then a polite goodbye.
 *
 * Privacy: balance and history need her PIN once per call (FIN-B: protects PIN and privacy).
 *
 * Money rules (AGENTS.md):
 * - Read-back before money moves: a send always goes amount, read-back, "1", then the PIN.
 * - The PIN is collected with {@code secret: true}, passed straight to the wallet and never stored, logged or echoed.
 * - A cash-out rings HER phone, reads back the agent and amount, and needs HER "1" and PIN. Silence, hanging up
 *   or declining refuses it.
 */
@Service
public class VoiceFlowService {

    /** One-key menus, where 0 means help. */
    private static final Set<CallState> MENUS = Set.of(CallState.MAIN_MENU, CallState.BALANCE, CallState.HISTORY,
            CallState.LANGUAGE, CallState.LANGUAGE_FIRST, CallState.SEND_READBACK, CallState.SEND_HELD,
            CallState.CASHOUT_READBACK, CallState.RECEIVE_ALERT, CallState.HELPER_ALERT,
            CallState.DATA_OFFER, CallState.DATA_DETAIL, CallState.DATA_SETTINGS);
    /** Alerts read out one by one; any more are summed up ("You also have 2 more payments"). */
    private static final int ALERTS_READ = 3;

    private final CallStore calls;
    private final Prompts prompts;
    private final WalletService wallets;
    private final CashoutService cashouts;
    private final CashNotes cashNotes;
    private final long lockMinutes;
    private final java.time.Duration coolingOff;
    private final RateLimiter limiter;
    private final VoiceDialer dialer;
    private static final org.slf4j.Logger log = org.slf4j.LoggerFactory.getLogger(VoiceFlowService.class);
    /**
     * Ask the data-sharing question after her first send (docs/VOICE.md). On by default; the backend tests that
     * script a send and expect the menu turn it off, and the consent tests turn it on.
     */
    @org.springframework.beans.factory.annotation.Value("${tidewise.voice.data-offer:true}")
    boolean dataOfferEnabled = true;
    /** Free callbacks per phone per 10 minutes: nobody can make her phone ring over and over (or run up AT costs). */
    static final int FLASHES = 5;

    public VoiceFlowService(CallStore calls, Prompts prompts, WalletService wallets, CashoutService cashouts,
                            WalletProperties walletProps, CashNotes cashNotes, RateLimiter limiter, VoiceDialer dialer) {
        this.cashNotes = cashNotes;
        this.limiter = limiter;
        this.dialer = dialer;
        this.calls = calls;
        this.prompts = prompts;
        this.wallets = wallets;
        this.cashouts = cashouts;
        this.lockMinutes = walletProps.pinLock().toMinutes();
        this.coolingOff = walletProps.coolingOff();
    }

    // ── Entry points ───────────────────────────────────────────────────

    /** She dialled the TideWise number. */
    public Step start(String phone) {
        String e164 = PhoneNumbers.normalize(phone);
        Call c = calls.create(e164);
        synchronized (c) {
            return sent(c, welcome(c));
        }
    }

    /** She flashed the number: ring her back (free to her). */
    public void flash(String phone) {
        String e164 = PhoneNumbers.normalize(phone);
        wallets.find(e164).orElseThrow(() ->
                new ApiException(HttpStatus.NOT_FOUND, "WALLET_NOT_FOUND", "No TideWise wallet for this number."));
        if (!limiter.allow("flash:" + e164, FLASHES, java.time.Duration.ofMinutes(10).toMillis())) {
            throw ApiException.tooMany("Too many callbacks for this number. Try again in a few minutes.");
        }
        ring(e164, Call.IncomingReason.CALLBACK, null);
    }

    /**
     * Rings her phone: a new ring is also dialled out on a real line (Africa's Talking mode). A ring that didn't win
     * (something more important is already ringing) dials nothing.
     */
    private Call ring(String phone, Call.IncomingReason reason, Long cashoutId) {
        String before = calls.incoming(phone).map(x -> x.id).orElse(null);
        Call c = calls.ring(phone, reason, cashoutId);
        if (!c.id.equals(before)) dialer.dial(phone);
        return c;
    }

    /** An agent asked for a cash-out: ring her phone so she can approve it there. Returns the call id. */
    public String ringForCashout(String phone, Long cashoutId) {
        String e164 = PhoneNumbers.normalize(phone);
        // A newer cash-out ring replaces an older one: refuse the old request so its agent isn't left waiting.
        calls.incoming(e164).filter(old -> old.incomingReason == Call.IncomingReason.CASHOUT_APPROVAL
                && old.cashoutId != null && !old.cashoutId.equals(cashoutId)).ifPresent(this::refusePendingCashout);
        return ring(e164, Call.IncomingReason.CASHOUT_APPROVAL, cashoutId).id;
    }

    /**
     * Money landed in her wallet and the payment has committed: ring her so she hears who sent how much
     * (FIN-B: every confirmation is spoken). If she's on a call right now, no ring: she hears it at the start of
     * her next call. A payment that rolled back never gets here.
     */
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    public void onMoneyReceived(MoneyReceivedEvent e) {
        if (calls.onCall(e.toPhone())) return;
        ring(e.toPhone(), Call.IncomingReason.RECEIVED, null);
    }

    /**
     * A large send or cash-out from a wallet with a trusted contact, now committed: ring the contact (they also get
     * the SMS). If they are on a call or something more important is ringing, the SMS is the alert.
     */
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    public void onTrustedContactAlert(TrustedContactAlertEvent e) {
        String phone = PhoneNumbers.tryNormalize(e.contactPhone());
        if (phone == null || calls.onCall(phone)) return;
        Call c = ring(phone, Call.IncomingReason.HELPER_ALERT, null);
        synchronized (c) {
            if (c.incomingReason == Call.IncomingReason.HELPER_ALERT && c.helperAlert == null) c.helperAlert = e;
        }
    }

    public record Incoming(boolean ringing, String callId, String reason) {}

    /** The browser phone polls this to know when to ring. */
    public Incoming incoming(String phone) {
        String e164 = PhoneNumbers.normalize(phone);
        return calls.incoming(e164)
                .map(c -> new Incoming(true, c.id, c.incomingReason.name()))
                .orElse(new Incoming(false, null, null));
    }

    /** She answered a call that was ringing. */
    public Step answer(String callId) {
        Call c = calls.active(callId);
        synchronized (c) {
            if (c.state != CallState.RINGING) {
                throw new ApiException(HttpStatus.CONFLICT, "NOT_RINGING", "This call is not ringing.");
            }
            calls.stopRinging(c);
            c.noDataOffer = true;   // a call we rang (cash-out, alert, ring-back) never asks about data sharing
            if (c.incomingReason == Call.IncomingReason.CASHOUT_APPROVAL) {
                // The agent is waiting: go straight to the read-back, in her saved language.
                c.lang = wallets.find(c.phone).map(WalletService.WalletView::lang).orElse("en");
                return sent(c, cashoutReadback(c));
            }
            if (c.incomingReason == Call.IncomingReason.HELPER_ALERT) {
                // They may not have a wallet: their own language if they do, else English.
                c.lang = wallets.find(c.phone).map(WalletService.WalletView::lang).orElse("en");
                return sent(c, helperAlert(c));
            }
            if (c.incomingReason == Call.IncomingReason.RECEIVED) {
                c.lang = wallets.find(c.phone).map(WalletService.WalletView::lang).orElse("en");
                return sent(c, receiveAlert(c));
            }
            return sent(c, welcome(c));
        }
    }

    /** Keys she typed. {@code stepId} is the id of the Step she was answering; null skips the check. */
    public Step input(String callId, String digits, Integer stepId) {
        Call c = calls.active(callId);
        synchronized (c) {
            if (c.state == CallState.RINGING) {
                throw new ApiException(HttpStatus.CONFLICT, "NOT_ANSWERED", "Answer the call first.");
            }
            requireCurrent(c, stepId);
            c.timeouts = 0;
            String k = digits == null ? "" : digits.trim();
            boolean expectStrayHash = c.strayHash;
            c.strayHash = false;
            if (expectStrayHash && k.equals("#")) return sent(c, quiet(c));
            if (c.state == CallState.PRACTICE_OFFER || c.state == CallState.PRACTICE) return sent(c, handle(c, k));
            c.strayHash = autoSent(c, k);
            if (k.equals("*")) return sent(c, repeat(c));
            if (k.equals("0") && MENUS.contains(c.state)) return sent(c, help(c));
            return sent(c, safely(c, () -> handle(c, k)));
        }
    }

    /**
     * An unexpected error (a database lock timeout, a bug) must not reach her as an HTTP 500 and silence: she hears
     * "Sorry, something went wrong" and gets the menu (on a cash-out call, the request is refused and the call ends).
     * Any payment in progress has already rolled back. Deliberate errors (call ended, stale step) pass through.
     */
    private Step safely(Call c, java.util.function.Supplier<Step> work) {
        try {
            return work.get();
        } catch (ApiException e) {
            throw e;
        } catch (RuntimeException e) {
            log.error("Voice step failed in state {} (call {})", c.state, c.id, e);   // never the keys: they may be a PIN
            if (c.cashoutId != null) {
                refusePendingCashout(c);
                return goodbye(c, "common.error");
            }
            return mainMenu(c, List.of(prompts.say("common.error")));
        }
    }

    public Step input(String callId, String digits) {
        return input(callId, digits, null);
    }

    /** Silence: the prompt again, then the help, then goodbye. {@code stepId} as for {@link #input}. */
    public Step timeout(String callId, Integer stepId) {
        Call c = calls.active(callId);
        synchronized (c) {
            if (c.state == CallState.RINGING) {
                throw new ApiException(HttpStatus.CONFLICT, "NOT_ANSWERED", "Answer the call first.");
            }
            requireCurrent(c, stepId);
            c.strayHash = false;
            c.timeouts++;
            if (c.state == CallState.PRACTICE_OFFER || (c.state == CallState.PRACTICE && c.timeouts >= 2)) {
                return sent(c, afterPractice(c, List.of()));   // silence skips practice; never a hang-up
            }
            if (c.state == CallState.DATA_OFFER && c.timeouts >= 2) {
                return sent(c, mainMenu(c, List.of()));   // not answered: nothing is shared; it may be asked once more
            }
            if (c.repeatable == null || c.timeouts >= 3) {
                refusePendingCashout(c); // silence is never a yes
                return sent(c, goodbye(c, "common.timeout_goodbye"));
            }
            return sent(c, c.timeouts == 1 ? c.repeatable : help(c));
        }
    }

    public Step timeout(String callId) {
        return timeout(callId, null);
    }

    /**
     * A key press or timeout answers one Step. If a newer Step has been sent since (a double press, a timeout
     * that fired while a key was in flight), this one is stale and must not move the call on.
     */
    private static void requireCurrent(Call c, Integer stepId) {
        if (stepId != null && stepId != c.stepId) {
            throw new ApiException(HttpStatus.CONFLICT, "STALE_STEP",
                    "That was for an earlier prompt. Use the latest step (stepId " + c.stepId + ").");
        }
    }

    /**
     * Was this a typed entry sent automatically at its last digit? (A full 10-digit number or 4-digit PIN, no #.)
     * Then a lone # right after it is the "then press hash" she was told to press, and is ignored once.
     */
    private static boolean autoSent(Call c, String k) {
        if (c.repeatable == null || c.repeatable.input() == null) return false;
        Step.Input in = c.repeatable.input();
        return "#".equals(in.finishOnKey()) && k.matches("\\d+") && k.length() == in.maxDigits();
    }

    /** The same prompt, nothing new to say: for a stray # the phone should simply wait. */
    private static Step quiet(Call c) {
        if (c.repeatable == null) return new Step(c.id, c.state.name(), c.lang, List.of(), null, false);
        Step r = c.repeatable;
        return new Step(r.callId(), r.state(), r.lang(), List.of(), r.input(), false);
    }

    /** Every Step leaves through here, with a new stepId. */
    private static Step sent(Call c, Step s) {
        c.stepId++;
        return s.withStepId(c.stepId);
    }

    /** The step the call is on now (sent again with a new stepId), e.g. for a real line that asks twice. */
    public Step current(String callId) {
        Call c = calls.active(callId);
        synchronized (c) {
            if (c.repeatable == null) throw new ApiException(HttpStatus.CONFLICT, "CALL_ENDED", "This call has ended.");
            return sent(c, c.repeatable);
        }
    }

    public record Cleared(int callsEnded, int cashoutsRefused) {}

    /**
     * Demo only: un-stick her phone. Ends every call or ring on it (each one refuses its own cash-out, as a
     * hang-up does), then refuses any cash-out still waiting with no call, e.g. after the browser phone was
     * reloaded mid-call. The agent can then ask again at once instead of waiting 2 minutes for it to expire.
     */
    public Cleared clear(String phone) {
        String e164 = PhoneNumbers.normalize(phone);
        int ended = 0;
        for (Call c : calls.openFor(e164)) {
            hangup(c.id);
            ended++;
        }
        int refused = cashouts.refuseAllWaiting(e164);
        return new Cleared(ended, refused);
    }

    /** She hung up, or declined a ringing call. Safe to call twice. */
    public void hangup(String callId) {
        calls.find(callId).ifPresent(c -> {
            synchronized (c) {
                c.ended = true;
                calls.stopRinging(c);
                refusePendingCashout(c);
            }
        });
    }

    // ── The menu tree ──────────────────────────────────────────────────

    private Step handle(Call c, String keys) {
        return switch (c.state) {
            case LANGUAGE_FIRST -> firstLanguageKey(c, keys);
            case PRACTICE_OFFER -> startPractice(c);
            case PRACTICE -> practiceKey(c, keys);
            case MAIN_MENU -> mainMenuKey(c, keys);
            case BALANCE, HISTORY -> infoKey(c, keys);
            case SEND_NUMBER -> sendNumber(c, keys);
            case SEND_AMOUNT -> sendAmount(c, keys);
            case SEND_READBACK -> sendReadbackKey(c, keys);
            case SEND_HELD -> heldKey(c, keys);
            case RECEIVE_ALERT -> receiveKey(c, keys);
            case HELPER_ALERT -> "#".equals(keys) ? goodbye(c, "main.goodbye") : invalid(c);
            case CASHOUT_READBACK -> cashoutReadbackKey(c, keys);
            case PIN -> switch (c.pinFor) {
                case CASHOUT -> cashoutPin(c, keys);
                case VIEW -> viewPin(c, keys);
                case SEND -> pin(c, keys);
                case CONSENT -> consentPin(c, keys);
            };
            case LANGUAGE -> languageKey(c, keys);
            case DATA_OFFER -> dataOfferKey(c, keys);
            case DATA_DETAIL -> dataDetailKey(c, keys);
            case DATA_SETTINGS -> dataSettingsKey(c, keys);
            default -> throw new ApiException(HttpStatus.CONFLICT, "CALL_ENDED", "This call has ended.");
        };
    }

    private Step welcome(Call c) {
        Optional<WalletService.WalletView> w = wallets.find(c.phone);
        if (w.isEmpty()) return goodbye(c, "main.not_registered");
        c.lang = w.get().lang();
        if (!w.get().languageChosen()) {
            // Her first call: choose the language before anything else, then it is remembered.
            c.noDataOffer = true;   // and no data-sharing question on a first call
            return step(c, CallState.LANGUAGE_FIRST, List.of(prompts.say("lang.first")), Step.Input.menu());
        }
        return greeted(c, w.get().firstName());
    }

    /** "Welcome, Zuweira. Press star to repeat..." then the main menu. The key hint is said once per call. */
    private Step greeted(Call c, String firstName) {
        return greeted(c, firstName, true);
    }

    /** keysHint false right after a finished practice, which has just said the same thing. */
    private Step greeted(Call c, String firstName, boolean keysHint) {
        List<Step.Say> lead = new ArrayList<>(List.of(prompts.say("main.welcome", Map.of("name", firstName))));
        if (keysHint) lead.add(prompts.say("main.keys"));
        // Who sent her money, or who her waiting send is for, is private: anyone can dial in with her number.
        // Before the PIN, say only that there is news; the details come with her balance (or history).
        if (!c.pinVerified && (!wallets.unheard(c.phone).isEmpty() || !wallets.held(c.phone).isEmpty())) {
            lead.add(prompts.say("main.news"));
        }
        return mainMenu(c, lead);
    }

    /** The main menu, after any lead-in (welcome, a receipt, an error). */
    private Step mainMenu(Call c, List<Step.Say> leadIn) {
        c.clearSend();
        List<Step.Say> say = new ArrayList<>(List.of(prompts.say("main.menu")));
        if (!wallets.held(c.phone).isEmpty()) say.add(prompts.say("main.cancel_held"));
        Step core = step(c, CallState.MAIN_MENU, say, Step.Input.menu());
        return withLeadIn(core, leadIn);
    }

    private Step mainMenuKey(Call c, String k) {
        return switch (k) {
            case "1" -> viewAfterPin(c, CallState.BALANCE);
            case "2" -> step(c, CallState.SEND_NUMBER, List.of(prompts.say("send.enter_number")), Step.Input.phoneNumber());
            case "3" -> step(c, CallState.LANGUAGE, List.of(prompts.say("lang.menu")), Step.Input.menu());
            case "5" -> startPractice(c);   // hidden key: practise the keypad again (said in help.main)
            case "9" -> viewAfterPin(c, CallState.HISTORY);
            case "8" -> dataSettings(c);
            case "4" -> {
                List<WalletService.HeldView> held = wallets.held(c.phone);
                yield held.isEmpty() ? invalid(c) : cancelHeld(c, held.get(0).id());
            }
            case "#" -> mainMenu(c, List.of());
            default -> invalid(c);
        };
    }

    /**
     * Balance and history are private: the first time in a call, she types her PIN. A correct PIN opens both
     * for the rest of the call. Moving money still asks for the PIN every time.
     */
    private Step viewAfterPin(Call c, CallState target) {
        if (c.pinVerified) return target == CallState.BALANCE ? balance(c) : history(c);
        c.pinFor = Call.PinFor.VIEW;
        c.viewTarget = target;
        return step(c, CallState.PIN, List.of(prompts.say("pin.enter_view")), Step.Input.pin());
    }

    private Step viewPin(Call c, String pin) {
        if (back(pin)) return mainMenu(c, List.of());
        PinGuard.Check check = wallets.checkPin(c.phone, pin);
        return switch (check.result()) {
            case OK -> {
                c.pinVerified = true;
                Step view = c.viewTarget == CallState.HISTORY ? history(c) : balance(c);
                yield withLeadIn(view, receivedSays(c, "receive.missed"));   // "While you were away, Rabi sent you 20 cedis."
            }
            case WRONG -> withLeadIn(step(c, CallState.PIN, List.of(prompts.say("pin.enter_view")), Step.Input.pin()),
                    List.of(prompts.say("pin.wrong", Map.of("tries", tries(check.attemptsLeft())))));
            case LOCKED -> locked(c);
        };
    }

    private Step balance(Call c) {
        BigDecimal b = wallets.balance(c.phone);
        List<Step.Say> say = new ArrayList<>();
        for (WalletService.HeldView h : wallets.held(c.phone)) {
            say.add(prompts.say("balance.held", Map.of("amount", Prompts.amount(h.amount()), "name", h.toName())));
        }
        say.add(prompts.say("balance.say", Map.of("balance", Prompts.amount(b))));
        return step(c, CallState.BALANCE, say, Step.Input.menu());
    }

    private Step history(Call c) {
        List<WalletService.TxView> txs = wallets.history(c.phone, 3);
        if (txs.isEmpty()) return step(c, CallState.HISTORY, List.of(prompts.say("history.none")), Step.Input.menu());
        List<String> items = new ArrayList<>();
        for (WalletService.TxView t : txs) {
            items.add(prompts.say("history.item." + t.type(), Map.of("amount", Money.spoken(t.amount()),
                    "name", t.counterparty() == null ? "" : t.counterparty())).text());
        }
        return step(c, CallState.HISTORY, List.of(prompts.say("history.say", Map.of("items", String.join(" ", items)))),
                Step.Input.menu());
    }

    /** Balance and history: 9 plays the last transactions, # goes back. */
    private Step infoKey(Call c, String k) {
        return switch (k) {
            case "9" -> history(c);
            case "#" -> mainMenu(c, List.of());
            default -> invalid(c);
        };
    }

    /** # alone (or nothing) while typing: go back. */
    private static boolean back(String keys) {
        return keys.isEmpty() || keys.equals("#");
    }

    private Step sendNumber(Call c, String keys) {
        if (back(keys)) return mainMenu(c, List.of());
        String e164 = PhoneNumbers.tryNormalize(keys.replace("#", ""));
        Optional<WalletService.WalletView> to = e164 == null ? Optional.empty() : wallets.find(e164);
        if (to.isEmpty()) {
            return step(c, CallState.SEND_NUMBER, List.of(prompts.say("send.unknown_number")), Step.Input.phoneNumber());
        }
        if (e164.equals(c.phone)) {
            return step(c, CallState.SEND_NUMBER, List.of(prompts.say("send.self")), Step.Input.phoneNumber());
        }
        c.sendTo = e164;
        c.sendToName = to.get().name();
        c.sendToPlace = to.get().place();
        return step(c, CallState.SEND_AMOUNT, List.of(prompts.say("send.enter_amount")), Step.Input.amount());
    }

    private Step sendAmount(Call c, String keys) {
        if (back(keys)) return mainMenu(c, List.of());
        String digits = keys.replace("#", "");
        BigDecimal amount = digits.matches("\\d{1,5}") ? new BigDecimal(digits) : null;
        if (amount == null || amount.signum() <= 0 || amount.compareTo(new BigDecimal("10000")) > 0) {
            return withLeadIn(step(c, CallState.SEND_AMOUNT, List.of(prompts.say("send.enter_amount")), Step.Input.amount()),
                    List.of(prompts.say("common.invalid")));
        }
        c.sendAmount = amount;
        return sendReadback(c);
    }

    /** "You are sending 200 cedis to Abdul Rahman. Press 1 to confirm, or 2 to cancel." Full name, as in the brief. */
    private Step sendReadback(Call c) {
        return step(c, CallState.SEND_READBACK, List.of(prompts.say("send.readback", Map.of(
                "amount", Prompts.amount(c.sendAmount), "name", c.sendToName))), Step.Input.menu());
    }

    private Step sendReadbackKey(Call c, String k) {
        return switch (k) {
            case "1" -> {
                c.pinFor = Call.PinFor.SEND;
                yield step(c, CallState.PIN, List.of(prompts.say("pin.enter")), Step.Input.pin());
            }
            case "2", "#" -> mainMenu(c, List.of(prompts.say("send.cancelled")));
            default -> invalid(c);
        };
    }

    /** The only place a send moves money. Reached only from the read-back's "1". */
    private Step pin(Call c, String pin) {
        if (back(pin)) return mainMenu(c, List.of(prompts.say("send.cancelled")));
        if (c.sendTo == null || c.sendAmount == null) return mainMenu(c, List.of(prompts.say("common.error")));
        WalletService.Outcome o;
        try {
            o = wallets.send(c.phone, c.sendTo, c.sendAmount, pin);
        } catch (ApiException e) {
            return mainMenu(c, List.of(prompts.say("common.error")));
        }
        if (o.status() != WalletService.Status.WRONG_PIN && o.status() != WalletService.Status.PIN_LOCKED) {
            c.pinVerified = true; // the PIN was right, whatever happened to the payment
        }
        return switch (o.status()) {
            case OK -> o.held() ? held(c, o) : afterSend(c, prompts.say("send.done", Map.of(
                    "amount", Prompts.amount(o.amount()), "name", c.sendToName, "balance", Prompts.amount(o.balanceAfter()))));
            case WRONG_PIN -> wrongPin(c, o.attemptsLeft());
            case PIN_LOCKED -> locked(c);
            case INSUFFICIENT_FUNDS -> mainMenu(c, List.of(prompts.say("send.insufficient",
                    Map.of("balance", Prompts.amount(wallets.balance(c.phone))))));
            case OVER_LIMIT -> mainMenu(c, List.of(prompts.say("limit.daily",
                    Map.of("remaining", Prompts.amount(wallets.remainingToday(c.phone))))));
        };
    }

    /** A large send is waiting: tell her when it goes, and that 2 cancels it now. */
    private Step held(Call c, WalletService.Outcome o) {
        c.heldTransferId = o.transferId();
        String name = c.sendToName;
        c.clearSend();
        return step(c, CallState.SEND_HELD, List.of(prompts.say("send.held", Map.of(
                "amount", Prompts.amount(o.amount()), "name", name, "wait", waitText()))), Step.Input.menu());
    }

    private Step heldKey(Call c, String k) {
        return switch (k) {
            case "2" -> cancelHeld(c, c.heldTransferId);
            case "#" -> mainMenu(c, List.of());
            default -> invalid(c);
        };
    }

    private Step cancelHeld(Call c, Long transferId) {
        WalletService.Cancelled x = wallets.cancelHeld(c.phone, transferId);
        if (x == null) return mainMenu(c, List.of(prompts.say("send.too_late")));
        return mainMenu(c, List.of(prompts.say("send.held_cancelled", Map.of(
                "amount", Prompts.amount(x.amount()), "balance", Prompts.amount(x.balanceAfter())))));
    }

    /** "2 minutes", "1 minute", "30 seconds". */
    private String waitText() {
        long s = coolingOff.toSeconds();
        if (s < 60) return s + (s == 1 ? " second" : " seconds");
        long m = Math.round(s / 60.0);
        return m + (m == 1 ? " minute" : " minutes");
    }

    private Step wrongPin(Call c, int attemptsLeft) {
        return withLeadIn(step(c, CallState.PIN, List.of(prompts.say("pin.enter")), Step.Input.pin()),
                List.of(prompts.say("pin.wrong", Map.of("tries", tries(attemptsLeft)))));
    }

    // ── Money received ─────────────────────────────────────────────────

    /** "This is TideWise. Rabi Abdulai sent you 20 cedis. Press 1 for the main menu, or hash to end the call." */
    private Step receiveAlert(Call c) {
        List<Step.Say> news = receivedSays(c, "receive.say");
        if (news.isEmpty()) return welcome(c);   // already heard (e.g. on another call): a normal call
        List<Step.Say> say = new ArrayList<>();
        say.add(prompts.say("receive.intro"));
        say.addAll(news);
        say.add(prompts.say("receive.menu"));
        return step(c, CallState.RECEIVE_ALERT, say, Step.Input.menu());
    }

    private Step receiveKey(Call c, String k) {
        return switch (k) {
            case "1" -> mainMenu(c, List.of());
            case "#" -> goodbye(c, "main.goodbye");
            default -> invalid(c);
        };
    }

    /**
     * Who sent how much, for every payment she hasn't heard about yet, then marks them heard. Never her balance:
     * whoever answers her phone hears only this, and the balance stays behind her PIN.
     */
    private List<Step.Say> receivedSays(Call c, String key) {
        List<WalletService.ReceivedView> unheard = wallets.unheard(c.phone);
        if (unheard.isEmpty()) return List.of();
        List<Step.Say> say = new ArrayList<>();
        for (WalletService.ReceivedView r : unheard.subList(0, Math.min(ALERTS_READ, unheard.size()))) {
            say.add(prompts.say(key, Map.of("name", r.fromName(), "amount", Prompts.amount(r.amount()))));
        }
        int more = unheard.size() - ALERTS_READ;
        if (more > 0) {
            say.add(prompts.say("receive.more", Map.of("more", more == 1 ? "1 more payment" : more + " more payments")));
        }
        wallets.markHeard(unheard.stream().map(WalletService.ReceivedView::txId).toList());
        return say;
    }

    // ── Trusted contact alert ──────────────────────────────────────────

    /**
     * "This is TideWise, with a safety alert. Zuweira Abdulai is sending 250 cedis to Issahaku Mahama. If this was not
     * expected, please call Zuweira." No menu and nothing about her account: only what happened, so they can check on her.
     */
    private Step helperAlert(Call c) {
        TrustedContactAlertEvent e = c.helperAlert;
        if (e == null) return goodbye(c, "main.goodbye");
        Step.Say what = e.cashOut()
                ? prompts.say("helper.cashout", Map.of("owner", e.ownerName(), "amount", Prompts.amount(e.amount()), "name", e.counterparty()))
                : prompts.say("helper.send", Map.of("owner", e.ownerName(), "amount", Prompts.amount(e.amount()), "name", e.counterparty()));
        return step(c, CallState.HELPER_ALERT, List.of(prompts.say("helper.intro"), what,
                prompts.say("helper.menu", Map.of("first", com.tidewise.service.Names.first(e.ownerName())))), Step.Input.menu());
    }

    // ── Agent cash-out, approved on her own phone ─────────────────────

    private Step cashoutReadback(Call c) {
        CashoutService.Details d = cashouts.details(c.cashoutId);
        if (!d.waiting()) return goodbye(c, "cashout.expired");
        // Agent, amount, then the notes she will get, all before "press 1" (FIN-B: she can't be short-changed).
        return step(c, CallState.CASHOUT_READBACK, List.of(
                prompts.say("cashout.readback", Map.of("name", d.agentFirstName(), "place", d.agentPlace(),
                        "amount", Prompts.amount(d.amount()))),
                prompts.say("cashout.notes", Map.of("notes", notes(d.amount()))),
                prompts.say("cashout.confirm")), Step.Input.menu());
    }

    private Step cashoutReadbackKey(Call c, String k) {
        return switch (k) {
            case "1" -> {
                if (!cashouts.details(c.cashoutId).waiting()) yield goodbye(c, "cashout.expired");
                c.pinFor = Call.PinFor.CASHOUT;
                yield step(c, CallState.PIN, List.of(prompts.say("pin.enter")), Step.Input.pin());
            }
            case "2" -> refuseCashout(c);
            default -> invalid(c);
        };
    }

    /** The only place a cash-out moves money. Reached only from the cash-out read-back's "1". */
    private Step cashoutPin(Call c, String pin) {
        if (back(pin)) return refuseCashout(c);
        CashoutService.Approval a;
        try {
            a = cashouts.approve(c.cashoutId, pin);
        } catch (RuntimeException e) {
            refusePendingCashout(c);   // the agent sees REFUSED at once, not a request stuck "waiting"
            return goodbye(c, "common.error");
        }
        if (a.outcome() == null) return goodbye(c, "cashout.expired");
        WalletService.Outcome o = a.outcome();
        return switch (o.status()) {
            case OK -> goodbye(c, List.of(prompts.say("cashout.done", Map.of("amount", Prompts.amount(o.amount()),
                    "balance", Prompts.amount(o.balanceAfter()))),
                    prompts.say("cashout.count", Map.of("notes", notes(o.amount()))),   // so she can check what's in her hand
                    prompts.say("main.goodbye")));
            case WRONG_PIN -> wrongPin(c, o.attemptsLeft());
            case PIN_LOCKED -> locked(c);
            case INSUFFICIENT_FUNDS -> goodbye(c, List.of(prompts.say("cashout.insufficient",
                    Map.of("balance", Prompts.amount(wallets.balance(c.phone)))), prompts.say("main.goodbye")));
            case OVER_LIMIT -> goodbye(c, List.of(prompts.say("limit.daily",
                    Map.of("remaining", Prompts.amount(wallets.remainingToday(c.phone)))), prompts.say("main.goodbye")));
        };
    }

    private Prompts.Notes notes(BigDecimal amount) {
        List<CashNotes.NoteCount> b = cashNotes.breakdown(amount);
        return new Prompts.Notes(b, cashNotes.spoken(b));
    }

    private Step refuseCashout(Call c) {
        cashouts.refuse(c.cashoutId);
        return goodbye(c, "cashout.refused");
    }

    private void refusePendingCashout(Call c) {
        if (c.cashoutId == null) return;
        try {
            cashouts.refuse(c.cashoutId);
        } catch (RuntimeException ignored) {
            // the call is ending anyway; the request expires by itself after 2 minutes
        }
    }

    private Step locked(Call c) {
        c.state = CallState.PIN_LOCKED;
        c.ended = true;
        c.repeatable = null;
        return new Step(c.id, CallState.PIN_LOCKED.name(), c.lang,
                List.of(prompts.say("pin.locked", Map.of("minutes", String.valueOf(lockMinutes)))), null, true);
    }

    // ── Data-sharing consent (docs/VOICE.md "Data sharing") ────────────
    // Off by default. Silence, #, 2, a hang-up or a wrong PIN never mean yes. A yes needs her PIN; stopping does not.
    // TideWise works the same whatever she chooses. The prototype stores only the choice: nothing is recorded.

    /** "Sent 30 cedis to Rabi." then, the first time only, the data-sharing question instead of the menu. */
    private Step afterSend(Call c, Step.Say done) {
        if (!dataOfferEnabled || c.noDataOffer || !wallets.shouldOfferData(c.phone)) return mainMenu(c, List.of(done));
        c.noDataOffer = true;   // once per call at most
        wallets.markDataOffered(c.phone);
        return withLeadIn(step(c, CallState.DATA_OFFER, List.of(prompts.say("data.offer")), Step.Input.menu()), List.of(done));
    }

    private Step dataOfferKey(Call c, String k) {
        return switch (k) {
            case "1" -> dataDetail(c);
            case "2", "#" -> dataDeclined(c);
            default -> invalid(c);
        };
    }

    private Step dataDetail(Call c) {
        return step(c, CallState.DATA_DETAIL, List.of(prompts.say("data.detail"), prompts.say("data.choice")), Step.Input.menu());
    }

    private Step dataDetailKey(Call c, String k) {
        com.tidewise.wallet.ConsentEvent.Level level = switch (k) {
            case "1" -> com.tidewise.wallet.ConsentEvent.Level.VOICE;
            case "2" -> com.tidewise.wallet.ConsentEvent.Level.USAGE;
            default -> null;
        };
        if (level != null) {
            c.consentChoice = level;
            c.pinFor = Call.PinFor.CONSENT;
            return step(c, CallState.PIN, List.of(prompts.say("pin.enter_consent")), Step.Input.pin());
        }
        if (k.equals("3") || k.equals("#")) return dataDeclined(c);
        return invalid(c);
    }

    /** A no is an answer too: recorded, so she isn't asked again. */
    private Step dataDeclined(Call c) {
        wallets.recordConsent(c.phone, com.tidewise.wallet.ConsentEvent.Level.NONE, c.lang);
        return mainMenu(c, List.of(prompts.say("data.declined")));
    }

    /** Only the account holder can say yes: her PIN, every time, even if she typed it earlier in the call. */
    private Step consentPin(Call c, String pin) {
        if (back(pin) || c.consentChoice == null) {
            c.consentChoice = null;
            return mainMenu(c, List.of(prompts.say("data.declined")));   // nothing saved, nothing shared
        }
        PinGuard.Check check = wallets.checkPin(c.phone, pin);
        return switch (check.result()) {
            case OK -> {
                c.pinVerified = true;
                com.tidewise.wallet.ConsentEvent.Level level = c.consentChoice;
                c.consentChoice = null;
                wallets.recordConsent(c.phone, level, c.lang);
                yield mainMenu(c, List.of(prompts.say("data.saved", Map.of("what", sharingText(level)))));
            }
            case WRONG -> withLeadIn(step(c, CallState.PIN, List.of(prompts.say("pin.enter_consent")), Step.Input.pin()),
                    List.of(prompts.say("pin.wrong", Map.of("tries", tries(check.attemptsLeft())))));
            case LOCKED -> locked(c);
        };
    }

    /** Main menu 8. */
    private Step dataSettings(Call c) {
        com.tidewise.wallet.ConsentEvent.Level level = wallets.dataConsent(c.phone);
        List<Step.Say> say = level == com.tidewise.wallet.ConsentEvent.Level.NONE
                ? List.of(prompts.say("data.status_off"), prompts.say("data.settings_off"))
                : List.of(prompts.say("data.status_on", Map.of("what", sharingText(level))), prompts.say("data.settings_on"));
        return step(c, CallState.DATA_SETTINGS, say, Step.Input.menu());
    }

    private Step dataSettingsKey(Call c, String k) {
        boolean sharing = wallets.dataConsent(c.phone) != com.tidewise.wallet.ConsentEvent.Level.NONE;
        return switch (k) {
            case "1" -> {
                if (!sharing) yield dataDetail(c);
                // Stopping needs no PIN, like cancelling a held send: it can only make her safer
                wallets.recordConsent(c.phone, com.tidewise.wallet.ConsentEvent.Level.NONE, c.lang);
                yield mainMenu(c, List.of(prompts.say("data.stopped")));
            }
            case "#" -> mainMenu(c, List.of());
            default -> invalid(c);
        };
    }

    /** {what} in data.saved and data.status_on. */
    private String sharingText(com.tidewise.wallet.ConsentEvent.Level level) {
        return prompts.template(level == com.tidewise.wallet.ConsentEvent.Level.VOICE ? "data.what_voice" : "data.what_usage");
    }

    // ── Language ───────────────────────────────────────────────────────

    /** English or Dagbani (FIN-B). Twi stays in the code for later but is not offered. */
    private static Language chosen(String k) {
        return switch (k) {
            case "1" -> Language.EN;
            case "2" -> Language.DAG;
            default -> null;
        };
    }

    private Step firstLanguageKey(Call c, String k) {
        Language lang = chosen(k);
        if (lang == null) return invalid(c);
        wallets.setLanguage(c.phone, lang);
        c.lang = lang.name().toLowerCase();
        return step(c, CallState.PRACTICE_OFFER, List.of(prompts.say("practice.offer")), Step.Input.offer());
    }

    // ── Keypad practice (first call only; no money, no PIN) ───────────

    /** key she must press, prompt key, and how the key is said back */
    private static final String[][] LESSONS = {
            {"5", "practice.5"}, {"2", "practice.2"}, {"1", "practice.1"},
            {"0", "practice.0"}, {"*", "practice.star"}, {"#", "practice.hash"}
    };

    private Step startPractice(Call c) {
        c.lesson = 0;
        c.practiceWrong = 0;
        return withLeadIn(lesson(c), List.of(prompts.say("practice.intro")));
    }

    private Step lesson(Call c) {
        return step(c, CallState.PRACTICE, List.of(prompts.say(LESSONS[c.lesson][1])), Step.Input.menu());
    }

    private Step practiceKey(Call c, String k) {
        boolean right = k.equals(LESSONS[c.lesson][0]);
        if (!right && ++c.practiceWrong < 3) {
            return withLeadIn(c.repeatable, List.of(prompts.say("practice.wrong", Map.of("key", keyName(k)))));
        }
        Step.Say word = prompts.say(right ? "practice.good" : "practice.later");
        c.practiceWrong = 0;
        if (++c.lesson < LESSONS.length) return withLeadIn(lesson(c), List.of(word));
        return afterPractice(c, List.of(word, prompts.say("practice.done")));
    }

    /** Practice is over (done or skipped): the usual welcome and main menu. */
    private Step afterPractice(Call c, List<Step.Say> leadIn) {
        boolean finished = !leadIn.isEmpty();
        Step menu = greeted(c, wallets.find(c.phone).map(WalletService.WalletView::firstName).orElse(""), !finished);
        return withLeadIn(menu, leadIn);
    }

    private static String keyName(String k) {
        return switch (k) {
            case "*" -> "star";
            case "#" -> "hash";
            case "" -> "nothing";
            default -> k;
        };
    }

    private Step languageKey(Call c, String k) {
        Language lang = chosen(k);
        if (lang != null) {
            wallets.setLanguage(c.phone, lang);
            c.lang = lang.name().toLowerCase();
            return mainMenu(c, List.of(prompts.say("lang.set")));
        }
        if (k.equals("#")) return mainMenu(c, List.of());
        return invalid(c);
    }

    // ── Repeat, help, wrong keys ───────────────────────────────────────

    private Step repeat(Call c) {
        return c.repeatable != null ? c.repeatable : mainMenu(c, List.of());
    }

    private Step help(Call c) {
        if (c.repeatable == null) return mainMenu(c, List.of(prompts.say("help.main")));
        return withLeadIn(c.repeatable, List.of(prompts.say(helpKey(c.state))));
    }

    static String helpKey(CallState state) {
        return switch (state) {
            case BALANCE, HISTORY -> "help.info";
            case SEND_NUMBER -> "help.send_number";
            case SEND_AMOUNT -> "help.amount";
            case SEND_READBACK -> "help.readback";
            case PIN -> "help.pin";
            case LANGUAGE, LANGUAGE_FIRST -> "help.language";
            case CASHOUT_READBACK -> "help.cashout";
            case SEND_HELD -> "help.held";
            case RECEIVE_ALERT -> "help.receive";
            case HELPER_ALERT -> "help.helper";
            case DATA_OFFER, DATA_DETAIL, DATA_SETTINGS -> "help.data";
            default -> "help.main";
        };
    }

    /** "Sorry, that key is not on the menu." and the same prompt; the third wrong key in a row adds the help. */
    private Step invalid(Call c) {
        if (c.repeatable == null) return mainMenu(c, List.of(prompts.say("common.invalid")));
        c.wrongKeys++;
        if (c.wrongKeys >= 3) {
            c.wrongKeys = 0;
            return withLeadIn(c.repeatable, List.of(prompts.say("common.invalid"), prompts.say(helpKey(c.state))));
        }
        return withLeadIn(c.repeatable, List.of(prompts.say("common.invalid")));
    }

    // ── Building steps ─────────────────────────────────────────────────

    /** A step she can hear again with * or after a silence. */
    private Step step(Call c, CallState state, List<Step.Say> say, Step.Input input) {
        if (c.state != state) c.timeouts = 0;   // e.g. silence skipped practice: the menu gets its own full ladder
        c.state = state;
        c.wrongKeys = 0;
        Step s = new Step(c.id, state.name(), c.lang, List.copyOf(say), input, false);
        c.repeatable = s;
        return s;
    }

    /** One-off feedback before a step; not repeated by * or a timeout. */
    private static Step withLeadIn(Step core, List<Step.Say> leadIn) {
        if (leadIn.isEmpty()) return core;
        List<Step.Say> all = new ArrayList<>(leadIn);
        all.addAll(core.say());
        return new Step(core.callId(), core.state(), core.lang(), List.copyOf(all), core.input(), core.end());
    }

    private Step goodbye(Call c, String key) {
        return goodbye(c, List.of(prompts.say(key)));
    }

    private Step goodbye(Call c, List<Step.Say> say) {
        c.state = CallState.DONE;
        c.ended = true;
        c.repeatable = null;
        calls.stopRinging(c);
        return new Step(c.id, CallState.DONE.name(), c.lang, List.copyOf(say), null, true);
    }

    private static String tries(int n) {
        return n == 1 ? "1 try" : n + " tries";
    }
}
