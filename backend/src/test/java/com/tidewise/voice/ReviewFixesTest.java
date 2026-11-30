package com.tidewise.voice;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.tidewise.agent.CashoutRepository;
import com.tidewise.agent.CashoutRequest;
import com.tidewise.agent.CashoutService;
import com.tidewise.common.RateLimiter;
import com.tidewise.common.TideWiseProperties;
import com.tidewise.wallet.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import java.math.BigDecimal;
import java.time.Clock;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static com.tidewise.wallet.WalletDemoSeeder.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Fixes from the 30 Nov review of the backend stack (#3, #5, #7, #8, #9; #1 #2 are in PinGuardTest). */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class ReviewFixesTest {

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired WalletDemoSeeder seeder;
    @Autowired WalletRepository wallets;
    @Autowired WalletTxRepository txs;
    @Autowired PendingTransferRepository transfers;
    @Autowired CashoutRepository cashouts;
    @Autowired AgentRepository agents;
    @Autowired PinGuard pins;
    @Autowired RateLimiter limiter;
    @Autowired WalletService walletService;
    @Autowired WalletProperties walletProps;
    @Autowired PasswordEncoder encoder;
    @Autowired Clock clock;
    @Autowired CallStore callStore;
    @Autowired VoiceFlowService voice;

    @BeforeEach
    void freshSampleData() {
        cashouts.deleteAll();
        transfers.deleteAll();
        txs.deleteAll();
        wallets.deleteAll();
        agents.deleteAll();
        for (String p : List.of("+233245100001", "+233245100002", "+233245100003")) {
            pins.unlock(p);
            limiter.reset("flash:" + p);
            limiter.reset("cashout-create:" + p);
        }
        callStore.clearAll();
        seeder.seed();
    }

    JsonNode http(org.springframework.test.web.servlet.RequestBuilder rb, int expect) throws Exception {
        return json.readTree(mvc.perform(rb).andExpect(status().is(expect)).andReturn().getResponse().getContentAsString());
    }

    JsonNode call(String phone) throws Exception {
        return http(post("/api/voice/calls").contentType(MediaType.APPLICATION_JSON).content("{\"phone\":\"" + phone + "\"}"), 200);
    }

    JsonNode press(JsonNode step, String digits) throws Exception {
        return http(post("/api/voice/calls/" + step.get("callId").asText() + "/input").contentType(MediaType.APPLICATION_JSON)
                .content("{\"digits\":\"" + digits + "\"}"), 200);
    }

    JsonNode silence(JsonNode step) throws Exception {
        return http(post("/api/voice/calls/" + step.get("callId").asText() + "/timeout"), 200);
    }

    static List<String> keys(JsonNode step) {
        List<String> k = new ArrayList<>();
        step.get("say").forEach(s -> k.add(s.get("key").asText()));
        return k;
    }

    // #3
    @Test
    void skippingPracticeBySilenceGivesTheMenuItsOwnFullSilenceLadder() throws Exception {
        JsonNode s = press(press(call(PARTIAL_PHONE), "1"), "7");     // language, then start practice
        silence(s);                                                   // the lesson again
        JsonNode menu = silence(s);                                   // skips practice
        assertThat(menu.get("state").asText()).isEqualTo("MAIN_MENU");
        JsonNode first = silence(menu);
        assertThat(first.get("end").asBoolean()).isFalse();          // was a goodbye here before the fix
        assertThat(keys(first)).containsExactly("main.menu");
        assertThat(keys(silence(menu))).startsWith("help.main");
        assertThat(silence(menu).get("end").asBoolean()).isTrue();
    }

    // #5
    @Test
    void flashingIsLimitedSoNobodyCanRingHerPhoneForever() throws Exception {
        String body = "{\"phone\":\"" + PARTIAL_PHONE + "\"}";
        for (int i = 0; i < VoiceFlowService.FLASHES; i++) {
            http(post("/api/voice/flash").contentType(MediaType.APPLICATION_JSON).content(body), 200);
        }
        JsonNode e = http(post("/api/voice/flash").contentType(MediaType.APPLICATION_JSON).content(body), 429);
        assertThat(e.get("code").asText()).isEqualTo("RATE_LIMITED");
    }

    // #7
    @Test
    void aCashOutApprovalThatFailsIsRefusedNotLeftWaiting() throws Exception {
        long kofi = agents.findAllByOrderByIdAsc().get(0).getId();
        long id = http(post("/api/agent/cashouts").contentType(MediaType.APPLICATION_JSON)
                .content("{\"agentId\":" + kofi + ",\"customerPhone\":\"" + HERO_PHONE + "\",\"amount\":50}"), 201).get("id").asLong();
        JsonNode ring = http(get("/api/demo/phones/" + HERO_PHONE + "/incoming"), 200);
        JsonNode s = press(http(post("/api/voice/calls/" + ring.get("callId").asText() + "/answer"), 200), "1");
        agents.deleteAll();                                           // the approval will now fail (agent gone)
        JsonNode bye = press(s, "1234");
        assertThat(keys(bye)).containsExactly("common.error");
        assertThat(bye.get("end").asBoolean()).isTrue();
        assertThat(cashouts.findById(id).orElseThrow().getStatus()).isEqualTo(CashoutRequest.Status.REFUSED);
        assertThat(walletService.balance(HERO_PHONE)).isEqualByComparingTo("280");
    }

    // #7
    @Test
    void aNewerCashOutRingRefusesTheRequestItReplaces() throws Exception {
        long kofi = agents.findAllByOrderByIdAsc().get(0).getId();
        long first = http(post("/api/agent/cashouts").contentType(MediaType.APPLICATION_JSON)
                .content("{\"agentId\":" + kofi + ",\"customerPhone\":\"" + HERO_PHONE + "\",\"amount\":50}"), 201).get("id").asLong();
        voice.ringForCashout(HERO_PHONE, first + 1000);                // a second request's ring (the race the review found)
        assertThat(cashouts.findById(first).orElseThrow().getStatus()).isEqualTo(CashoutRequest.Status.REFUSED);
    }

    // #8
    @Test
    void anUnexpectedErrorMidCallIsSpokenNotAnHttp500() {
        WalletService broken = mock(WalletService.class);
        when(broken.find(any())).thenReturn(Optional.of(new WalletService.WalletView(HERO_PHONE, "Zuweira", "Zuweira Abdulai",
                "Aboabo, Tamale", new BigDecimal("280"), "en", true, false)));
        when(broken.checkPin(any(), any())).thenThrow(new IllegalStateException("lock timeout"));
        VoiceFlowService flow = new VoiceFlowService(new CallStore(Clock.systemUTC()), new Prompts(Map.of()), broken,
                mock(CashoutService.class), walletProps, new CashNotes(walletProps), new RateLimiter(), phone -> { });

        Step s = flow.start(HERO_PHONE);
        s = flow.input(s.callId(), "1");                                // balance: asks for the PIN
        Step after = flow.input(s.callId(), "1234");                    // the PIN check blows up
        assertThat(after.state()).isEqualTo("MAIN_MENU");
        assertThat(after.say().get(0).key()).isEqualTo("common.error");
        assertThat(after.end()).isFalse();
    }

    // #9
    @Test
    void sampleWalletsWithTheKnownPinAreOnlySeededInDemoMode() throws Exception {
        txs.deleteAll();
        wallets.deleteAll();
        agents.deleteAll();
        TideWiseProperties demoOff = new TideWiseProperties(null, null, null, null,
                new TideWiseProperties.Demo(false), new TideWiseProperties.Seed(true), null, null);
        new WalletDemoSeeder(demoOff, walletProps, wallets, txs, agents, encoder, clock).run(null);
        assertThat(wallets.count()).isZero();

        TideWiseProperties demoOn = new TideWiseProperties(null, null, null, null,
                new TideWiseProperties.Demo(true), new TideWiseProperties.Seed(true), null, null);
        new WalletDemoSeeder(demoOn, walletProps, wallets, txs, agents, encoder, clock).run(null);
        assertThat(wallets.count()).isEqualTo(3);
    }
}
