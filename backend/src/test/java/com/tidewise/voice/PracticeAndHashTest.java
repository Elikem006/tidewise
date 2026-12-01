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

import java.util.ArrayList;
import java.util.List;

import static com.tidewise.wallet.WalletDemoSeeder.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** The stray # after an auto-sent entry (Joey's report), and first-call keypad practice. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class PracticeAndHashTest {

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

    JsonNode post_(String url, String body) throws Exception {
        var rb = post(url).contentType(MediaType.APPLICATION_JSON);
        if (body != null) rb = rb.content(body);
        return json.readTree(mvc.perform(rb).andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
    }

    JsonNode call(String phone) throws Exception {
        return post_("/api/voice/calls", "{\"phone\":\"" + phone + "\"}");
    }

    JsonNode press(JsonNode step, String digits) throws Exception {
        return post_("/api/voice/calls/" + step.get("callId").asText() + "/input", "{\"digits\":\"" + digits + "\"}");
    }

    JsonNode silence(JsonNode step) throws Exception {
        return post_("/api/voice/calls/" + step.get("callId").asText() + "/timeout", null);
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

    // ── the stray # ──

    @Test
    void aHashAfterAFullNumberIsIgnoredOnce() throws Exception {
        JsonNode amount = press(press(call(HERO_PHONE), "2"), HELPER_PHONE);   // 10 digits: sent at once
        JsonNode s = press(amount, "#");                                        // she presses hash as told
        assertThat(s.get("state").asText()).isEqualTo("SEND_AMOUNT");
        assertThat(s.get("say")).isEmpty();                                     // nothing new to say: just wait
        assertThat(s.get("input").get("finishOnKey").asText()).isEqualTo("#");
        JsonNode rb = press(s, "30");
        assertThat(rb.get("state").asText()).isEqualTo("SEND_READBACK");
    }

    @Test
    void aHashAfterTheBalancePinDoesNotCutTheBalanceOff() throws Exception {
        JsonNode bal = press(press(call(HERO_PHONE), "1"), "1234");   // 4 digits: sent at once
        JsonNode s = press(bal, "#");
        assertThat(s.get("state").asText()).isEqualTo("BALANCE");
        assertThat(s.get("say")).isEmpty();
        assertThat(press(s, "#").get("state").asText()).isEqualTo("MAIN_MENU");   // the next # is real
    }

    @Test
    void aHashSheTypedToFinishCountsAndTheNextHashIsReal() throws Exception {
        JsonNode amount = press(press(call(HERO_PHONE), "2"), HELPER_PHONE + "#");
        assertThat(amount.get("state").asText()).isEqualTo("SEND_AMOUNT");
        assertThat(press(amount, "#").get("state").asText()).isEqualTo("MAIN_MENU");
    }

    @Test
    void anyOtherKeyOrASilenceClearsIt() throws Exception {
        JsonNode amount = press(press(call(HERO_PHONE), "2"), HELPER_PHONE);
        silence(amount);
        assertThat(press(amount, "#").get("state").asText()).isEqualTo("MAIN_MENU");

        JsonNode again = press(press(call(HERO_PHONE), "2"), HELPER_PHONE);
        JsonNode rep = press(again, "*");
        assertThat(rep.get("state").asText()).isEqualTo("SEND_AMOUNT");
        assertThat(press(rep, "#").get("state").asText()).isEqualTo("MAIN_MENU");
    }

    @Test
    void aShortAmountNeedsTheHashAndIsNotAffected() throws Exception {
        JsonNode rb = press(press(press(call(HERO_PHONE), "2"), HELPER_PHONE), "30");   // 2 of 5 digits: the phone waits for #
        assertThat(rb.get("state").asText()).isEqualTo("SEND_READBACK");
        assertThat(keys(press(rb, "#"))).containsExactly("send.cancelled", "main.menu");
    }

    // ── keypad practice ──

    JsonNode firstCallAfterLanguage() throws Exception {
        JsonNode s = call(PARTIAL_PHONE);           // Issahaku has never chosen a language
        assertThat(s.get("state").asText()).isEqualTo("LANGUAGE_FIRST");
        return press(s, "1");
    }

    @Test
    void theFirstCallOffersPracticeAndSilenceSkipsIt() throws Exception {
        JsonNode offer = firstCallAfterLanguage();
        assertThat(offer.get("state").asText()).isEqualTo("PRACTICE_OFFER");
        assertThat(text(offer)).isEqualTo("To practise the keypad first, press any key. To skip, just wait.");
        assertThat(offer.get("input").get("timeoutSec").asInt()).isEqualTo(15);
        JsonNode menu = silence(offer);
        assertThat(menu.get("state").asText()).isEqualTo("MAIN_MENU");
        assertThat(keys(menu)).containsExactly("main.welcome", "main.keys", "main.menu");
        // only once: the next call goes straight to the menu
        assertThat(call(PARTIAL_PHONE).get("state").asText()).isEqualTo("MAIN_MENU");
    }

    @Test
    void theWholePracticeStarZeroAndHashAreLessonKeys() throws Exception {
        JsonNode s = press(firstCallAfterLanguage(), "7");        // any key starts it
        assertThat(s.get("state").asText()).isEqualTo("PRACTICE");
        assertThat(keys(s)).containsExactly("practice.intro", "practice.5");
        assertThat(text(s)).startsWith("Practice only, no money moves. Never type your PIN here.");

        s = press(s, "5");
        assertThat(keys(s)).containsExactly("practice.good", "practice.2");
        s = press(press(s, "2"), "1");
        assertThat(keys(s)).containsExactly("practice.good", "practice.0");
        s = press(s, "0");                                         // not help
        assertThat(keys(s)).containsExactly("practice.good", "practice.star");
        s = press(s, "*");                                         // not repeat
        assertThat(keys(s)).containsExactly("practice.good", "practice.hash");
        s = press(s, "#");                                         // not back
        assertThat(s.get("state").asText()).isEqualTo("MAIN_MENU");
        // the key hint isn't said twice: practice.done just said it
        assertThat(keys(s)).containsExactly("practice.good", "practice.done", "main.welcome", "main.menu");
        assertThat(text(s)).startsWith("Good. Practice complete. Star repeats, 0 is help, and hash goes back. Welcome to TideWise, Issahaku.");
    }

    @Test
    void fiveOnTheMainMenuPractisesAgainAndEndsBackAtTheMenu() throws Exception {
        JsonNode menu = silence(press(call(PARTIAL_PHONE), "1"));      // language, then skip practice
        assertThat(menu.get("state").asText()).isEqualTo("MAIN_MENU");
        JsonNode s = press(menu, "5");
        assertThat(keys(s)).containsExactly("practice.intro", "practice.5");
        for (String k : List.of("5", "2", "1", "0", "*")) s = press(s, k);
        assertThat(s.get("state").asText()).isEqualTo("PRACTICE");
        s = press(s, "#");
        assertThat(keys(s)).containsExactly("practice.good", "practice.done", "main.welcome", "main.menu");
        assertThat(s.get("state").asText()).isEqualTo("MAIN_MENU");
    }

    @Test
    void aWrongKeyIsNamedAndThreeMoveOn() throws Exception {
        JsonNode s = press(firstCallAfterLanguage(), "1");
        JsonNode w = press(s, "8");
        assertThat(keys(w)).containsExactly("practice.wrong", "practice.5");
        assertThat(text(w)).startsWith("That is 8. Try again.");
        assertThat(text(press(s, "*"))).startsWith("That is star. Try again.");
        JsonNode next = press(s, "#");
        assertThat(keys(next)).containsExactly("practice.later", "practice.2");
    }

    @Test
    void aSilenceInALessonRepeatsItAndASecondSkipsToTheMenu() throws Exception {
        JsonNode s = press(firstCallAfterLanguage(), "1");
        JsonNode first = silence(s);
        assertThat(keys(first)).containsExactly("practice.5");
        JsonNode second = silence(s);
        assertThat(second.get("state").asText()).isEqualTo("MAIN_MENU");
        assertThat(second.get("end").asBoolean()).isFalse();
    }

    @Test
    void practiceNeverTouchesMoneyOrThePin() throws Exception {
        JsonNode s = press(firstCallAfterLanguage(), "1");
        for (String k : List.of("5", "2", "1", "0", "*", "#")) {
            assertThat(s.get("input").get("secret").asBoolean()).isFalse();
            s = press(s, k);
        }
        assertThat(walletService.balance(PARTIAL_PHONE)).isEqualByComparingTo("150");
        assertThat(walletService.isLocked(PARTIAL_PHONE)).isFalse();
    }

    @Test
    void theHeroAlreadyChoseSoTheStageDemoHasNoPractice() throws Exception {
        assertThat(call(HERO_PHONE).get("state").asText()).isEqualTo("MAIN_MENU");
    }

    @Test
    void theDemoConsoleCanGiveAnyTesterAFreshFirstCall() throws Exception {
        JsonNode r = post_("/api/demo/wallets/" + HERO_PHONE + "/first-call", null);
        assertThat(r.get("ok").asBoolean()).isTrue();
        JsonNode s = call(HERO_PHONE);
        assertThat(s.get("state").asText()).isEqualTo("LANGUAGE_FIRST");
        assertThat(press(s, "1").get("state").asText()).isEqualTo("PRACTICE_OFFER");
        assertThat(walletService.balance(HERO_PHONE)).isEqualByComparingTo("280");   // money untouched
        mvc.perform(post("/api/demo/wallets/0249999999/first-call")).andExpect(status().isNotFound());
    }
}
