package com.tidewise.agent;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.tidewise.common.RateLimiter;
import com.tidewise.domain.SmsMessage;
import com.tidewise.repo.SmsMessageRepository;
import com.tidewise.voice.VoiceFlowService;
import com.tidewise.wallet.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

import static com.tidewise.wallet.WalletDemoSeeder.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** The stage journey (BRIEF.md): agent asks, her phone rings, she hears the read-back and approves with her own PIN. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class AgentCashoutTest {

    static final List<String> PHONES = List.of("+233245100001", "+233245100002", "+233245100003");

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired WalletDemoSeeder seeder;
    @Autowired WalletRepository wallets;
    @Autowired WalletTxRepository txs;
    @Autowired PendingTransferRepository transfers;
    @Autowired AgentRepository agents;
    @Autowired CashoutRepository cashouts;
    @Autowired PinGuard pins;
    @Autowired RateLimiter limiter;
    @Autowired WalletService walletService;
    @Autowired SmsMessageRepository sms;
    @Autowired VoiceFlowService voice;

    long kofi;
    long smsMark;
    /** Every body the agent screen received. */
    final List<String> agentBodies = new ArrayList<>();

    @BeforeEach
    void freshSampleData() {
        cashouts.deleteAll();
        transfers.deleteAll();
        txs.deleteAll();
        wallets.deleteAll();
        agents.deleteAll();
        for (String p : PHONES) {
            pins.unlock(p);
            limiter.reset("cashout-create:" + p);
            // Calls live in memory across tests: stop anything still ringing from an earlier test
            VoiceFlowService.Incoming ring = voice.incoming(p);
            if (ring.ringing()) voice.hangup(ring.callId());
        }
        seeder.seed();
        kofi = agents.findAllByOrderByIdAsc().get(0).getId();
        smsMark = sms.findAll().stream().mapToLong(SmsMessage::getId).max().orElse(0);
    }

    JsonNode send(org.springframework.test.web.servlet.RequestBuilder rb, int expect) throws Exception {
        String body = mvc.perform(rb).andExpect(status().is(expect)).andReturn().getResponse().getContentAsString();
        return json.readTree(body);
    }

    JsonNode agentAsks(String phone, String amount, int expect) throws Exception {
        String body = mvc.perform(post("/api/agent/cashouts").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"agentId\":" + kofi + ",\"customerPhone\":\"" + phone + "\",\"amount\":" + amount + "}"))
                .andExpect(status().is(expect)).andReturn().getResponse().getContentAsString();
        agentBodies.add(body);
        return json.readTree(body);
    }

    JsonNode agentPolls(long id) throws Exception {
        String body = mvc.perform(get("/api/agent/cashouts/" + id)).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        agentBodies.add(body);
        return json.readTree(body);
    }

    JsonNode ringing(String phone) throws Exception {
        return send(get("/api/demo/phones/" + phone + "/incoming"), 200);
    }

    JsonNode answer(String phone) throws Exception {
        JsonNode ring = ringing(phone);
        assertThat(ring.get("ringing").asBoolean()).isTrue();
        assertThat(ring.get("reason").asText()).isEqualTo("CASHOUT_APPROVAL");
        return send(post("/api/voice/calls/" + ring.get("callId").asText() + "/answer"), 200);
    }

    JsonNode press(JsonNode step, String digits) throws Exception {
        return send(post("/api/voice/calls/" + step.get("callId").asText() + "/input").contentType(MediaType.APPLICATION_JSON)
                .content("{\"digits\":\"" + digits + "\"}"), 200);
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
    void theStageJourney() throws Exception {
        JsonNode req = agentAsks(HERO_PHONE, "50", 201);
        long id = req.get("id").asLong();
        assertThat(req.get("status").asText()).isEqualTo("WAITING_APPROVAL");
        assertThat(req.get("customerFirstName").asText()).isEqualTo("Zuweira");

        JsonNode s = answer(HERO_PHONE);
        assertThat(s.get("state").asText()).isEqualTo("CASHOUT_READBACK");
        assertThat(keys(s)).containsExactly("cashout.readback", "cashout.notes", "cashout.confirm");
        assertThat(text(s)).isEqualTo("Kofi at Aboabo Market wants to give you 50 cedis cash. You will get one 50-cedi note. "
                + "Press 1 to approve, or 2 to refuse.");
        assertThat(walletService.balance(HERO_PHONE)).isEqualByComparingTo("280");

        s = press(s, "*");
        assertThat(s.get("state").asText()).isEqualTo("CASHOUT_READBACK");
        assertThat(keys(press(s, "0"))).containsExactly("help.cashout", "cashout.readback", "cashout.notes", "cashout.confirm");

        s = press(s, "1");
        assertThat(s.get("state").asText()).isEqualTo("PIN");
        assertThat(s.get("input").get("secret").asBoolean()).isTrue();
        assertThat(agentPolls(id).get("status").asText()).isEqualTo("WAITING_APPROVAL");

        s = press(s, "1234");
        assertThat(s.get("end").asBoolean()).isTrue();
        assertThat(keys(s)).containsExactly("cashout.done", "cashout.count", "main.goodbye");
        assertThat(text(s)).startsWith("Approved, 50 cedis withdrawn. Your balance is 230 cedis. Count them: one 50-cedi note.");

        JsonNode done = agentPolls(id);
        assertThat(done.get("status").asText()).isEqualTo("APPROVED");
        assertThat(done.get("amount").decimalValue()).isEqualByComparingTo("50");
        assertThat(done.get("agentName").asText()).isEqualTo("Kofi Mensah");
        assertThat(done.get("notes").toString()).isEqualTo("[{\"note\":50,\"count\":1}]");
        assertThat(walletService.balance(HERO_PHONE)).isEqualByComparingTo("230");
        assertThat(sms.findTop20ByToOrderByIdDesc("+233245100001").stream()
                .filter(m -> m.getId() > smsMark && m.getKind().equals("WALLET_CASHOUT")).count()).isEqualTo(1);

        // The agent never saw her PIN or her balance
        String all = String.join("\n", agentBodies);
        assertThat(all).doesNotContain("1234").doesNotContain("230").doesNotContainIgnoringCase("balance").doesNotContainIgnoringCase("pin\"");
        assertThat(ringing(HERO_PHONE).get("ringing").asBoolean()).isFalse();
    }

    @Test
    void sheHearsTheNotesBeforeApprovingAndAgainAfterAndTheAgentSeesTheSame() throws Exception {
        JsonNode req = agentAsks(HERO_PHONE, "70", 201);
        String expected = "[{\"note\":50,\"count\":1},{\"note\":20,\"count\":1}]";
        assertThat(req.get("notes").toString()).isEqualTo(expected);   // the agent can count the cash out at once

        JsonNode s = answer(HERO_PHONE);
        assertThat(text(s)).isEqualTo("Kofi at Aboabo Market wants to give you 70 cedis cash. "
                + "You will get one 50-cedi note and one 20-cedi note. Press 1 to approve, or 2 to refuse.");
        // the notes value carries the list too, for recorded clips
        JsonNode notesPart = s.get("say").get(1).get("parts").get(1);
        assertThat(notesPart.get("text").asText()).isEqualTo("one 50-cedi note and one 20-cedi note");
        assertThat(notesPart.get("notes").toString()).isEqualTo(expected);

        s = press(press(s, "1"), "1234");
        assertThat(text(s)).contains("Count them: one 50-cedi note and one 20-cedi note.");
        assertThat(agentPolls(req.get("id").asLong()).get("notes").toString()).isEqualTo(expected);
        assertThat(sms.findTop20ByToOrderByIdDesc("+233245100001").stream()
                .filter(m -> m.getId() > smsMark && m.getKind().equals("WALLET_CASHOUT")).findFirst().orElseThrow().getBody())
                .contains("Notes 1x50 1x20.");
    }

    @Test
    void pressing2Refuses() throws Exception {
        long id = agentAsks(HERO_PHONE, "50", 201).get("id").asLong();
        JsonNode s = press(answer(HERO_PHONE), "2");
        assertThat(s.get("end").asBoolean()).isTrue();
        assertThat(keys(s)).containsExactly("cashout.refused");
        assertThat(agentPolls(id).get("status").asText()).isEqualTo("REFUSED");
        assertThat(walletService.balance(HERO_PHONE)).isEqualByComparingTo("280");
    }

    @Test
    void decliningTheRingRefuses() throws Exception {
        long id = agentAsks(HERO_PHONE, "50", 201).get("id").asLong();
        String callId = ringing(HERO_PHONE).get("callId").asText();
        send(post("/api/voice/calls/" + callId + "/hangup"), 200);
        assertThat(agentPolls(id).get("status").asText()).isEqualTo("REFUSED");
    }

    @Test
    void hangingUpAtThePinRefuses() throws Exception {
        long id = agentAsks(HERO_PHONE, "50", 201).get("id").asLong();
        JsonNode s = press(answer(HERO_PHONE), "1");
        send(post("/api/voice/calls/" + s.get("callId").asText() + "/hangup"), 200);
        assertThat(agentPolls(id).get("status").asText()).isEqualTo("REFUSED");
        assertThat(walletService.balance(HERO_PHONE)).isEqualByComparingTo("280");
    }

    @Test
    void silenceIsNeverAYes() throws Exception {
        long id = agentAsks(HERO_PHONE, "50", 201).get("id").asLong();
        JsonNode s = answer(HERO_PHONE);
        JsonNode first = send(post("/api/voice/calls/" + s.get("callId").asText() + "/timeout"), 200);
        assertThat(first.get("state").asText()).isEqualTo("CASHOUT_READBACK");
        assertThat(agentPolls(id).get("status").asText()).isEqualTo("WAITING_APPROVAL");
        JsonNode second = send(post("/api/voice/calls/" + s.get("callId").asText() + "/timeout"), 200);
        assertThat(keys(second)).containsExactly("help.cashout", "cashout.readback", "cashout.notes", "cashout.confirm");
        assertThat(agentPolls(id).get("status").asText()).isEqualTo("WAITING_APPROVAL");
        JsonNode third = send(post("/api/voice/calls/" + s.get("callId").asText() + "/timeout"), 200);
        assertThat(third.get("end").asBoolean()).isTrue();
        assertThat(agentPolls(id).get("status").asText()).isEqualTo("REFUSED");
    }

    @Test
    void wrongPinsLetHerRetryThenLock() throws Exception {
        long id = agentAsks(HERO_PHONE, "50", 201).get("id").asLong();
        JsonNode s = press(answer(HERO_PHONE), "1");
        s = press(s, "8642");
        assertThat(text(s)).startsWith("That PIN is not right, you have 2 tries left.");
        assertThat(agentPolls(id).get("status").asText()).isEqualTo("WAITING_APPROVAL");
        press(s, "8642");
        s = press(s, "8642");
        assertThat(s.get("state").asText()).isEqualTo("PIN_LOCKED");
        assertThat(agentPolls(id).get("status").asText()).isEqualTo("PIN_LOCKED");
        assertThat(walletService.balance(HERO_PHONE)).isEqualByComparingTo("280");
        assertThat(String.join("\n", agentBodies)).doesNotContain("8642");
    }

    @Test
    void notEnoughMoneyIsSpokenToHerButTheAgentOnlySeesDeclined() throws Exception {
        long id = agentAsks(HELPER_PHONE, "100", 201).get("id").asLong();   // Rabi has 60
        JsonNode s = press(press(answer(HELPER_PHONE), "1"), "1234");
        assertThat(s.get("end").asBoolean()).isTrue();
        assertThat(text(s)).startsWith("You do not have enough money for this cash out. Your balance is 60 cedis.");
        JsonNode agent = agentPolls(id);
        assertThat(agent.get("status").asText()).isEqualTo("DECLINED");
        assertThat(agent.has("balance")).isFalse();
        assertThat(agent.has("balanceAfter")).isFalse();
        assertThat(String.join("\n", agentBodies)).doesNotContainIgnoringCase("insufficient").doesNotContainIgnoringCase("limit");
    }

    @Test
    void overTheDailyLimitIsAlsoDeclined() throws Exception {
        Wallet hero = wallets.findByPhone("+233245100001").orElseThrow();
        hero.setDailyLimit(new java.math.BigDecimal("40"));
        wallets.save(hero);
        long id = agentAsks(HERO_PHONE, "50", 201).get("id").asLong();
        JsonNode s = press(press(answer(HERO_PHONE), "1"), "1234");
        assertThat(text(s)).startsWith("This is over your daily limit. You can still use 40 cedis today.");
        assertThat(agentPolls(id).get("status").asText()).isEqualTo("DECLINED");
    }

    @Test
    void anExpiredRequestCannotBeApproved() throws Exception {
        long id = agentAsks(HERO_PHONE, "50", 201).get("id").asLong();
        JsonNode s = answer(HERO_PHONE);
        CashoutRequest r = cashouts.findById(id).orElseThrow();
        r.setExpiresAt(Instant.now().minusSeconds(1));
        cashouts.save(r);

        assertThat(agentPolls(id).get("status").asText()).isEqualTo("EXPIRED");
        s = press(s, "1");
        assertThat(s.get("end").asBoolean()).isTrue();
        assertThat(keys(s)).containsExactly("cashout.expired");
        assertThat(walletService.balance(HERO_PHONE)).isEqualByComparingTo("280");
        // ...and a new request can be made
        assertThat(agentAsks(HERO_PHONE, "50", 201).get("status").asText()).isEqualTo("WAITING_APPROVAL");
    }

    @Test
    void expiryWhileTypingThePinMovesNothing() throws Exception {
        long id = agentAsks(HERO_PHONE, "50", 201).get("id").asLong();
        JsonNode s = press(answer(HERO_PHONE), "1");
        CashoutRequest r = cashouts.findById(id).orElseThrow();
        r.setExpiresAt(Instant.now().minusSeconds(1));
        cashouts.save(r);
        s = press(s, "1234");
        assertThat(keys(s)).containsExactly("cashout.expired");
        assertThat(walletService.balance(HERO_PHONE)).isEqualByComparingTo("280");
    }

    @Test
    void oneRequestAtATimePerCustomer() throws Exception {
        agentAsks(HERO_PHONE, "50", 201);
        JsonNode e = agentAsks(HERO_PHONE, "20", 409);
        assertThat(e.get("code").asText()).isEqualTo("CASHOUT_PENDING");
    }

    @Test
    void aCashOutReplacesARingingCallback() throws Exception {
        send(post("/api/voice/flash").contentType(MediaType.APPLICATION_JSON).content("{\"phone\":\"" + HERO_PHONE + "\"}"), 200);
        assertThat(ringing(HERO_PHONE).get("reason").asText()).isEqualTo("CALLBACK");
        agentAsks(HERO_PHONE, "50", 201);
        assertThat(ringing(HERO_PHONE).get("reason").asText()).isEqualTo("CASHOUT_APPROVAL");
    }

    @Test
    void badRequestsAreRefused() throws Exception {
        assertThat(agentAsks(HERO_PHONE, "12.5", 400).get("code").asText()).isEqualTo("BAD_REQUEST");
        agentAsks(HERO_PHONE, "0", 400);
        agentAsks(HERO_PHONE, "1001", 400);
        assertThat(agentAsks("0249999999", "50", 404).get("code").asText()).isEqualTo("WALLET_NOT_FOUND");
        String body = mvc.perform(post("/api/agent/cashouts").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"agentId\":999999,\"customerPhone\":\"" + HERO_PHONE + "\",\"amount\":50}"))
                .andExpect(status().isNotFound()).andReturn().getResponse().getContentAsString();
        assertThat(json.readTree(body).get("code").asText()).isEqualTo("AGENT_NOT_FOUND");
        mvc.perform(get("/api/agent/cashouts/999999")).andExpect(status().isNotFound());
        assertThat(ringing(HERO_PHONE).get("ringing").asBoolean()).isFalse();
    }

    @Test
    void nobodyCanRingHerPhoneOverAndOver() throws Exception {
        for (int i = 0; i < 5; i++) {
            agentAsks(PARTIAL_PHONE, "10", 201);
            String callId = ringing(PARTIAL_PHONE).get("callId").asText();
            send(post("/api/voice/calls/" + callId + "/hangup"), 200);
        }
        assertThat(agentAsks(PARTIAL_PHONE, "10", 429).get("code").asText()).isEqualTo("RATE_LIMITED");
    }
}
