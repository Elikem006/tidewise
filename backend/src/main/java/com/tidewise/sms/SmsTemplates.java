package com.tidewise.sms;

import com.tidewise.common.Money;
import com.tidewise.common.TideWiseProperties;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;

/**
 * Every SMS TideWise sends. Kept short (ideally one 160-character segment) and in plain words,
 * because it is read on a basic phone by someone who may have limited English.
 */
@Component
public class SmsTemplates {

    private static final ZoneId ZONE = ZoneId.of("Africa/Accra");
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("dd/MM");
    private static final DateTimeFormatter DAY_TIME = DateTimeFormatter.ofPattern("dd/MM HH:mm").withZone(ZONE);

    private final String ussd;

    public SmsTemplates(TideWiseProperties props) {
        this.ussd = props.ussd() == null || props.ussd().code() == null ? "*384*7788#" : props.ussd().code();
    }

    public String ussdCode() {
        return ussd;
    }

    /** Shown on the lender page, the demo console and the trader's first-ever receipt. */
    public static final String NEVER_HOLDS = "TideWise never holds your money. Payments go straight to your collector's MoMo.";

    /** firstEver: her very first receipt also explains that TideWise never holds the money. */
    public String receipt(String firstName, BigDecimal amount, boolean momo, Instant at, BigDecimal cycleTotal,
                          long cycleDays, String receiptCode, String collectorFirstName, boolean firstEver) {
        return "TideWise: " + firstName + ", " + Money.ghsShort(amount) + (momo ? " (MoMo)" : "")
                + " received " + DAY_TIME.format(at) + ". Cycle total " + Money.ghsShort(cycleTotal)
                + " (" + cycleDays + " days). Ref " + receiptCode + ". Collector " + collectorFirstName
                + ". Check: " + ussd + (firstEver ? " " + NEVER_HOLDS : "");
    }

    public String welcome(String firstName, String collectorName, BigDecimal daily) {
        return "Welcome to TideWise, " + firstName + "! Your susu with " + collectorName
                + " is now recorded. Daily: " + Money.ghsShort(daily)
                + ". You get an SMS for every payment. Dial " + ussd + " to check your savings.";
    }

    public String payout(String firstName, BigDecimal net, BigDecimal gross, BigDecimal fee, boolean momo, LocalDate on) {
        return "TideWise: " + firstName + ", your susu payout of " + Money.ghsShort(net)
                + (momo ? " was sent to your MoMo" : " was paid in cash") + " on " + DAY.format(on)
                + ". Saved " + Money.ghsShort(gross) + ", fee " + Money.ghsShort(fee) + ". A new cycle has started.";
    }

    public String momoFailed(String firstName, BigDecimal amount) {
        return "TideWise: " + firstName + ", your MoMo payment of " + Money.ghsShort(amount)
                + " did not go through. Nothing was taken. Your collector can try again or take cash.";
    }

    public String shareCode(String code, LocalDate expires) {
        return "TideWise: Your share code is " + code + ". Give it only to the bank you choose. It expires "
                + DAY.format(expires) + ". To stop sharing dial " + ussd + ", option 4.";
    }

    public String shareViewed(String lenderName, Instant at) {
        return "TideWise: " + trim(lenderName, 40) + " viewed your savings record on " + DAY_TIME.format(at)
                + ". Not expected? Dial " + ussd + ", option 4 to stop sharing.";
    }

    public String sharingStopped(int count) {
        return "TideWise: Sharing stopped. " + count + " share code" + (count == 1 ? " is" : "s are")
                + " no longer valid. No lender can see your record now.";
    }

    /** To the collector, when one of her traders reports a problem with a payment. */
    public String disputeOpened(String traderFirstName, String receiptCode, BigDecimal amount, LocalDate paidOn,
                                String reasonLabel, Long disputeId) {
        return "TideWise: " + traderFirstName + " reported a problem with receipt " + receiptCode + " ("
                + Money.ghsShort(amount) + ", " + DAY.format(paidOn) + "): " + reasonLabel + ". Ref " + disputeId
                + ". Open the app to resolve it.";
    }

    public String pinSet() {
        return "TideWise: Your PIN is set. Never tell anyone your PIN, not even your collector.";
    }

    private static String trim(String s, int max) {
        return s.length() <= max ? s : s.substring(0, max - 1) + "…";
    }
}
