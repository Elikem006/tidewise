package com.tidewise.voice;

import com.tidewise.agent.CashoutRepository;
import com.tidewise.agent.CashoutRequest;
import com.tidewise.common.RateLimiter;
import com.tidewise.wallet.*;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static com.tidewise.wallet.WalletDemoSeeder.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * The Twilio voice webhook, driven by simulated, signed Twilio requests (no Twilio account needed).
 * The "real" phone here is a made-up number standing for Zuweira's sample wallet.
 */
@SpringBootTest(properties = {
        "tidewise.voice.mode=twilio",
        "tidewise.twilio.account-sid=ACtest",
        "tidewise.twilio.auth-token=test-token",
        "tidewise.twilio.number=+15005550006",
        "tidewise.real-phones=0245100001=0209999001"})
@AutoConfigureMockMvc
@ActiveProfiles("test")
class TwilioVoiceTest {

    static final String REAL = "+233209999001";
    static final Pattern ACTION = Pattern.compile("action=\"http://localhost(/api/voice/twilio/c_[a-z0-9]+/input\\?stepId=\\d+)\"");
    static final Pattern TIMEOUT = Pattern.compile("<Redirect method=\"POST\">http://localhost(/api/voice/twilio/c_[a-z0-9]+/timeout\\?stepId=\\d+)</Redirect>");

    @Autowired MockMvc mvc;
    @Autowired WalletDemoSeeder seeder;
    @Autowired WalletRepository wallets;
    @Autowired WalletTxRepository txs;
    @Autowired PendingTransferRepository transfers;
    @Autowired CashoutRepository cashouts;
    @Autowired AgentRepository agents;
    @Autowired PinGuard pins;
    @Autowired RateLimiter limiter;
    @Autowired WalletService walletService;
    @Autowired CallStore callStore;
    @Autowired VoiceFlowService flow;

    @BeforeEach
    void freshSampleData() {
        cashouts.deleteAll();
        transfers.deleteAll();
        txs.deleteAll();
        wallets.deleteAll();
        agents.deleteAll();
        for (String p : List.of("+233245100001", "+233245100002", "+233245100003")) {
            pins.unlock(p);
            limiter.reset("cashout-create:" + p);
            limiter.reset("flash:" + p);
        }
        callStore.clearAll();
        seeder.seed();
        TwilioVoiceController.CALLBACK_DELAY_MS = 0;
    }

    @AfterEach
    void delayBack() {
        TwilioVoiceController.CALLBACK_DELAY_MS = 3_000;
    }

    /** What Twilio would post (signed with our auth token, like Twilio does), and the TwiML we answer. */
    org.springframework.test.web.servlet.ResultActions twilio(String pathAndQuery, String signature, String... form) throws Exception {
        MockHttpServletRequestBuilder rb = post(pathAndQuery).contentType(MediaType.APPLICATION_FORM_URLENCODED);
        Map<String, String[]> params = new LinkedHashMap<>();
        for (int i = 0; i < form.length; i += 2) {
            rb = rb.param(form[i], form[i + 1]);
            params.put(form[i], new String[]{form[i + 1]});
        }
        String sig = signature != null ? signature : TwilioSignature.compute("test-token", "http://localhost" + pathAndQuery, params);
        return mvc.perform(rb.header("X-Twilio-Signature", sig));
    }

    String tw(String pathAndQuery, String... form) throws Exception {
        return twilio(pathAndQuery, null, form).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
    }

    /** We rang her real phone and she picked up: Twilio asks us what to say. */
    String answered(String callSid) throws Exception {
        return tw("/api/voice/twilio", "CallSid", callSid, "Direction", "outbound-api", "From", "+15005550006", "To", REAL);
    }

    String press(String xml, String digits) throws Exception {
        Matcher m = ACTION.matcher(xml);
        assertThat(m.find()).as("expected a Gather in " + xml).isTrue();
        return tw(m.group(1), "CallSid", "CAx", "Digits", digits);
    }

    String silence(String xml) throws Exception {
        Matcher m = TIMEOUT.matcher(xml);
        assertThat(m.find()).as("expected a Redirect in " + xml).isTrue();
        return tw(m.group(1), "CallSid", "CAx");
    }

    static String spoken(String xml) {
        StringBuilder sb = new StringBuilder();
        Matcher m = Pattern.compile("<Say>(.*?)</Say>").matcher(xml);
        while (m.find()) sb.append(m.group(1)).append(' ');
        return sb.toString().trim();
    }

    long askCashOut(int amount) throws Exception {
        long kofi = agents.findAllByOrderByIdAsc().get(0).getId();
        String body = mvc.perform(post("/api/agent/cashouts").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"agentId\":" + kofi + ",\"customerPhone\":\"" + HERO_PHONE + "\",\"amount\":" + amount + "}"))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        return new com.fasterxml.jackson.databind.ObjectMapper().readTree(body).get("id").asLong();
    }

    @Test
    void theStageCashOutOnTheRealPhone() throws Exception {
        long id = askCashOut(50);
        String xml = answered("CA1");
        assertThat(xml).startsWith("<?xml version=\"1.0\" encoding=\"UTF-8\"?><Response><Gather input=\"dtmf\" numDigits=\"1\" timeout=\"15\" finishOnKey=\"\" action=\"http://localhost/api/voice/twilio/c_");
        assertThat(spoken(xml)).isEqualTo("Kofi at Aboabo Market wants to give you 50 cedis cash. You will get one 50-cedi note. "
                + "Press 1 to approve, or 2 to refuse.");

        xml = press(xml, "1");
        assertThat(xml).contains("<Gather input=\"dtmf\" numDigits=\"4\" timeout=\"20\" finishOnKey=\"#\"");
        xml = press(xml, "1234");
        assertThat(spoken(xml)).startsWith("Approved, 50 cedis withdrawn. Your balance is 230 cedis. Count them: one 50-cedi note.");
        assertThat(xml).doesNotContain("<Gather").endsWith("<Hangup/></Response>");
        assertThat(xml).contains("<Play>http://localhost/voice/en/main.goodbye.mp3</Play>");   // a recording, when there is one
        assertThat(xml).doesNotContain("1234");
        assertThat(cashouts.findById(id).orElseThrow().getStatus()).isEqualTo(CashoutRequest.Status.APPROVED);
    }

    @Test
    void sheHangsUpMidCashOutAndTheRequestIsRefused() throws Exception {
        long id = askCashOut(50);
        answered("CA2");
        tw("/api/voice/twilio/status", "CallSid", "CA2", "CallStatus", "completed");
        assertThat(cashouts.findById(id).orElseThrow().getStatus()).isEqualTo(CashoutRequest.Status.REFUSED);
        assertThat(walletService.balance(HERO_PHONE)).isEqualByComparingTo("280");
    }

    @Test
    void anUnansweredRingStaysAnswerableOnTheBrowserPhone() throws Exception {
        askCashOut(50);
        tw("/api/voice/twilio/status", "CallSid", "CA3", "CallStatus", "no-answer");
        assertThat(flow.incoming(HERO_PHONE).ringing()).isTrue();     // the fallback still works
    }

    @Test
    void menusCollectHashAndStarAsKeys() throws Exception {
        String bal = press(press(answered("CA4"), "1"), "1234");      // no ring: a normal call, then the balance
        assertThat(spoken(bal)).startsWith("Your balance is 280 cedis.");
        assertThat(bal).contains("numDigits=\"1\" timeout=\"15\" finishOnKey=\"\"");
        String quiet = press(bal, "#");                               // the "then press hash" after the PIN: ignored
        assertThat(spoken(quiet)).isEmpty();
        String menu = press(quiet, "#");                              // # alone: back to the menu
        assertThat(spoken(menu)).startsWith("Press 1 for your balance");
        assertThat(spoken(press(menu, "*"))).startsWith("Press 1 for your balance");     // * repeats
    }

    @Test
    void silenceRepeatsThePrompt() throws Exception {
        String menu = answered("CA5");
        assertThat(spoken(silence(menu))).startsWith("Press 1 for your balance");
    }

    @Test
    void aNumberOrAmountFinishesOnHash() throws Exception {
        String send = press(answered("CA6"), "2");
        assertThat(send).contains("<Gather input=\"dtmf\" numDigits=\"11\" timeout=\"20\" finishOnKey=\"#\"");
        String amount = press(send, "0245100003");                    // Twilio sends the digits without the #
        assertThat(amount).contains("numDigits=\"6\"").contains("finishOnKey=\"#\"");
        assertThat(spoken(press(amount, "30"))).isEqualTo("You are sending 30 cedis to Rabi Abdulai. Press 1 to confirm, or 2 to cancel.");
    }

    @Test
    void sheCallsTheNumberAndIsRungBackForFree() throws Exception {
        String xml = tw("/api/voice/twilio", "CallSid", "CA7", "Direction", "inbound", "From", REAL, "To", "+15005550006");
        assertThat(xml).isEqualTo("<?xml version=\"1.0\" encoding=\"UTF-8\"?><Response><Reject reason=\"busy\"/></Response>");
        for (int i = 0; i < 50 && !flow.incoming(HERO_PHONE).ringing(); i++) Thread.sleep(20);
        assertThat(flow.incoming(HERO_PHONE).ringing()).isTrue();
        assertThat(flow.incoming(HERO_PHONE).reason()).isEqualTo("CALLBACK");
    }

    @Test
    void aStrangerWhoCallsIsRejectedAndNeverCalledBack() throws Exception {
        String xml = tw("/api/voice/twilio", "CallSid", "CA8", "Direction", "inbound", "From", "+233200000001", "To", "+15005550006");
        assertThat(xml).contains("<Reject");
        Thread.sleep(200);
        for (String p : List.of(HERO_PHONE, PARTIAL_PHONE, HELPER_PHONE)) assertThat(flow.incoming(p).ringing()).isFalse();
    }

    @Test
    void aCallToAnUnlistedNumberGetsNothing() throws Exception {
        String xml = tw("/api/voice/twilio", "CallSid", "CA9", "Direction", "outbound-api", "From", "+15005550006", "To", "+233245100001");
        assertThat(xml).endsWith("<Response><Hangup/></Response>");   // the sample number itself is not a listed real phone
    }

    @Test
    void aMissingOrWrongSignatureIsRefused() throws Exception {
        twilio("/api/voice/twilio", "wrong", "CallSid", "CA10", "Direction", "inbound", "From", REAL).andExpect(status().isForbidden());
        mvc.perform(post("/api/voice/twilio").contentType(MediaType.APPLICATION_FORM_URLENCODED)
                .param("CallSid", "CA11").param("Direction", "inbound").param("From", REAL)).andExpect(status().isForbidden());
        // signed for different form values: someone replaying a signature with other keys pressed
        String xml = answered("CA12");
        Matcher m = ACTION.matcher(xml);
        assertThat(m.find()).isTrue();
        Map<String, String[]> other = Map.of("CallSid", new String[]{"CA12"}, "Digits", new String[]{"2"});
        String sigFor2 = TwilioSignature.compute("test-token", "http://localhost" + m.group(1), other);
        twilio(m.group(1), sigFor2, "CallSid", "CA12", "Digits", "1").andExpect(status().isForbidden());
        Thread.sleep(100);
        assertThat(flow.incoming(HERO_PHONE).ringing()).isFalse();   // the refused inbound never rang her back
    }

    @Test
    void anOldKeyPressGetsTheCurrentPromptAgain() throws Exception {
        String menu = answered("CA13");
        Matcher m = ACTION.matcher(menu);
        assertThat(m.find()).isTrue();
        String pinPrompt = tw(m.group(1), "CallSid", "CA13", "Digits", "1");
        String again = tw(m.group(1), "CallSid", "CA13", "Digits", "1");   // Twilio retried the old step
        assertThat(spoken(again)).isEqualTo(spoken(pinPrompt));
    }
}
