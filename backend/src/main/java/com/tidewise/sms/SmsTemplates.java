package com.tidewise.sms;

import com.tidewise.common.Money;
import com.tidewise.common.TideWiseProperties;
import com.tidewise.domain.Language;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Map;

/**
 * Builds every SMS TideWise sends, in the trader's language. The texts themselves live in {@link SmsTexts},
 * keyed by language; this class only fills in the {placeholders}. Messages to collectors are in English.
 */
@Component
public class SmsTemplates {

    private static final ZoneId ZONE = ZoneId.of("Africa/Accra");
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("dd/MM");
    private static final DateTimeFormatter DAY_TIME = DateTimeFormatter.ofPattern("dd/MM HH:mm").withZone(ZONE);

    /** Shown on the lender page, the demo console and the trader's first-ever receipt. */
    public static final String NEVER_HOLDS = SmsTexts.EN.get("never_holds");

    private final String ussd;

    public SmsTemplates(TideWiseProperties props) {
        this.ussd = props.ussd() == null || props.ussd().code() == null ? "*384*7788#" : props.ussd().code();
    }

    public String ussdCode() {
        return ussd;
    }

    /** firstEver: her very first receipt also explains that TideWise never holds the money. */
    public String receipt(Language lang, String firstName, BigDecimal amount, boolean momo, Instant at, BigDecimal cycleTotal,
                          long cycleDays, String receiptCode, String collectorFirstName, boolean firstEver) {
        return render(lang, "receipt", Map.of(
                "name", firstName,
                "amount", Money.ghsShort(amount),
                "momo", momo ? SmsTexts.get(lang, "receipt.momo") : "",
                "when", DAY_TIME.format(at),
                "total", Money.ghsShort(cycleTotal),
                "days", String.valueOf(cycleDays),
                "ref", receiptCode,
                "collector", collectorFirstName,
                "ussd", ussd,
                "neverHolds", firstEver ? " " + SmsTexts.get(lang, "never_holds") : ""));
    }

    public String welcome(Language lang, String firstName, String collectorName, BigDecimal daily) {
        return render(lang, "welcome", Map.of("name", firstName, "collector", collectorName,
                "daily", Money.ghsShort(daily), "ussd", ussd));
    }

    public String payout(Language lang, String firstName, BigDecimal net, BigDecimal gross, BigDecimal fee, boolean momo, LocalDate on) {
        return render(lang, "payout", Map.of("name", firstName, "net", Money.ghsShort(net),
                "how", SmsTexts.get(lang, momo ? "payout.momo" : "payout.cash"), "date", DAY.format(on),
                "gross", Money.ghsShort(gross), "fee", Money.ghsShort(fee)));
    }

    public String momoFailed(Language lang, String firstName, BigDecimal amount) {
        return render(lang, "momo_failed", Map.of("name", firstName, "amount", Money.ghsShort(amount)));
    }

    public String shareCode(Language lang, String code, LocalDate expires) {
        return render(lang, "share_code", Map.of("code", code, "expires", DAY.format(expires), "ussd", ussd));
    }

    public String shareViewed(Language lang, String lenderName, Instant at) {
        return render(lang, "share_viewed", Map.of("lender", trim(lenderName, 40), "when", DAY_TIME.format(at), "ussd", ussd));
    }

    public String sharingStopped(Language lang, int count) {
        return render(lang, count == 1 ? "sharing_stopped.one" : "sharing_stopped.many", Map.of("count", String.valueOf(count)));
    }

    /** Evening reminder for a regular saver who hasn't paid today (only when NUDGE_ENABLED=true). */
    public String nudge(Language lang, String firstName, String collectorFirstName) {
        return render(lang, "nudge", Map.of("name", firstName, "collector", collectorFirstName, "ussd", ussd));
    }

    public String pinSet(Language lang) {
        return render(lang, "pin_set", Map.of());
    }

    /** To the collector (always English), when one of her traders reports a problem with a payment. */
    public String disputeOpened(String traderFirstName, String receiptCode, BigDecimal amount, LocalDate paidOn,
                                String reasonLabel, Long disputeId) {
        return render(Language.EN, "dispute_opened", Map.of("name", traderFirstName, "ref", receiptCode,
                "amount", Money.ghsShort(amount), "date", DAY.format(paidOn), "reason", reasonLabel,
                "id", String.valueOf(disputeId)));
    }

    // ── TideWise Voice wallet (prototype) ───────────────────────────────

    public String walletSent(Language lang, BigDecimal amount, String to, Instant at, BigDecimal balance, String ref) {
        return render(lang, "wallet_sent", Map.of("amount", Money.ghsShort(amount), "to", trim(to, 40),
                "when", DAY_TIME.format(at), "balance", Money.ghsShort(balance), "ref", ref));
    }

    public String walletReceived(Language lang, BigDecimal amount, String from, Instant at, BigDecimal balance, String ref) {
        return render(lang, "wallet_received", Map.of("amount", Money.ghsShort(amount), "from", trim(from, 40),
                "when", DAY_TIME.format(at), "balance", Money.ghsShort(balance), "ref", ref));
    }

    /** {@code notes} is the short breakdown, e.g. "1x50 1x20", so she can check the cash she was given. */
    public String walletCashout(Language lang, BigDecimal amount, String agent, Instant at, BigDecimal balance, String ref,
                                String notes) {
        return render(lang, "wallet_cashout", Map.of("amount", Money.ghsShort(amount), "agent", trim(agent, 40),
                "when", DAY_TIME.format(at), "notes", notes, "balance", Money.ghsShort(balance), "ref", ref));
    }

    /** A large send is waiting for its cooling-off time; says when it goes and how to cancel. */
    public String walletHeld(Language lang, BigDecimal amount, String to, Instant releaseAt, String ref) {
        return render(lang, "wallet_held", Map.of("amount", Money.ghsShort(amount), "to", trim(to, 40),
                "when", DAY_TIME.format(releaseAt), "ref", ref));
    }

    public String walletHeldCancelled(Language lang, BigDecimal amount, String to, BigDecimal balance, String ref) {
        return render(lang, "wallet_held_cancelled", Map.of("amount", Money.ghsShort(amount), "to", trim(to, 40),
                "balance", Money.ghsShort(balance), "ref", ref));
    }

    /** To her trusted contact for a large send. Says what happened, never her balance or PIN. */
    public String walletAlertSend(Language lang, String firstName, BigDecimal amount, String to, Instant at) {
        return render(lang, "wallet_alert.send", Map.of("name", firstName, "amount", Money.ghsShort(amount),
                "to", trim(to, 40), "when", DAY_TIME.format(at)));
    }

    /** To her trusted contact for a large cash-out. Says what happened, never her balance or PIN. */
    public String walletAlertCashout(Language lang, String firstName, BigDecimal amount, String agent, Instant at) {
        return render(lang, "wallet_alert.cashout", Map.of("name", firstName, "amount", Money.ghsShort(amount),
                "agent", trim(agent, 40), "when", DAY_TIME.format(at)));
    }

    /** Fills {key} placeholders. Values are inserted as-is (no recursive replacement). */
    static String render(Language lang, String key, Map<String, String> values) {
        String text = SmsTexts.get(lang, key);
        StringBuilder out = new StringBuilder(text.length() + 64);
        int i = 0;
        while (i < text.length()) {
            int open = text.indexOf('{', i);
            if (open < 0) { out.append(text, i, text.length()); break; }
            int close = text.indexOf('}', open);
            if (close < 0) { out.append(text, i, text.length()); break; }
            out.append(text, i, open);
            String name = text.substring(open + 1, close);
            String v = values.get(name);
            if (v == null) throw new IllegalArgumentException("Missing value {" + name + "} for SMS " + key);
            out.append(v);
            i = close + 1;
        }
        return out.toString();
    }

    private static String trim(String s, int max) {
        return s.length() <= max ? s : s.substring(0, max - 1) + "…";
    }
}
