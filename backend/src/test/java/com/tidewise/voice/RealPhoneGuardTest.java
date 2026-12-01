package com.tidewise.voice;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.tidewise.common.RealPhones;
import com.tidewise.sms.SmsGateway;
import com.tidewise.sms.SmsGatewayTestAccess;
import org.junit.jupiter.api.Test;
import org.springframework.util.MultiValueMap;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** REAL_PHONES: on a real line, only listed phones are ever called or texted; plus Twilio's signing and requests. */
class RealPhoneGuardTest {

    final RealPhones one = new RealPhones("0245100001=0209999001");

    @Test
    void mapsTheSampleWalletToTheRealPhoneAndBack() {
        assertThat(one.toReal("0245100001")).contains("+233209999001");
        assertThat(one.toReal("+233245100001")).contains("+233209999001");
        assertThat(one.toSample("+233209999001")).contains("+233245100001");
        assertThat(one.toReal("0245100003")).isEmpty();               // Rabi's sample number: never called
        assertThat(one.toSample("0245100001")).isEmpty();             // the sample number is not a real phone
        assertThat(one.toReal(null)).isEmpty();
        assertThat(one.size()).isEqualTo(1);
    }

    @Test
    void emptyMeansNobody() {
        RealPhones none = new RealPhones("");
        assertThat(none.toReal("0245100001")).isEmpty();
        assertThat(none.size()).isZero();
        assertThat(new RealPhones("0245100001=0209999001, 0245100002=0209999002").size()).isEqualTo(2);
    }

    @Test
    void aBadEntryStopsTheServerWithoutPrintingTheNumber() {
        assertThatThrownBy(() -> new RealPhones("0245100001=0209999"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageNotContaining("0209999");
    }

    @Test
    void theDialerOnlyRingsListedPhones() {
        List<String> rung = new ArrayList<>();
        VoiceDialer guarded = VoiceDialerConfig.guarded(rung::add, one);
        guarded.dial("+233245100001");
        guarded.dial("+233245100003");
        guarded.dial("+233245100002");
        assertThat(rung).containsExactly("+233209999001");
    }

    @Test
    void textsOnlyGoToListedPhonesAndTheRestStayInTheOutbox() {
        List<String> texted = new ArrayList<>();
        SmsGateway line = (to, body) -> { texted.add(to); return new SmsGateway.Result(true, false, "SM1", null); };
        SmsGateway guarded = SmsGatewayTestAccess.guarded(line, one);
        assertThat(guarded.send("+233245100001", "receipt").delivered()).isTrue();
        SmsGateway.Result other = guarded.send("+233245100003", "alert");
        assertThat(other.delivered()).isFalse();
        assertThat(other.simulated()).isTrue();
        assertThat(texted).containsExactly("+233209999001");
    }

    @Test
    void twilioSigningMatchesTwiliosOwnTestVector() {
        // From Twilio's Java SDK tests (RequestValidatorTest)
        Map<String, String[]> params = Map.of(
                "Digits", new String[]{"1234"}, "CallSid", new String[]{"CA1234567890ABCDE"}, "To", new String[]{"+18005551212"},
                "Caller", new String[]{"+14158675309"}, "From", new String[]{"+14158675309"});
        String url = "https://mycompany.com/myapp.php?foo=1&bar=2";
        assertThat(TwilioSignature.compute("12345", url, params)).isEqualTo("RSOYDt4T1cUTdK1PDd93/VVr8B8=");
        assertThat(TwilioSignature.valid("12345", url, params, "RSOYDt4T1cUTdK1PDd93/VVr8B8=")).isTrue();
        assertThat(TwilioSignature.valid("12345", "https://mycompany.com:443/myapp.php?foo=1&bar=2", params,
                "RSOYDt4T1cUTdK1PDd93/VVr8B8=")).isTrue();             // with or without the default port
        assertThat(TwilioSignature.valid("12346", url, params, "RSOYDt4T1cUTdK1PDd93/VVr8B8=")).isFalse();
        assertThat(TwilioSignature.valid("", url, params, "RSOYDt4T1cUTdK1PDd93/VVr8B8=")).isFalse();
        assertThat(TwilioSignature.valid("12345", url, params, null)).isFalse();
    }

    @Test
    void theDialerAsksTwilioToRingAndToReportTheEnd() {
        List<String> paths = new ArrayList<>();
        List<MultiValueMap<String, String>> forms = new ArrayList<>();
        TwilioVoiceDialer d = new TwilioVoiceDialer("ACtest", "+15005550006", "https://abc.trycloudflare.com/",
                (path, form) -> { paths.add(path); forms.add(form); });
        d.dialNow("+233209999001");
        assertThat(paths).containsExactly("/2010-04-01/Accounts/ACtest/Calls.json");
        MultiValueMap<String, String> f = forms.get(0);
        assertThat(f.getFirst("To")).isEqualTo("+233209999001");
        assertThat(f.getFirst("From")).isEqualTo("+15005550006");
        assertThat(f.getFirst("Url")).isEqualTo("https://abc.trycloudflare.com/api/voice/twilio");
        assertThat(f.getFirst("StatusCallback")).isEqualTo("https://abc.trycloudflare.com/api/voice/twilio/status");
    }

    @Test
    void aFailedTwilioCallIsLoggedNotThrown() {
        TwilioVoiceDialer d = new TwilioVoiceDialer("ACtest", "+15005550006", "https://abc.trycloudflare.com",
                (path, form) -> { throw new java.io.IOException("tunnel down"); });
        d.dialNow("+233209999001");                                   // no exception: the browser phone still rings
    }

    @Test
    void twilioSmsSucceedsAndFails() throws Exception {
        ObjectMapper json = new ObjectMapper();
        SmsGateway ok = SmsGatewayTestAccess.twilio("ACtest", "+15005550006",
                form -> json.readTree("{\"sid\":\"SM123\",\"status\":\"queued\"}"));
        SmsGateway.Result r = ok.send("+233209999001", "TideWise: receipt");
        assertThat(r.delivered()).isTrue();
        assertThat(r.providerMessageId()).isEqualTo("SM123");

        SmsGateway down = SmsGatewayTestAccess.twilio("ACtest", "+15005550006", form -> { throw new java.io.IOException("x"); });
        assertThat(down.send("+233209999001", "TideWise: receipt").delivered()).isFalse();
    }
}
