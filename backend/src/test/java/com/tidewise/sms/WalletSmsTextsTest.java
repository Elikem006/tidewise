package com.tidewise.sms;

import com.tidewise.common.Money;
import com.tidewise.common.TideWiseProperties;
import com.tidewise.domain.Language;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;

/** Wallet SMS texts, Twi as a flagged English placeholder, and how amounts are spoken. */
class WalletSmsTextsTest {

    final SmsTemplates t = new SmsTemplates(new TideWiseProperties(null, null, null,
            new TideWiseProperties.Ussd("*384*7788#"), null, null, null, null));
    final Instant at = Instant.parse("2026-12-02T09:50:00Z");

    @Test
    void walletTextsAreShortAndNeverHoldAPin() {
        String sent = t.walletSent(Language.EN, new BigDecimal("30"), "Rabi at Kalpohin, Tamale", at, new BigDecimal("250"), "TW7K3P9");
        assertThat(sent).isEqualTo("TideWise: You sent GHS30 to Rabi at Kalpohin, Tamale on 02/12 09:50. Balance GHS250. Ref TW7K3P9. Never share your PIN.");
        assertThat(t.walletReceived(Language.EN, new BigDecimal("12.5"), "Zuweira at Aboabo, Tamale", at, new BigDecimal("72.5"), "TW7K3P9"))
                .isEqualTo("TideWise: You received GHS12.50 from Zuweira at Aboabo, Tamale on 02/12 09:50. Balance GHS72.50. Ref TW7K3P9.");
        String cash = t.walletCashout(Language.EN, new BigDecimal("50"), "Kofi at Aboabo Market", at, new BigDecimal("230"), "TW7K3P9", "1x50");
        assertThat(cash).isEqualTo("TideWise: You withdrew GHS50 at Kofi at Aboabo Market, 02/12 09:50. Notes 1x50. Balance GHS230. Ref TW7K3P9. Never share your PIN.");
        // the longest breakdown up to 1000 cedis still fits one SMS
        String worst = t.walletCashout(Language.EN, new BigDecimal("999"), "Kofi at Aboabo Market", at, new BigDecimal("1"), "TW7K3P9",
                "4x200 1x100 1x50 2x20 1x5 2x2");
        assertThat(worst.length()).isLessThanOrEqualTo(160);
        String alert = t.walletAlertCashout(Language.EN, "Zuweira", new BigDecimal("200"), "Kofi at Aboabo Market", at);
        assertThat(alert).doesNotContain("Balance");
        for (String s : new String[]{sent, cash, alert}) assertThat(s.length()).isLessThanOrEqualTo(160);
    }

    @Test
    void twiHasEveryKeyAndIsAFlaggedEnglishPlaceholder() throws Exception {
        assertThat(SmsTexts.TWI.keySet()).containsExactlyInAnyOrderElementsOf(SmsTexts.EN.keySet());
        assertThat(t.walletSent(Language.TWI, BigDecimal.ONE, "Rabi", at, BigDecimal.ONE, "TW7K3P9"))
                .isEqualTo(t.walletSent(Language.EN, BigDecimal.ONE, "Rabi", at, BigDecimal.ONE, "TW7K3P9"));
        String src = java.nio.file.Files.readString(java.nio.file.Path.of("src/main/java/com/tidewise/sms/SmsTexts.java"));
        assertThat(src).contains("Twi (TWI) needs a native speaker's translation");
    }

    @Test
    void amountsAreSpokenInCedisAndPesewas() {
        assertThat(Money.spoken(new BigDecimal("50"))).isEqualTo("50 cedis");
        assertThat(Money.spoken(new BigDecimal("1"))).isEqualTo("1 cedi");
        assertThat(Money.spoken(new BigDecimal("12.50"))).isEqualTo("12 cedis 50 pesewas");
        assertThat(Money.spoken(new BigDecimal("1.01"))).isEqualTo("1 cedi 1 pesewa");
        assertThat(Money.spoken(new BigDecimal("0.50"))).isEqualTo("50 pesewas");
        assertThat(Money.spoken(BigDecimal.ZERO)).isEqualTo("0 cedis");
        assertThat(Money.spoken(new BigDecimal("230.00"))).isEqualTo("230 cedis");
    }
}
