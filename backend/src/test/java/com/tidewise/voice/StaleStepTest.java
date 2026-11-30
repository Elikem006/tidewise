package com.tidewise.voice;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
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
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Each Step has a stepId; a key press or timeout for an older one is rejected and moves nothing. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class StaleStepTest {

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired WalletDemoSeeder seeder;
    @Autowired WalletRepository wallets;
    @Autowired WalletTxRepository txs;
    @Autowired PendingTransferRepository transfers;
    @Autowired AgentRepository agents;
    @Autowired PinGuard pins;
    @Autowired WalletService walletService;

    @BeforeEach
    void freshSampleData() {
        transfers.deleteAll();
        txs.deleteAll();
        wallets.deleteAll();
        agents.deleteAll();
        for (String p : List.of("+233245100001", "+233245100002", "+233245100003")) pins.unlock(p);
        seeder.seed();
    }

    JsonNode call() throws Exception {
        return json.readTree(mvc.perform(post("/api/voice/calls").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"phone\":\"" + HERO_PHONE + "\"}"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
    }

    /** Answers the given step with its own stepId (what the phone does). */
    JsonNode press(JsonNode step, String digits, int expect) throws Exception {
        return press(step, digits, step.get("stepId").asInt(), expect);
    }

    JsonNode press(JsonNode step, String digits, int stepId, int expect) throws Exception {
        return json.readTree(mvc.perform(post("/api/voice/calls/" + step.get("callId").asText() + "/input")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"digits\":\"" + digits + "\",\"stepId\":" + stepId + "}"))
                .andExpect(status().is(expect)).andReturn().getResponse().getContentAsString());
    }

    JsonNode silence(JsonNode step, int expect) throws Exception {
        return json.readTree(mvc.perform(post("/api/voice/calls/" + step.get("callId").asText() + "/timeout")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"stepId\":" + step.get("stepId").asInt() + "}"))
                .andExpect(status().is(expect)).andReturn().getResponse().getContentAsString());
    }

    @Test
    void everyResponseHasANewStepIdEvenARepeat() throws Exception {
        JsonNode s = call();
        int first = s.get("stepId").asInt();
        assertThat(first).isPositive();
        JsonNode again = press(s, "*", 200);
        assertThat(again.get("state").asText()).isEqualTo("MAIN_MENU");
        assertThat(again.get("stepId").asInt()).isGreaterThan(first);
        JsonNode quiet = silence(again, 200);
        assertThat(quiet.get("stepId").asInt()).isGreaterThan(again.get("stepId").asInt());
    }

    @Test
    void aDoublePressAtTheReadBackIsNotAWrongPinTry() throws Exception {
        JsonNode rb = press(press(press(press(call(), "2", 200), HELPER_PHONE, 200), "30", 200), "*", 200);
        assertThat(rb.get("state").asText()).isEqualTo("SEND_READBACK");
        JsonNode pin = press(rb, "1", 200);
        assertThat(pin.get("state").asText()).isEqualTo("PIN");

        // The same "1" arrives again for the read-back it already answered
        JsonNode stale = press(rb, "1", 409);
        assertThat(stale.get("success").asBoolean()).isFalse();
        assertThat(stale.get("code").asText()).isEqualTo("STALE_STEP");

        // ...it was not taken as a 1-digit PIN: still 3 tries, and the right PIN sends
        assertThat(walletService.isLocked(HERO_PHONE)).isFalse();
        JsonNode done = press(pin, "1234", 200);
        assertThat(done.get("say").get(0).get("key").asText()).isEqualTo("send.done");
        assertThat(walletService.balance(HERO_PHONE)).isEqualByComparingTo("250");
    }

    @Test
    void aLateTimeoutAfterAKeyPressIsIgnored() throws Exception {
        JsonNode menu = call();
        JsonNode pin = press(menu, "1", 200);       // she pressed 1 just as the timer fired
        assertThat(silence(menu, 409).get("code").asText()).isEqualTo("STALE_STEP");
        // The call moved on normally and has no silences counted
        JsonNode bal = press(pin, "1234", 200);
        assertThat(bal.get("state").asText()).isEqualTo("BALANCE");
        assertThat(silence(bal, 200).get("state").asText()).isEqualTo("BALANCE"); // first silence: a repeat, not help
    }

    @Test
    void aStalePressMovesNoMoney() throws Exception {
        JsonNode pin = press(press(press(press(call(), "2", 200), HELPER_PHONE, 200), "30", 200), "1", 200);
        JsonNode done = press(pin, "1234", 200);
        assertThat(walletService.balance(HERO_PHONE)).isEqualByComparingTo("250");
        // The same PIN arrives twice (a retry after a slow response): no second payment
        assertThat(press(pin, "1234", 409).get("code").asText()).isEqualTo("STALE_STEP");
        assertThat(walletService.balance(HERO_PHONE)).isEqualByComparingTo("250");
        assertThat(done.get("state").asText()).isEqualTo("MAIN_MENU");
    }

    @Test
    void withoutAStepIdTheOldBehaviourStays() throws Exception {
        JsonNode s = call();
        JsonNode r = json.readTree(mvc.perform(post("/api/voice/calls/" + s.get("callId").asText() + "/input")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"digits\":\"*\"}"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        assertThat(r.get("state").asText()).isEqualTo("MAIN_MENU");
        mvc.perform(post("/api/voice/calls/" + s.get("callId").asText() + "/timeout")).andExpect(status().isOk());
    }
}
