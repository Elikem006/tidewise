package com.tidewise.voice;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.tidewise.common.RateLimiter;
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
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Data-sharing consent (docs/VOICE.md "Data sharing"): off by default, asked once after her first send, a yes needs her
 * PIN, silence or a no never shares anything, and main menu 8 stops it without a PIN. Only the choice is stored.
 */
@SpringBootTest(properties = "tidewise.voice.data-offer=true")
@AutoConfigureMockMvc
@ActiveProfiles("test")
class ConsentFlowTest {

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired WalletDemoSeeder seeder;
    @Autowired WalletRepository wallets;
    @Autowired WalletTxRepository txs;
    @Autowired PendingTransferRepository transfers;
    @Autowired AgentRepository agents;
    @Autowired ConsentEventRepository consents;
    @Autowired PinGuard pins;
    @Autowired RateLimiter limiter;
    @Autowired CallStore callStore;
    @Autowired WalletService walletService;

    /** Every response body this test saw, to check no PIN digits ever come back. */
    final List<String> bodies = new ArrayList<>();

    @BeforeEach
    void freshSampleData() {
        consents.deleteAll();
        transfers.deleteAll();
        txs.deleteAll();
        wallets.deleteAll();
        agents.deleteAll();
        for (String p : List.of("+233245100001", "+233245100002", "+233245100003")) {
            pins.unlock(p);
            limiter.reset("flash:" + p);
        }
        callStore.clearAll();
        seeder.seed();
    }

    JsonNode http(org.springframework.test.web.servlet.RequestBuilder rb) throws Exception {
        String body = mvc.perform(rb).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        bodies.add(body);
        return json.readTree(body);
    }

    JsonNode call(String phone) throws Exception {
        return http(post("/api/voice/calls").contentType(MediaType.APPLICATION_JSON).content("{\"phone\":\"" + phone + "\"}"));
    }

    JsonNode press(JsonNode step, String digits) throws Exception {
        return http(post("/api/voice/calls/" + step.get("callId").asText() + "/input").contentType(MediaType.APPLICATION_JSON)
                .content("{\"digits\":\"" + digits + "\"}"));
    }

    JsonNode silence(JsonNode step) throws Exception {
        return http(post("/api/voice/calls/" + step.get("callId").asText() + "/timeout"));
    }

    /** From the main menu: send 30 cedis to Rabi, with the read-back and her PIN. */
    JsonNode sendThirty(JsonNode menu) throws Exception {
        return press(press(press(press(press(menu, "2"), HELPER_PHONE), "30"), "1"), "1234");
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

    ConsentEvent.Level level() {
        return walletService.dataConsent(HERO_PHONE);
    }

    @Test
    void herFirstSendIsFollowedByTheQuestionNotTheMenu() throws Exception {
        JsonNode s = sendThirty(call(HERO_PHONE));
        assertThat(keys(s)).containsExactly("send.done", "data.offer");
        assertThat(s.get("state").asText()).isEqualTo("DATA_OFFER");
        assertThat(text(s)).endsWith("Would you like to help train TideWise's Dagbani voice and language models? Press 1 to hear more, or 2 for no.");
        assertThat(walletService.balance(HERO_PHONE)).isEqualByComparingTo("250");   // the money moved as usual
        assertThat(keys(press(s, "0"))).startsWith("help.data");                     // 0 is help, as on every menu
        assertThat(level()).isEqualTo(ConsentEvent.Level.NONE);
    }

    @Test
    void aYesNeedsHerPinAndAWrongPinSavesNothing() throws Exception {
        JsonNode detail = press(sendThirty(call(HERO_PHONE)), "1");
        assertThat(detail.get("state").asText()).isEqualTo("DATA_DETAIL");
        assertThat(keys(detail)).containsExactly("data.detail", "data.choice");

        JsonNode pin = press(detail, "1");                                   // both: key presses and practice recordings
        assertThat(pin.get("state").asText()).isEqualTo("PIN");
        assertThat(pin.get("input").get("secret").asBoolean()).isTrue();
        assertThat(keys(pin)).containsExactly("pin.enter_consent");

        JsonNode wrong = press(pin, "9999");
        assertThat(text(wrong)).startsWith("That PIN is not right, you have 2 tries left.");
        assertThat(level()).isEqualTo(ConsentEvent.Level.NONE);              // a wrong PIN never means yes

        JsonNode saved = press(wrong, "1234");
        assertThat(text(saved)).startsWith("Saved, you are sharing key presses and practice recordings. To stop at any time, press 8 on the main menu.");
        assertThat(saved.get("state").asText()).isEqualTo("MAIN_MENU");
        assertThat(level()).isEqualTo(ConsentEvent.Level.VOICE);

        ConsentEvent e = consents.findFirstByPhoneOrderByIdDesc("+233245100001").orElseThrow();
        assertThat(e.getScriptVersion()).isEqualTo(WalletService.CONSENT_SCRIPT);
        assertThat(e.getLang()).isEqualTo("en");
        assertThat(e.getChannel()).isEqualTo("voice");

        JsonNode panel = http(get("/api/demo/consents"));
        assertThat(panel.size()).isEqualTo(1);
        assertThat(panel.get(0).get("phone").asText()).isEqualTo(HERO_PHONE);
        assertThat(panel.get(0).get("firstName").asText()).isEqualTo("Zuweira");
        assertThat(panel.get(0).get("level").asText()).isEqualTo("VOICE");
        assertThat(panel.get(0).get("purposes").asText()).isEqualTo("SERVICE_IMPROVEMENT,MODEL_TRAINING,SPEECH_RECORDINGS");
        assertThat(String.join("\n", bodies)).doesNotContain("1234").doesNotContain("9999");   // the PIN never comes back
    }

    @Test
    void keyPressesOnlyIsTheSecondChoice() throws Exception {
        JsonNode saved = press(press(press(sendThirty(call(HERO_PHONE)), "1"), "2"), "1234");
        assertThat(text(saved)).startsWith("Saved, you are sharing key presses only.");
        assertThat(level()).isEqualTo(ConsentEvent.Level.USAGE);
    }

    @Test
    void aNoIsRecordedAndSheIsNeverAskedAgain() throws Exception {
        JsonNode no = press(sendThirty(call(HERO_PHONE)), "2");
        assertThat(text(no)).startsWith("No problem, nothing is shared. If you change your mind, press 8 on the main menu.");
        assertThat(no.get("state").asText()).isEqualTo("MAIN_MENU");
        assertThat(consents.findFirstByPhoneOrderByIdDesc("+233245100001").orElseThrow().getLevel()).isEqualTo(ConsentEvent.Level.NONE);

        JsonNode next = sendThirty(call(HERO_PHONE));
        assertThat(keys(next)).containsExactly("send.done", "main.menu");
    }

    @Test
    void hashOrThreeAreANoToo() throws Exception {
        JsonNode offer = sendThirty(call(HERO_PHONE));
        JsonNode quiet = press(offer, "#");            // the "then press hash" after her auto-sent PIN: ignored once
        assertThat(keys(quiet)).isEmpty();
        assertThat(keys(press(quiet, "#"))).startsWith("data.declined");   // a real # alone: no
        consents.deleteAll();
        wallets.findByPhone("+233245100001").ifPresent(w -> { w.setDataOffers(0); wallets.save(w); });
        assertThat(keys(press(press(sendThirty(call(HERO_PHONE)), "1"), "3"))).startsWith("data.declined");
        assertThat(level()).isEqualTo(ConsentEvent.Level.NONE);
    }

    @Test
    void hashAtTheConsentPinSavesNothing() throws Exception {
        JsonNode back = press(press(press(sendThirty(call(HERO_PHONE)), "1"), "1"), "#");
        assertThat(keys(back)).startsWith("data.declined");
        assertThat(consents.existsByPhone("+233245100001")).isFalse();
    }

    @Test
    void silenceIsNeverAYesAndTheQuestionComesAtMostTwice() throws Exception {
        JsonNode offer = sendThirty(call(HERO_PHONE));
        JsonNode again = silence(offer);
        assertThat(keys(again)).containsExactly("data.offer");               // first silence: the question again
        JsonNode menu = silence(again);
        assertThat(menu.get("state").asText()).isEqualTo("MAIN_MENU");       // second: back to the menu, nothing shared
        assertThat(menu.get("end").asBoolean()).isFalse();
        assertThat(consents.existsByPhone("+233245100001")).isFalse();

        JsonNode second = sendThirty(call(HERO_PHONE));                      // a later call: asked once more
        assertThat(keys(second)).containsExactly("send.done", "data.offer");
        silence(silence(second));

        JsonNode third = sendThirty(call(HERO_PHONE));                       // never a third time
        assertThat(keys(third)).containsExactly("send.done", "main.menu");
        assertThat(level()).isEqualTo(ConsentEvent.Level.NONE);
    }

    @Test
    void onlyOncePerCall() throws Exception {
        JsonNode menu = silence(silence(sendThirty(call(HERO_PHONE))));      // not answered
        assertThat(keys(sendThirty(menu))).containsExactly("send.done", "main.menu");   // same call, second send: not again
    }

    @Test
    void menuEightShowsTheChoiceAndStopsItWithoutAPin() throws Exception {
        press(press(press(sendThirty(call(HERO_PHONE)), "1"), "2"), "1234");   // key presses only

        JsonNode settings = press(call(HERO_PHONE), "8");
        assertThat(settings.get("state").asText()).isEqualTo("DATA_SETTINGS");
        assertThat(text(settings)).isEqualTo("You are sharing key presses only. Press 1 to stop and delete what you shared, or hash for the main menu.");
        JsonNode stopped = press(settings, "1");                               // no PIN asked
        assertThat(text(stopped)).startsWith("Stopped, nothing more is shared. What you shared will be deleted and never used.");
        assertThat(level()).isEqualTo(ConsentEvent.Level.NONE);

        JsonNode off = press(call(HERO_PHONE), "8");
        assertThat(text(off)).isEqualTo("You are not sharing anything. Press 1 to hear about sharing, or hash for the main menu.");
        assertThat(keys(press(off, "1"))).containsExactly("data.detail", "data.choice");   // she can opt in again herself
        assertThat(keys(press(press(call(HERO_PHONE), "8"), "#"))).containsExactly("main.menu");
    }

    @Test
    void neverOnAFirstCall() throws Exception {
        // Issahaku's first call: language, practice (skipped by silence), then a send
        JsonNode menu = silence(press(call(PARTIAL_PHONE), "1"));
        assertThat(menu.get("state").asText()).isEqualTo("MAIN_MENU");
        JsonNode sent = sendThirtyFrom(menu);
        assertThat(keys(sent)).containsExactly("send.done", "main.menu");
        assertThat(keys(sendThirtyFrom(call(PARTIAL_PHONE)))).containsExactly("send.done", "data.offer");   // his next call
    }

    JsonNode sendThirtyFrom(JsonNode menu) throws Exception {
        return press(press(press(press(press(menu, "2"), HERO_PHONE), "30"), "1"), "1234");
    }

    @Test
    void neverOnACallWeRang() throws Exception {
        http(post("/api/voice/flash").contentType(MediaType.APPLICATION_JSON).content("{\"phone\":\"" + HERO_PHONE + "\"}"));
        JsonNode ring = http(get("/api/demo/phones/" + HERO_PHONE + "/incoming"));
        JsonNode menu = http(post("/api/voice/calls/" + ring.get("callId").asText() + "/answer"));
        assertThat(keys(sendThirty(menu))).containsExactly("send.done", "main.menu");
    }

    /** What a future model-training job may use: only what her latest choice covers. */
    @Test
    void trainingUsesOnlyWhatHerLatestChoiceCovers() throws Exception {
        // never asked: nothing
        assertThat(walletService.mayUseForTraining(HERO_PHONE, WalletService.TrainingData.USAGE)).isFalse();

        // key presses only: usage data may train models, her recordings may not
        press(press(press(sendThirty(call(HERO_PHONE)), "1"), "2"), "1234");
        assertThat(walletService.mayUseForTraining(HERO_PHONE, WalletService.TrainingData.USAGE)).isTrue();
        assertThat(walletService.mayUseForTraining(HERO_PHONE, WalletService.TrainingData.VOICE)).isFalse();
        ConsentEvent usage = consents.findFirstByPhoneOrderByIdDesc("+233245100001").orElseThrow();
        assertThat(usage.getPurposes()).isEqualTo("SERVICE_IMPROVEMENT,MODEL_TRAINING");
        assertThat(usage.getScriptVersion()).isEqualTo("data-v2");

        // she stops (menu 8, then 1): nothing may be used any more, whatever she agreed to before
        press(press(call(HERO_PHONE), "8"), "1");
        assertThat(walletService.mayUseForTraining(HERO_PHONE, WalletService.TrainingData.USAGE)).isFalse();
        assertThat(walletService.mayUseForTraining(HERO_PHONE, WalletService.TrainingData.VOICE)).isFalse();
        assertThat(consents.findFirstByPhoneOrderByIdDesc("+233245100001").orElseThrow().getPurposes()).isEmpty();

        // later she opts in to both herself (menu 8, 1 to hear about it, 1 both, her PIN): recordings too
        press(press(press(press(call(HERO_PHONE), "8"), "1"), "1"), "1234");
        assertThat(walletService.mayUseForTraining(HERO_PHONE, WalletService.TrainingData.USAGE)).isTrue();
        assertThat(walletService.mayUseForTraining(HERO_PHONE, WalletService.TrainingData.VOICE)).isTrue();
        // every choice stays in the log (append-only); only the latest counts
        assertThat(consents.findAllByOrderByIdAsc()).hasSize(3);
        // someone without a wallet, or a bad number: no
        assertThat(walletService.mayUseForTraining("0249999999", WalletService.TrainingData.USAGE)).isFalse();
        assertThat(walletService.mayUseForTraining("not a number", WalletService.TrainingData.USAGE)).isFalse();
    }

    @Test
    void theFirstCallResetAlsoResetsTheQuestion() throws Exception {
        press(sendThirty(call(HERO_PHONE)), "2");                              // she said no
        http(post("/api/demo/wallets/" + HERO_PHONE + "/first-call"));
        assertThat(consents.existsByPhone("+233245100001")).isFalse();
        assertThat(walletService.shouldOfferData(HERO_PHONE)).isTrue();
    }
}
