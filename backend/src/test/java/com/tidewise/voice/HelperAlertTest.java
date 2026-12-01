package com.tidewise.voice;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.tidewise.agent.CashoutRepository;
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
import java.util.ArrayList;
import java.util.List;

import static com.tidewise.wallet.WalletDemoSeeder.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Item 8: her trusted contact (Rabi, for Zuweira) gets a voice alert on large sends and cash-outs, never her PIN or balance. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class HelperAlertTest {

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
    @Autowired CallStore callStore;
    @Autowired TransactionTemplate tx;

    long kofi;

    @BeforeEach
    void freshSampleData() {
        cashouts.deleteAll();
        transfers.deleteAll();
        txs.deleteAll();
        wallets.deleteAll();
        agents.deleteAll();
        for (String p : List.of("+233245100001", "+233245100002", "+233245100003")) pins.unlock(p);
        callStore.clearAll();
        seeder.seed();
        kofi = agents.findAllByOrderByIdAsc().get(0).getId();
    }

    JsonNode http(org.springframework.test.web.servlet.RequestBuilder rb) throws Exception {
        return json.readTree(mvc.perform(rb).andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
    }

    JsonNode incoming(String phone) throws Exception {
        return http(get("/api/demo/phones/" + phone + "/incoming"));
    }

    JsonNode answerAlert(String phone) throws Exception {
        JsonNode ring = incoming(phone);
        assertThat(ring.get("ringing").asBoolean()).isTrue();
        assertThat(ring.get("reason").asText()).isEqualTo("HELPER_ALERT");
        return http(post("/api/voice/calls/" + ring.get("callId").asText() + "/answer"));
    }

    JsonNode press(JsonNode step, String digits) throws Exception {
        return http(post("/api/voice/calls/" + step.get("callId").asText() + "/input").contentType(MediaType.APPLICATION_JSON)
                .content("{\"digits\":\"" + digits + "\"}"));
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
    void aLargeSendRingsHerHelperWithWhoAndHowMuchButNoBalanceOrPin() throws Exception {
        walletService.send(HERO_PHONE, PARTIAL_PHONE, new BigDecimal("250"), "1234");   // held: the alert goes now

        JsonNode s = answerAlert(HELPER_PHONE);
        assertThat(s.get("state").asText()).isEqualTo("HELPER_ALERT");
        assertThat(keys(s)).containsExactly("helper.intro", "helper.send", "helper.menu");
        assertThat(text(s)).isEqualTo("This is TideWise, with a safety alert. Zuweira Abdulai is sending 250 cedis to Issahaku Mahama. "
                + "If this was not expected, please call Zuweira. Press star to hear this again, or hash to end the call.");
        assertThat(text(s)).doesNotContainIgnoringCase("balance").doesNotContain("1234").doesNotContain("30 cedis");

        assertThat(text(press(s, "*"))).isEqualTo(text(s));
        assertThat(keys(press(s, "0"))).startsWith("help.helper");
        assertThat(keys(press(s, "5"))).startsWith("common.invalid");
        JsonNode bye = press(s, "#");
        assertThat(bye.get("end").asBoolean()).isTrue();
    }

    @Test
    void aLargeCashOutRingsTheHelperToo() throws Exception {
        walletService.cashOut(HERO_PHONE, kofi, new BigDecimal("200"), "1234");
        assertThat(text(answerAlert(HELPER_PHONE))).contains("Zuweira Abdulai took out 200 cedis cash with Kofi at Aboabo Market.");
    }

    @Test
    void belowTheThresholdNoAlert() throws Exception {
        walletService.send(HERO_PHONE, PARTIAL_PHONE, new BigDecimal("199"), "1234");
        assertThat(incoming(HELPER_PHONE).get("ringing").asBoolean()).isFalse();
    }

    @Test
    void aPaymentThatRollsBackNeverAlerts() throws Exception {
        tx.executeWithoutResult(st -> {
            walletService.cashOut(HERO_PHONE, kofi, new BigDecimal("200"), "1234");
            st.setRollbackOnly();
        });
        assertThat(incoming(HELPER_PHONE).get("ringing").asBoolean()).isFalse();
    }

    @Test
    void theHelperNeedsNoWalletOfTheirOwn() throws Exception {
        Wallet hero = wallets.findByPhone("+233245100001").orElseThrow();
        hero.setTrustedContactPhone("+233249999999");   // a number with no TideWise wallet
        wallets.save(hero);
        walletService.cashOut(HERO_PHONE, kofi, new BigDecimal("200"), "1234");
        JsonNode s = answerAlert("0249999999");
        assertThat(s.get("lang").asText()).isEqualTo("en");
        assertThat(text(s)).contains("Zuweira Abdulai took out 200 cedis cash");
    }

    @Test
    void moneyForTheHelperDoesNotKnockOutTheAlert() throws Exception {
        walletService.send(HERO_PHONE, PARTIAL_PHONE, new BigDecimal("250"), "1234");
        walletService.demoSend(PARTIAL_PHONE, HELPER_PHONE, new BigDecimal("10"));   // Issahaku sends Rabi 10
        assertThat(incoming(HELPER_PHONE).get("reason").asText()).isEqualTo("HELPER_ALERT");
    }

    /** Found in the Wednesday click-through: Rabi's unanswered "you received" ring swallowed the safety alert. */
    @Test
    void anUnansweredMoneyRingIsReplacedByTheAlertAndHerMoneyIsStillReadNextCall() throws Exception {
        walletService.demoSend(PARTIAL_PHONE, HELPER_PHONE, new BigDecimal("10"));   // rings Rabi; nobody answers
        assertThat(incoming(HELPER_PHONE).get("reason").asText()).isEqualTo("RECEIVED");

        walletService.send(HERO_PHONE, PARTIAL_PHONE, new BigDecimal("250"), "1234");
        JsonNode alert = answerAlert(HELPER_PHONE);
        assertThat(text(alert)).contains("Zuweira Abdulai is sending 250 cedis to Issahaku Mahama.");
        press(alert, "#");

        JsonNode next = http(post("/api/voice/calls").contentType(MediaType.APPLICATION_JSON)
                .content("{\"phone\":\"" + HELPER_PHONE + "\"}"));
        assertThat(keys(next)).contains("main.news");                     // before her PIN: only that there's news
        assertThat(text(press(press(next, "1"), "1234"))).startsWith("While you were away, Issahaku Mahama sent you 10 cedis.");
    }
}
