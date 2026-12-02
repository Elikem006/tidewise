package com.tidewise.sms;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.tidewise.common.AndroidSmsProperties;
import com.tidewise.common.RealPhones;
import com.tidewise.common.TideWiseProperties;
import com.tidewise.common.TwilioProperties;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** SMS_MODE=android: receipts texted from a spare phone's SIM (SMS Gateway for Android, Local Server mode). */
class AndroidSmsGatewayTest {

    final ObjectMapper json = new ObjectMapper();
    final RealPhones one = new RealPhones("0245100001=0209999001");

    static TideWiseProperties sms(String mode) {
        return new TideWiseProperties(null, new TideWiseProperties.Sms(mode, "sandbox", "", "", true),
                null, null, null, null, null, null);
    }

    @Test
    @SuppressWarnings("unchecked")
    void sendsTheAppsJsonToOneNumber() throws Exception {
        List<Map<String, Object>> sent = new ArrayList<>();
        AndroidSmsGateway g = new AndroidSmsGateway(body -> {
            sent.add(body);
            return json.readTree("{\"id\":\"abc123\",\"state\":\"Pending\"}");
        });
        SmsGateway.Result r = g.send("+233209999001", "TideWise: You withdrew GHS50");
        assertThat(r.delivered()).isTrue();
        assertThat(r.simulated()).isFalse();
        assertThat(r.providerMessageId()).isEqualTo("abc123");
        assertThat((Map<String, Object>) sent.get(0).get("textMessage")).containsEntry("text", "TideWise: You withdrew GHS50");
        assertThat((List<String>) sent.get(0).get("phoneNumbers")).containsExactly("+233209999001");
    }

    @Test
    void anEmptyReplyStillCountsAsSent() {
        assertThat(new AndroidSmsGateway(body -> null).send("+233209999001", "x").delivered()).isTrue();
    }

    @Test
    void aFailedStateOrADownPhoneIsAFailureNotACrash() throws Exception {
        assertThat(new AndroidSmsGateway(body -> json.readTree("{\"id\":\"1\",\"state\":\"Failed\"}"))
                .send("+233209999001", "x").delivered()).isFalse();
        SmsGateway.Result down = new AndroidSmsGateway(body -> { throw new java.net.ConnectException("refused"); })
                .send("+233209999001", "x");
        assertThat(down.delivered()).isFalse();
        assertThat(down.error()).isEqualTo("ConnectException");
    }

    @Test
    void androidModeTextsOnlyTheListedPhone() {
        AndroidSmsProperties android = new AndroidSmsProperties("http://127.0.0.1:9/message", "sms", "secret");
        SmsGateway g = new SmsConfig().smsGateway(sms("android"), new TwilioProperties("", "", ""), android, one);
        assertThat(g).isNotInstanceOf(LogOnlySmsGateway.class);
        SmsGateway.Result rabi = g.send("+233245100003", "alert");          // not listed: stays in the outbox
        assertThat(rabi.simulated()).isTrue();
        SmsGateway.Result zuweira = g.send("+233245100001", "receipt");     // listed: tried, but nobody is on port 9
        assertThat(zuweira.simulated()).isFalse();
        assertThat(zuweira.delivered()).isFalse();
    }

    @Test
    void androidModeWithoutItsSettingsFallsBackToTheOutbox() {
        SmsGateway g = new SmsConfig().smsGateway(sms("android"), new TwilioProperties("", "", ""),
                new AndroidSmsProperties("", "", ""), one);
        assertThat(g).isInstanceOf(LogOnlySmsGateway.class);
    }

    @Test
    void thePasswordIsNeverPrinted() {
        assertThat(new AndroidSmsProperties("http://x/message", "sms", "hunter22").toString()).doesNotContain("hunter22");
        assertThat(new TwilioProperties("ACabcdef123", "tok123456", "+1555").toString()).doesNotContain("tok123456");
    }
}
