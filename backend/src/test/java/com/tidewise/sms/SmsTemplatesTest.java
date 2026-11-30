package com.tidewise.sms;

import com.tidewise.common.TideWiseProperties;
import com.tidewise.domain.Language;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** SMS texts moved into a per-language map: English output must be exactly what it was before. */
class SmsTemplatesTest {

    final SmsTemplates t = new SmsTemplates(new TideWiseProperties(null, null, null,
            new TideWiseProperties.Ussd("*384*7788#"), null, null, null, null));
    final Instant at = Instant.parse("2026-11-29T10:05:00Z");
    final LocalDate day = LocalDate.of(2026, 12, 2);

    @Test
    void englishTextsAreUnchanged() {
        assertThat(t.receipt(Language.EN, "Fatima", new BigDecimal("20.00"), true, at, new BigDecimal("500.00"), 25, "TW7K3P9", "Amina", false))
                .isEqualTo("TideWise: Fatima, GHS20 (MoMo) received 29/11 10:05. Cycle total GHS500 (25 days). Ref TW7K3P9. Collector Amina. Check: *384*7788#");
        assertThat(t.receipt(Language.EN, "Fatima", new BigDecimal("20.00"), false, at, new BigDecimal("20.00"), 1, "TW7K3P9", "Amina", true))
                .endsWith("Check: *384*7788# TideWise never holds your money. Payments go straight to your collector's MoMo.");
        assertThat(t.welcome(Language.EN, "Fatima", "Amina", new BigDecimal("20.00")))
                .isEqualTo("Welcome to TideWise, Fatima! Your susu with Amina is now recorded. Daily: GHS20. You get an SMS for every payment. Dial *384*7788# to check your savings.");
        assertThat(t.payout(Language.EN, "Hawa", new BigDecimal("660"), new BigDecimal("690"), new BigDecimal("30"), true, day))
                .isEqualTo("TideWise: Hawa, your susu payout of GHS660 was sent to your MoMo on 02/12. Saved GHS690, fee GHS30. A new cycle has started.");
        assertThat(t.payout(Language.EN, "Hawa", new BigDecimal("660"), new BigDecimal("690"), new BigDecimal("30"), false, day))
                .contains(" was paid in cash on 02/12.");
        assertThat(t.momoFailed(Language.EN, "Rukaya", new BigDecimal("10")))
                .isEqualTo("TideWise: Rukaya, your MoMo payment of GHS10 did not go through. Nothing was taken. Your collector can try again or take cash.");
        assertThat(t.shareCode(Language.EN, "482913", day))
                .isEqualTo("TideWise: Your share code is 482913. Give it only to the bank you choose. It expires 02/12. To stop sharing dial *384*7788#, option 4.");
        assertThat(t.shareViewed(Language.EN, "Bonzali Rural Bank", at))
                .isEqualTo("TideWise: Bonzali Rural Bank viewed your savings record on 29/11 10:05. Not expected? Dial *384*7788#, option 4 to stop sharing.");
        assertThat(t.sharingStopped(Language.EN, 1)).isEqualTo("TideWise: Sharing stopped. 1 share code is no longer valid. No lender can see your record now.");
        assertThat(t.sharingStopped(Language.EN, 2)).isEqualTo("TideWise: Sharing stopped. 2 share codes are no longer valid. No lender can see your record now.");
        assertThat(t.pinSet(Language.EN)).isEqualTo("TideWise: Your PIN is set. Never tell anyone your PIN, not even your collector.");
    }

    @Test
    void dagbaniHasEveryKeyAndIsAnUntranslatedPlaceholderForNow() throws Exception {
        assertThat(SmsTexts.DAG.keySet()).containsExactlyInAnyOrderElementsOf(SmsTexts.EN.keySet());
        assertThat(t.welcome(Language.DAG, "Fatima", "Amina", new BigDecimal("20")))
                .isEqualTo(t.welcome(Language.EN, "Fatima", "Amina", new BigDecimal("20")));
        // The placeholder must stay flagged for a native speaker, never machine-translated
        String src = Files.readString(Path.of("src/main/java/com/tidewise/sms/SmsTexts.java"));
        assertThat(src).contains("TODO(translation)").contains("native speaker").contains("do NOT machine-translate");
        // No language means English
        assertThat(t.pinSet(null)).isEqualTo(t.pinSet(Language.EN));
    }

    @Test
    void aMissingPlaceholderValueFailsLoudly() {
        assertThatThrownBy(() -> SmsTemplates.render(Language.EN, "momo_failed", java.util.Map.of("name", "Fatima")))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("{amount}");
    }
}
