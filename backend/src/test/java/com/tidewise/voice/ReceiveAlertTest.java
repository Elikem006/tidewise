package com.tidewise.voice;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.tidewise.agent.CashoutRepository;
import com.tidewise.common.ApiException;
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
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

import static com.tidewise.wallet.WalletDemoSeeder.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Receiving money: her phone rings and says who sent how much; if she misses it, her next call does. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class ReceiveAlertTest {

    static final BigDecimal THIRTY = new BigDecimal("30");

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired WalletDemoSeeder seeder;
    @Autowired WalletRepository wallets;
    @Autowired WalletTxRepository txs;
    @Autowired PendingTransferRepository transfers;
    @Autowired CashoutRepository cashouts;
    @Autowired AgentRepository agents;
    @Autowired PinGuard pins;
    @Autowired WalletService walletService;
    @Autowired TransferReleaser releaser;
    @Autowired CallStore callStore;
    @Autowired TransactionTemplate tx;

    @BeforeEach
    void freshSampleData() {
        cashouts.deleteAll();
        transfers.deleteAll();
        txs.deleteAll();
        wallets.deleteAll();
        agents.deleteAll();
        for (String p : List.of("+233245100001", "+233245100002", "+233245100003")) pins.unlock(p);
        callStore.clearAll();   // calls live in memory across tests
        seeder.seed();
    }

    JsonNode http(org.springframework.test.web.servlet.RequestBuilder rb, int expect) throws Exception {
        return json.readTree(mvc.perform(rb).andExpect(status().is(expect)).andReturn().getResponse().getContentAsString());
    }

    JsonNode incoming(String phone) throws Exception {
        return http(get("/api/demo/phones/" + phone + "/incoming"), 200);
    }

    JsonNode answer(String phone) throws Exception {
        JsonNode ring = incoming(phone);
        assertThat(ring.get("ringing").asBoolean()).isTrue();
        assertThat(ring.get("reason").asText()).isEqualTo("RECEIVED");
        return http(post("/api/voice/calls/" + ring.get("callId").asText() + "/answer"), 200);
    }

    JsonNode call(String phone) throws Exception {
        return http(post("/api/voice/calls").contentType(MediaType.APPLICATION_JSON).content("{\"phone\":\"" + phone + "\"}"), 200);
    }

    JsonNode press(JsonNode step, String digits) throws Exception {
        return http(post("/api/voice/calls/" + step.get("callId").asText() + "/input").contentType(MediaType.APPLICATION_JSON)
                .content("{\"digits\":\"" + digits + "\"}"), 200);
    }

    void hangup(JsonNode step) throws Exception {
        http(post("/api/voice/calls/" + step.get("callId").asText() + "/hangup"), 200);
    }

    static String text(JsonNode step) {
        StringBuilder sb = new StringBuilder();
        step.get("say").forEach(s -> sb.append(s.get("text").asText()).append(' '));
        return sb.toString().trim();
    }

    static List<String> keys(JsonNode step) {
        List<String> k = new ArrayList<>();
        step.get("say").forEach(s -> k.add(s.get("key").asText()));
        return k;
    }

    @Test
    void herPhoneRingsAndSaysWhoSentHowMuchButNotHerBalance() throws Exception {
        assertThat(walletService.send(HERO_PHONE, HELPER_PHONE, THIRTY, "1234").ok()).isTrue();

        JsonNode s = answer(HELPER_PHONE);
        assertThat(s.get("state").asText()).isEqualTo("RECEIVE_ALERT");
        assertThat(keys(s)).containsExactly("receive.intro", "receive.say", "receive.menu");
        assertThat(text(s)).isEqualTo("This is TideWise. Zuweira Abdulai sent you 30 cedis. Press 1 for the main menu, or hash to end the call.");
        assertThat(text(s)).doesNotContain("90").doesNotContainIgnoringCase("balance");

        assertThat(text(press(s, "*"))).isEqualTo(text(s));
        assertThat(keys(press(s, "0"))).startsWith("help.receive");
        JsonNode menu = press(s, "1");
        assertThat(menu.get("state").asText()).isEqualTo("MAIN_MENU");
        // heard: her next call doesn't repeat it
        hangup(menu);
        assertThat(keys(call(HELPER_PHONE))).containsExactly("main.welcome", "main.keys", "main.menu");
    }

    @Test
    void hashEndsTheAlertCall() throws Exception {
        walletService.send(HERO_PHONE, HELPER_PHONE, THIRTY, "1234");
        JsonNode bye = press(answer(HELPER_PHONE), "#");
        assertThat(bye.get("end").asBoolean()).isTrue();
        assertThat(keys(bye)).containsExactly("main.goodbye");
    }

    @Test
    void someoneDiallingWithHerNumberCannotUseUpHerAlerts() throws Exception {
        walletService.send(HERO_PHONE, HELPER_PHONE, THIRTY, "1234");
        hangup(json.readTree("{\"callId\":\"" + incoming(HELPER_PHONE).get("callId").asText() + "\"}"));
        for (int i = 0; i < 3; i++) hangup(call(HELPER_PHONE));   // dialled in without her PIN, three times
        assertThat(walletService.unheard(HELPER_PHONE)).hasSize(1);   // still waiting for her
    }

    @Test
    void aMissedAlertIsReadAtTheStartOfHerNextCallOnce() throws Exception {
        walletService.send(HERO_PHONE, HELPER_PHONE, THIRTY, "1234");
        String callId = incoming(HELPER_PHONE).get("callId").asText();
        http(post("/api/voice/calls/" + callId + "/hangup"), 200);   // she declined it

        JsonNode s = call(HELPER_PHONE);
        // Anyone can dial in with her number: before the PIN, only that there is news
        assertThat(keys(s)).containsExactly("main.welcome", "main.keys", "main.news", "main.menu");
        assertThat(text(s)).doesNotContain("Zuweira").doesNotContain("30 cedis");
        // After her PIN: who sent how much, then her balance
        JsonNode bal = press(press(s, "1"), "1234");
        assertThat(keys(bal)).containsExactly("receive.missed", "balance.say");
        assertThat(text(bal)).startsWith("While you were away, Zuweira Abdulai sent you 30 cedis. Your balance is 90 cedis.");
        hangup(s);
        JsonNode next = call(HELPER_PHONE);
        assertThat(keys(next)).doesNotContain("main.news");
        assertThat(keys(press(press(next, "1"), "1234"))).doesNotContain("receive.missed");
    }

    @Test
    void aHeldSendRingsOnlyWhenItIsReleased() throws Exception {
        walletService.send(HERO_PHONE, HELPER_PHONE, new BigDecimal("201"), "1234");
        // Rabi is also Zuweira's trusted contact: the hold rings the safety alert, not a "money received" one
        assertThat(incoming(HELPER_PHONE).get("reason").asText()).isEqualTo("HELPER_ALERT");
        transfers.findAll().forEach(p -> { p.setReleaseAt(Instant.now().minusSeconds(1)); transfers.save(p); });
        assertThat(releaser.releaseDue()).isEqualTo(1);
        // The money arriving doesn't knock out her unanswered safety alert; the money is read on her next call
        JsonNode ring = incoming(HELPER_PHONE);
        assertThat(ring.get("reason").asText()).isEqualTo("HELPER_ALERT");
        JsonNode alert = http(post("/api/voice/calls/" + ring.get("callId").asText() + "/answer"), 200);
        assertThat(text(alert)).contains("Zuweira Abdulai is sending 201 cedis to Rabi Abdulai.");
        hangup(alert);
        assertThat(text(press(press(call(HELPER_PHONE), "1"), "1234")))
                .startsWith("While you were away, Zuweira Abdulai sent you 201 cedis.");
    }

    @Test
    void aPaymentThatRollsBackNeverRings() throws Exception {
        tx.executeWithoutResult(st -> {
            walletService.send(HERO_PHONE, HELPER_PHONE, THIRTY, "1234");
            st.setRollbackOnly();
        });
        assertThat(incoming(HELPER_PHONE).get("ringing").asBoolean()).isFalse();
        assertThat(walletService.unheard(HELPER_PHONE)).isEmpty();
    }

    @Test
    void severalPaymentsAreReadOutThreeThenSummedUp() throws Exception {
        for (int i = 1; i <= 5; i++) walletService.send(HERO_PHONE, HELPER_PHONE, new BigDecimal(i), "1234");
        JsonNode s = answer(HELPER_PHONE);
        assertThat(keys(s)).containsExactly("receive.intro", "receive.say", "receive.say", "receive.say", "receive.more", "receive.menu");
        assertThat(text(s)).contains("You also have 2 more payments.");
        assertThat(walletService.unheard(HELPER_PHONE)).isEmpty();
    }

    @Test
    void aReceiveAlertNeverReplacesACashOutRing() throws Exception {
        long kofi = agents.findAllByOrderByIdAsc().get(0).getId();
        http(post("/api/agent/cashouts").contentType(MediaType.APPLICATION_JSON)
                .content("{\"agentId\":" + kofi + ",\"customerPhone\":\"" + HELPER_PHONE + "\",\"amount\":10}"), 201);
        walletService.send(HERO_PHONE, HELPER_PHONE, THIRTY, "1234");
        assertThat(incoming(HELPER_PHONE).get("reason").asText()).isEqualTo("CASHOUT_APPROVAL");
        // still not heard: it will be read at the start of her next call
        assertThat(walletService.unheard(HELPER_PHONE)).hasSize(1);
    }

    @Test
    void aReceiveAlertReplacesARingingCallback() throws Exception {
        http(post("/api/voice/flash").contentType(MediaType.APPLICATION_JSON).content("{\"phone\":\"" + HELPER_PHONE + "\"}"), 200);
        assertThat(incoming(HELPER_PHONE).get("reason").asText()).isEqualTo("CALLBACK");
        walletService.send(HERO_PHONE, HELPER_PHONE, THIRTY, "1234");
        assertThat(incoming(HELPER_PHONE).get("reason").asText()).isEqualTo("RECEIVED");
    }

    @Test
    void noRingWhileSheIsOnACallSheHearsItNextTime() throws Exception {
        JsonNode onCall = call(HELPER_PHONE);
        walletService.send(HERO_PHONE, HELPER_PHONE, THIRTY, "1234");
        assertThat(incoming(HELPER_PHONE).get("ringing").asBoolean()).isFalse();
        hangup(onCall);
        assertThat(keys(call(HELPER_PHONE))).contains("main.news");
    }

    @Test
    void theDemoConsoleCanSimulateAPaymentToTheHero() throws Exception {
        JsonNode r = http(post("/api/demo/transfers").contentType(MediaType.APPLICATION_JSON)
                .content("{\"fromPhone\":\"" + HELPER_PHONE + "\",\"toPhone\":\"" + HERO_PHONE + "\",\"amount\":20}"), 200);
        assertThat(r.get("status").asText()).isEqualTo("OK");
        assertThat(r.get("simulated").asBoolean()).isTrue();
        assertThat(walletService.balance(HERO_PHONE)).isEqualByComparingTo("300");
        assertThat(text(answer(HERO_PHONE))).contains("Rabi Abdulai sent you 20 cedis.");

        // funds still apply: Rabi has 40 left
        JsonNode poor = http(post("/api/demo/transfers").contentType(MediaType.APPLICATION_JSON)
                .content("{\"fromPhone\":\"" + HELPER_PHONE + "\",\"toPhone\":\"" + HERO_PHONE + "\",\"amount\":100}"), 200);
        assertThat(poor.get("status").asText()).isEqualTo("INSUFFICIENT_FUNDS");
        assertThat(walletService.balance(HERO_PHONE)).isEqualByComparingTo("300");
    }

    @Test
    void theDemoPaymentIsRefusedWhenDemoModeIsOff() {
        TideWiseProperties off = new TideWiseProperties(null, null, null, null,
                new TideWiseProperties.Demo(false), null, null, null);
        DemoWalletController c = new DemoWalletController(walletService, pins, releaser, off);
        assertThatThrownBy(() -> c.demoTransfer(new DemoWalletController.DemoTransferBody(HELPER_PHONE, HERO_PHONE, BigDecimal.TEN)))
                .isInstanceOf(ApiException.class);
        assertThat(walletService.balance(HERO_PHONE)).isEqualByComparingTo("280");
    }
}
