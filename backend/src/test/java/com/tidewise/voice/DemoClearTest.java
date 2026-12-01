package com.tidewise.voice;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.tidewise.agent.CashoutRepository;
import com.tidewise.agent.CashoutRequest;
import com.tidewise.common.ApiException;
import com.tidewise.common.RateLimiter;
import com.tidewise.common.TideWiseProperties;
import com.tidewise.wallet.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import java.util.List;

import static com.tidewise.wallet.WalletDemoSeeder.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Found in the Wednesday click-through: reloading the browser phone mid-cash-out left the request waiting, and the
 * agent screen refused a new one for up to 2 minutes. The demo "clear" un-sticks her phone at once.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class DemoClearTest {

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
    @Autowired CallStore callStore;
    @Autowired VoiceFlowService voice;
    @Autowired WalletService walletService;

    long kofi;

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
        }
        callStore.clearAll();
        seeder.seed();
        kofi = agents.findAllByOrderByIdAsc().get(0).getId();
    }

    JsonNode http(org.springframework.test.web.servlet.RequestBuilder rb, int expect) throws Exception {
        return json.readTree(mvc.perform(rb).andExpect(status().is(expect)).andReturn().getResponse().getContentAsString());
    }

    JsonNode ask(int amount, int expect) throws Exception {
        return http(post("/api/agent/cashouts").contentType(MediaType.APPLICATION_JSON)
                .content("{\"agentId\":" + kofi + ",\"customerPhone\":\"" + HERO_PHONE + "\",\"amount\":" + amount + "}"), expect);
    }

    JsonNode clear() throws Exception {
        return http(post("/api/demo/phones/" + HERO_PHONE + "/clear"), 200);
    }

    CashoutRequest.Status statusOf(long id) {
        return cashouts.findById(id).orElseThrow().getStatus();
    }

    @Test
    void aReloadMidCashOutIsUnstuckAtOnce() throws Exception {
        long first = ask(40, 201).get("id").asLong();
        JsonNode ring = http(get("/api/demo/phones/" + HERO_PHONE + "/incoming"), 200);
        http(post("/api/voice/calls/" + ring.get("callId").asText() + "/answer"), 200);   // she answered...
        // ...then the page was reloaded: the call is never hung up, and the agent is blocked
        assertThat(ask(50, 409).get("code").asText()).isEqualTo("CASHOUT_PENDING");

        JsonNode r = clear();
        assertThat(r.get("callsEnded").asInt()).isEqualTo(1);
        assertThat(statusOf(first)).isEqualTo(CashoutRequest.Status.REFUSED);
        assertThat(walletService.balance(HERO_PHONE)).isEqualByComparingTo("280");     // no money moved
        assertThat(ask(50, 201).get("status").asText()).isEqualTo("WAITING_APPROVAL");   // the agent can ask again now
    }

    @Test
    void aRingNobodyAnsweredIsStoppedAndRefused() throws Exception {
        long id = ask(40, 201).get("id").asLong();
        clear();
        assertThat(http(get("/api/demo/phones/" + HERO_PHONE + "/incoming"), 200).get("ringing").asBoolean()).isFalse();
        assertThat(statusOf(id)).isEqualTo(CashoutRequest.Status.REFUSED);
    }

    @Test
    void aRequestLeftWaitingWithNoCallAtAllIsRefusedToo() throws Exception {
        long id = ask(40, 201).get("id").asLong();
        callStore.clearAll();                          // e.g. the server restarted: the call is gone, the request isn't
        JsonNode r = clear();
        assertThat(r.get("callsEnded").asInt()).isZero();
        assertThat(r.get("cashoutsRefused").asInt()).isEqualTo(1);
        assertThat(statusOf(id)).isEqualTo(CashoutRequest.Status.REFUSED);
    }

    @Test
    void nothingToClearIsFine() throws Exception {
        JsonNode r = clear();
        assertThat(r.get("callsEnded").asInt()).isZero();
        assertThat(r.get("cashoutsRefused").asInt()).isZero();
    }

    @Test
    void clearIsRefusedWhenDemoModeIsOff() {
        TideWiseProperties off = new TideWiseProperties(null, null, null, null,
                new TideWiseProperties.Demo(false), null, null, null);
        VoiceController c = new VoiceController(voice, off);
        assertThatThrownBy(() -> c.clear(HERO_PHONE)).isInstanceOf(ApiException.class);
    }
}
