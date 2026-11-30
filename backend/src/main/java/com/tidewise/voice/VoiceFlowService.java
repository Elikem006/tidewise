package com.tidewise.voice;

import com.tidewise.agent.CashoutService;
import com.tidewise.common.ApiException;
import com.tidewise.common.Money;
import com.tidewise.common.PhoneNumbers;
import com.tidewise.domain.Language;
import com.tidewise.wallet.WalletProperties;
import com.tidewise.wallet.WalletService;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Runs a call as a series of {@link Step}s (docs/VOICE.md). The backend interprets every key press, so the
 * browser phone and a real Africa's Talking line behave the same.
 *
 * Rules (AGENTS.md):
 * - Read-back before money moves: a send always goes amount, then "You are sending X to Y at Z. Press 1",
 *   then the PIN. There is no path to the PIN that skips the read-back.
 * - The PIN is collected with {@code secret: true}, passed straight to the wallet and never stored, logged or echoed.
 * - On menus (one key), 9 repeats and 0 goes to the main menu. While typing a number, amount or PIN,
 *   9 and 0 are digits, so * goes back to the main menu instead.
 * - Silence: the prompt is repeated once, then the call ends politely. Silence or hanging up on a cash-out
 *   approval refuses it: only her "1" and PIN can say yes.
 * - The agent never handles her phone: a cash-out rings HER phone, reads back the agent's name, place
 *   and amount, and is approved with HER PIN.
 */
@Service
public class VoiceFlowService {

    private final CallStore calls;
    private final Prompts prompts;
    private final WalletService wallets;
    private final CashoutService cashouts;
    private final long lockMinutes;

    public VoiceFlowService(CallStore calls, Prompts prompts, WalletService wallets, CashoutService cashouts,
                            WalletProperties walletProps) {
        this.calls = calls;
        this.prompts = prompts;
        this.wallets = wallets;
        this.cashouts = cashouts;
        this.lockMinutes = walletProps.pinLock().toMinutes();
    }

    // ── Entry points ───────────────────────────────────────────────────

    /** She dialled the TideWise number. */
    public Step start(String phone) {
        String e164 = PhoneNumbers.normalize(phone);
        Call c = calls.create(e164);
        synchronized (c) {
            return welcome(c);
        }
    }

    /** She flashed the number: ring her back (free to her). */
    public void flash(String phone) {
        String e164 = PhoneNumbers.normalize(phone);
        wallets.find(e164).orElseThrow(() ->
                new ApiException(HttpStatus.NOT_FOUND, "WALLET_NOT_FOUND", "No TideWise wallet for this number."));
        calls.ring(e164, Call.IncomingReason.CALLBACK, null);
    }

    /** An agent asked for a cash-out: ring her phone so she can approve it there. Returns the call id. */
    public String ringForCashout(String phone, Long cashoutId) {
        return calls.ring(PhoneNumbers.normalize(phone), Call.IncomingReason.CASHOUT_APPROVAL, cashoutId).id;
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
            if (c.incomingReason == Call.IncomingReason.CASHOUT_APPROVAL) {
                c.lang = wallets.find(c.phone).map(WalletService.WalletView::lang).orElse("en");
                return cashoutReadback(c);
            }
            return welcome(c);
        }
    }

    public Step input(String callId, String digits) {
        Call c = calls.active(callId);
        synchronized (c) {
            if (c.state == CallState.RINGING) {
                throw new ApiException(HttpStatus.CONFLICT, "NOT_ANSWERED", "Answer the call first.");
            }
            c.timeouts = 0;
            return handle(c, digits == null ? "" : digits.trim());
        }
    }

    /** 8 seconds of silence: repeat the prompt once, then say goodbye. */
    public Step timeout(String callId) {
        Call c = calls.active(callId);
        synchronized (c) {
            if (c.state == CallState.RINGING) {
                throw new ApiException(HttpStatus.CONFLICT, "NOT_ANSWERED", "Answer the call first.");
            }
            c.timeouts++;
            if (c.timeouts >= 2 || c.repeatable == null) {
                refusePendingCashout(c); // silence is never a yes
                return goodbye(c, "common.timeout_goodbye");
            }
            return c.repeatable;
        }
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
            case MAIN_MENU -> mainMenuKey(c, keys);
            case BALANCE, HISTORY -> infoKey(c, keys);
            case SEND_NUMBER -> sendNumber(c, keys);
            case SEND_AMOUNT -> sendAmount(c, keys);
            case SEND_READBACK -> sendReadbackKey(c, keys);
            case CASHOUT_READBACK -> cashoutReadbackKey(c, keys);
            case PIN -> c.pinFor == Call.PinFor.CASHOUT ? cashoutPin(c, keys) : pin(c, keys);
            case LANGUAGE -> languageKey(c, keys);
            default -> throw new ApiException(HttpStatus.CONFLICT, "CALL_ENDED", "This call has ended.");
        };
    }

    private Step welcome(Call c) {
        Optional<WalletService.WalletView> w = wallets.find(c.phone);
        if (w.isEmpty()) return goodbye(c, "main.not_registered");
        c.lang = w.get().lang();
        return mainMenu(c, List.of(prompts.say("main.welcome", Map.of("name", w.get().firstName()))));
    }

    /** The main menu, after any lead-in (welcome, a receipt, an error). */
    private Step mainMenu(Call c, List<Step.Say> leadIn) {
        c.clearSend();
        Step core = step(c, CallState.MAIN_MENU, List.of(prompts.say("main.menu")), Step.Input.menu());
        return withLeadIn(core, leadIn);
    }

    private Step mainMenuKey(Call c, String k) {
        return switch (k) {
            case "1" -> balance(c);
            case "2" -> step(c, CallState.SEND_NUMBER, List.of(prompts.say("send.enter_number")), Step.Input.phoneNumber());
            case "3" -> history(c);
            case "4" -> step(c, CallState.LANGUAGE, List.of(prompts.say("lang.menu")), Step.Input.menu());
            case "9", "0" -> mainMenu(c, List.of());
            default -> invalid(c);
        };
    }

    private Step balance(Call c) {
        BigDecimal b = wallets.balance(c.phone);
        return step(c, CallState.BALANCE, List.of(prompts.say("balance.say", Map.of("balance", Money.spoken(b)))), Step.Input.menu());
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

    /** Balance and history: 9 repeats, 0 back to the main menu. */
    private Step infoKey(Call c, String k) {
        return switch (k) {
            case "9" -> c.state == CallState.BALANCE ? balance(c) : history(c);
            case "0" -> mainMenu(c, List.of());
            default -> invalid(c);
        };
    }

    private Step sendNumber(Call c, String keys) {
        if (keys.equals("*")) return mainMenu(c, List.of());
        String e164 = PhoneNumbers.tryNormalize(keys.replace("#", ""));
        Optional<WalletService.WalletView> to = e164 == null ? Optional.empty() : wallets.find(e164);
        if (to.isEmpty()) {
            return step(c, CallState.SEND_NUMBER, List.of(prompts.say("send.unknown_number")), Step.Input.phoneNumber());
        }
        if (e164.equals(c.phone)) {
            return step(c, CallState.SEND_NUMBER, List.of(prompts.say("send.self")), Step.Input.phoneNumber());
        }
        c.sendTo = e164;
        c.sendToName = to.get().firstName();
        c.sendToPlace = to.get().place();
        return step(c, CallState.SEND_AMOUNT, List.of(prompts.say("send.enter_amount")), Step.Input.amount());
    }

    private Step sendAmount(Call c, String keys) {
        if (keys.equals("*")) return mainMenu(c, List.of());
        String digits = keys.replace("#", "");
        BigDecimal amount = digits.matches("\\d{1,5}") ? new BigDecimal(digits) : null;
        if (amount == null || amount.signum() <= 0 || amount.compareTo(new BigDecimal("10000")) > 0) {
            return withLeadIn(step(c, CallState.SEND_AMOUNT, List.of(prompts.say("send.enter_amount")), Step.Input.amount()),
                    List.of(prompts.say("common.invalid")));
        }
        c.sendAmount = amount;
        return sendReadback(c);
    }

    private Step sendReadback(Call c) {
        String place = c.sendToPlace == null || c.sendToPlace.isBlank() ? "TideWise" : c.sendToPlace;
        return step(c, CallState.SEND_READBACK, List.of(prompts.say("send.readback", Map.of(
                "amount", Money.spoken(c.sendAmount), "name", c.sendToName, "place", place))), Step.Input.menu());
    }

    private Step sendReadbackKey(Call c, String k) {
        return switch (k) {
            case "1" -> {
                c.pinFor = Call.PinFor.SEND;
                yield step(c, CallState.PIN, List.of(prompts.say("pin.enter")), Step.Input.pin());
            }
            case "2" -> mainMenu(c, List.of(prompts.say("send.cancelled")));
            case "9" -> sendReadback(c);
            case "0" -> mainMenu(c, List.of());
            default -> invalid(c);
        };
    }

    /** The only place money moves. Reached only from the read-back's "1". */
    private Step pin(Call c, String pin) {
        if (pin.equals("*")) return mainMenu(c, List.of(prompts.say("send.cancelled")));
        if (c.sendTo == null || c.sendAmount == null) return mainMenu(c, List.of(prompts.say("common.error")));
        WalletService.Outcome o;
        try {
            o = wallets.send(c.phone, c.sendTo, c.sendAmount, pin);
        } catch (ApiException e) {
            return mainMenu(c, List.of(prompts.say("common.error")));
        }
        return switch (o.status()) {
            case OK -> mainMenu(c, List.of(prompts.say("send.done", Map.of("amount", Money.spoken(o.amount()),
                    "name", c.sendToName, "balance", Money.spoken(o.balanceAfter())))));
            case WRONG_PIN -> withLeadIn(step(c, CallState.PIN, List.of(prompts.say("pin.enter")), Step.Input.pin()),
                    List.of(prompts.say("pin.wrong", Map.of("tries", tries(o.attemptsLeft())))));
            case PIN_LOCKED -> locked(c);
            case INSUFFICIENT_FUNDS -> mainMenu(c, List.of(prompts.say("send.insufficient",
                    Map.of("balance", Money.spoken(wallets.balance(c.phone))))));
            case OVER_LIMIT -> mainMenu(c, List.of(prompts.say("limit.daily",
                    Map.of("remaining", Money.spoken(wallets.remainingToday(c.phone))))));
        };
    }

    // -- Agent cash-out, approved on her own phone --------------------

    private Step cashoutReadback(Call c) {
        CashoutService.Details d = cashouts.details(c.cashoutId);
        if (!d.waiting()) return goodbye(c, "cashout.expired");
        return step(c, CallState.CASHOUT_READBACK, List.of(prompts.say("cashout.readback", Map.of(
                "name", d.agentFirstName(), "place", d.agentPlace(), "amount", Money.spoken(d.amount())))), Step.Input.menu());
    }

    private Step cashoutReadbackKey(Call c, String k) {
        return switch (k) {
            case "1" -> {
                if (!cashouts.details(c.cashoutId).waiting()) yield goodbye(c, "cashout.expired");
                c.pinFor = Call.PinFor.CASHOUT;
                yield step(c, CallState.PIN, List.of(prompts.say("pin.enter")), Step.Input.pin());
            }
            case "2", "0" -> refuseCashout(c);
            case "9" -> cashoutReadback(c);
            default -> invalid(c);
        };
    }

    /** The only place a cash-out moves money. Reached only from the cash-out read-back's "1". */
    private Step cashoutPin(Call c, String pin) {
        if (pin.equals("*")) return refuseCashout(c);
        CashoutService.Approval a;
        try {
            a = cashouts.approve(c.cashoutId, pin);
        } catch (ApiException e) {
            return goodbye(c, "common.error");
        }
        if (a.outcome() == null) return goodbye(c, "cashout.expired");
        WalletService.Outcome o = a.outcome();
        return switch (o.status()) {
            case OK -> goodbye(c, List.of(prompts.say("cashout.done", Map.of("amount", Money.spoken(o.amount()),
                    "balance", Money.spoken(o.balanceAfter()))), prompts.say("main.goodbye")));
            case WRONG_PIN -> withLeadIn(step(c, CallState.PIN, List.of(prompts.say("pin.enter")), Step.Input.pin()),
                    List.of(prompts.say("pin.wrong", Map.of("tries", tries(o.attemptsLeft())))));
            case PIN_LOCKED -> locked(c);
            case INSUFFICIENT_FUNDS -> goodbye(c, List.of(prompts.say("cashout.insufficient",
                    Map.of("balance", Money.spoken(wallets.balance(c.phone)))), prompts.say("main.goodbye")));
            case OVER_LIMIT -> goodbye(c, List.of(prompts.say("limit.daily",
                    Map.of("remaining", Money.spoken(wallets.remainingToday(c.phone)))), prompts.say("main.goodbye")));
        };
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

    private Step languageKey(Call c, String k) {
        Language lang = switch (k) {
            case "1" -> Language.EN;
            case "2" -> Language.DAG;
            case "3" -> Language.TWI;
            default -> null;
        };
        if (lang != null) {
            wallets.setLanguage(c.phone, lang);
            c.lang = lang.name().toLowerCase();
            return mainMenu(c, List.of(prompts.say("lang.set")));
        }
        return switch (k) {
            case "9" -> step(c, CallState.LANGUAGE, List.of(prompts.say("lang.menu")), Step.Input.menu());
            case "0" -> mainMenu(c, List.of());
            default -> invalid(c);
        };
    }

    // ── Building steps ─────────────────────────────────────────────────

    /** "Sorry, that key is not on the menu." then the same prompt again. */
    private Step invalid(Call c) {
        if (c.repeatable == null) return mainMenu(c, List.of(prompts.say("common.invalid")));
        return withLeadIn(c.repeatable, List.of(prompts.say("common.invalid")));
    }

    /** A step she can hear again with 9 or after a silence. */
    private Step step(Call c, CallState state, List<Step.Say> say, Step.Input input) {
        c.state = state;
        Step s = new Step(c.id, state.name(), c.lang, List.copyOf(say), input, false);
        c.repeatable = s;
        return s;
    }

    /** One-off feedback before a step; not repeated by 9 or a timeout. */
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
