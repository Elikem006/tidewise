package com.tidewise.common;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PhoneNumbersTest {

    @Test
    void acceptsTheWaysGhanaiansWriteNumbers() {
        assertThat(PhoneNumbers.normalize("0244123456")).isEqualTo("+233244123456");
        assertThat(PhoneNumbers.normalize("024 412 3456")).isEqualTo("+233244123456");
        assertThat(PhoneNumbers.normalize("+233 24 412 3456")).isEqualTo("+233244123456");
        assertThat(PhoneNumbers.normalize("233244123456")).isEqualTo("+233244123456");
        assertThat(PhoneNumbers.normalize("244123456")).isEqualTo("+233244123456");
    }

    @Test
    void rejectsNonsense() {
        assertThatThrownBy(() -> PhoneNumbers.normalize("12345")).isInstanceOf(ApiException.class);
    }

    @Test
    void formatsForPeopleAndForMoMo() {
        assertThat(PhoneNumbers.toLocal("+233244123456")).isEqualTo("0244123456");
        assertThat(PhoneNumbers.toMsisdn("+233244123456")).isEqualTo("233244123456");
        assertThat(PhoneNumbers.mask("+233244123456")).isEqualTo("024****456");
    }

    @Test
    void receiptCodesAreReadable() {
        String c = Codes.receipt();
        assertThat(c).startsWith("TW").hasSize(7).doesNotContain("0", "O", "1", "I", "L");
        assertThat(Codes.cleanReceipt("tw 7k3-p9")).isEqualTo("TW7K3P9");
        assertThat(Codes.cleanReceipt("7k3p9")).isEqualTo("TW7K3P9");
    }
}
