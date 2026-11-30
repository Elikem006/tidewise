package com.tidewise.sms;

import com.tidewise.domain.Language;

import java.util.Map;

/**
 * Every SMS text, keyed by language. Placeholders are {name}-style and are filled in by {@link SmsTemplates}.
 * Keep each text short (ideally one 160-character segment) and in plain words: it is read on a basic phone.
 *
 * To add a language: add it to {@link Language} and give it a full map here. A missing key falls back to English.
 */
final class SmsTexts {

    private SmsTexts() {}

    static final Map<String, String> EN = Map.ofEntries(
            Map.entry("receipt", "TideWise: {name}, {amount}{momo} received {when}. Cycle total {total} ({days} days). Ref {ref}. Collector {collector}. Check: {ussd}{neverHolds}"),
            Map.entry("receipt.momo", " (MoMo)"),
            Map.entry("never_holds", "TideWise never holds your money. Payments go straight to your collector's MoMo."),
            Map.entry("welcome", "Welcome to TideWise, {name}! Your susu with {collector} is now recorded. Daily: {daily}. You get an SMS for every payment. Dial {ussd} to check your savings."),
            Map.entry("payout", "TideWise: {name}, your susu payout of {net}{how} on {date}. Saved {gross}, fee {fee}. A new cycle has started."),
            Map.entry("payout.momo", " was sent to your MoMo"),
            Map.entry("payout.cash", " was paid in cash"),
            Map.entry("momo_failed", "TideWise: {name}, your MoMo payment of {amount} did not go through. Nothing was taken. Your collector can try again or take cash."),
            Map.entry("share_code", "TideWise: Your share code is {code}. Give it only to the bank you choose. It expires {expires}. To stop sharing dial {ussd}, option 4."),
            Map.entry("share_viewed", "TideWise: {lender} viewed your savings record on {when}. Not expected? Dial {ussd}, option 4 to stop sharing."),
            Map.entry("sharing_stopped.one", "TideWise: Sharing stopped. {count} share code is no longer valid. No lender can see your record now."),
            Map.entry("sharing_stopped.many", "TideWise: Sharing stopped. {count} share codes are no longer valid. No lender can see your record now."),
            Map.entry("nudge", "TideWise: {name}, we have not seen your susu payment today. Pay your collector {collector} to keep your savings and score growing. Check: {ussd}"),
            Map.entry("pin_set","TideWise: Your PIN is set. Never tell anyone your PIN, not even your collector."),
            Map.entry("dispute_opened", "TideWise: {name} reported a problem with receipt {ref} ({amount}, {date}): {reason}. Ref {id}. Open the app to resolve it."),
            // TideWise Voice wallet (prototype). Never put a PIN in any of these.
            Map.entry("wallet_sent", "TideWise: You sent {amount} to {to} on {when}. Balance {balance}. Ref {ref}. Never share your PIN."),
            Map.entry("wallet_received", "TideWise: You received {amount} from {from} on {when}. Balance {balance}. Ref {ref}."),
            Map.entry("wallet_cashout", "TideWise: You withdrew {amount} at {agent}, {when}. Notes {notes}. Balance {balance}. Ref {ref}. Never share your PIN."),
            Map.entry("wallet_held", "TideWise: {amount} to {to} will be sent at {when}. To cancel, call TideWise and press 4. Ref {ref}."),
            Map.entry("wallet_held_cancelled", "TideWise: Cancelled. {amount} to {to} was not sent and is back in your wallet. Balance {balance}. Ref {ref}."),
            Map.entry("wallet_alert.send", "TideWise alert: {name} sent {amount} to {to} on {when}. Not expected? Call {name}. TideWise never shares her PIN."),
            Map.entry("wallet_alert.cashout", "TideWise alert: {name} withdrew {amount} cash at {agent} on {when}. Not expected? Call {name}. TideWise never shares her PIN.")
    );

    // TODO(translation): Dagbani (DAG) needs a native speaker's translation. These are the English texts on purpose:
    // do NOT machine-translate. Replace each value with a reviewed Dagbani text, keeping the {placeholders}.
    static final Map<String, String> DAG = Map.copyOf(EN);

    // TODO(translation): Twi (TWI) needs a native speaker's translation too, same rule as Dagbani:
    // do NOT machine-translate. These are the English texts until a reviewed Twi text replaces each value.
    static final Map<String, String> TWI = Map.copyOf(EN);

    static final Map<Language, Map<String, String>> BY_LANGUAGE = Map.of(
            Language.EN, EN,
            Language.DAG, DAG,
            Language.TWI, TWI
    );

    /** The text for this key in her language, falling back to English. */
    static String get(Language lang, String key) {
        Map<String, String> m = BY_LANGUAGE.getOrDefault(lang == null ? Language.EN : lang, EN);
        String s = m.get(key);
        if (s == null) s = EN.get(key);
        if (s == null) throw new IllegalArgumentException("No SMS text for key " + key);
        return s;
    }
}
