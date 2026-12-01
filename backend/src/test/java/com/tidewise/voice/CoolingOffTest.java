package com.tidewise.voice;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.tidewise.domain.SmsMessage;
import com.tidewise.repo.SmsMessageRepository;
import com.tidewise.wallet.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

import static com.tidewise.wallet.WalletDemoSeeder.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Sends over the threshold (200) wait 2 minutes, during which she can cancel; the receiver gets them after. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class CoolingOffTest {

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired WalletDemoSeeder seeder;
    @Autowired WalletRepository wallets;
    @Autowired WalletTxRepository txs;
    @Autowired PendingTransferRepository transfers;
    @Autowired AgentRepository agents;
    @Autowired PinGuard pins;
    @Autowired WalletService walletService;
    @Autowired TransferReleaser releaser;
    @Autowired SmsMessageRepository sms;

    long smsMark;

    @BeforeEach
    void freshSampleData() {
        transfers.deleteAll();
        txs.deleteAll();
        wallets.deleteAll();
        agents.deleteAll();
        for (String p : List.of("+233245100001", "+233245100002", "+233245100003")) pins.unlock(p);
        seeder.seed();
        smsMark = sms.findAll().stream().mapToLong(SmsMessage::getId).max().orElse(0);
    }

    // ── helpers ──

    JsonNode post_(String url, String body, int expect) throws Exception {
        var rb = post(url).contentType(MediaType.APPLICATION_JSON);
        if (body != null) rb = rb.content(body);
        return json.readTree(mvc.perform(rb).andExpect(status().is(expect)).andReturn().getResponse().getContentAsString());
    }

    JsonNode call() throws Exception {
        return post_("/api/voice/calls", "{\"phone\":\"" + HERO_PHONE + "\"}", 200);
    }

    JsonNode press(JsonNode step, String digits) throws Exception {
        return post_("/api/voice/calls/" + step.get("callId").asText() + "/input", "{\"digits\":\"" + digits + "\"}", 200);
    }

    /** Hero sends {@code amount} to Rabi through the call: number, amount, read-back 1, PIN. */
    JsonNode sendToRabi(String amount) throws Exception {
        return press(press(press(press(press(call(), "2"), HELPER_PHONE), amount), "1"), "1234");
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

    List<SmsMessage> newSms(String e164, String kind) {
        return sms.findTop20ByToOrderByIdDesc(e164).stream()
                .filter(m -> m.getId() > smsMark && m.getKind().equals(kind)).toList();
    }

    void makeDue() {
        transfers.findAll().forEach(p -> {
            p.setReleaseAt(Instant.now().minusSeconds(1));
            transfers.save(p);
        });
    }

    // ── tests ──

    @Test
    void theReadBackUsesTheFullName() throws Exception {
        JsonNode rb = press(press(press(call(), "2"), HELPER_PHONE), "30");
        assertThat(text(rb)).isEqualTo("You are sending 30 cedis to Rabi Abdulai. Press 1 to confirm, or 2 to cancel.");
    }

    @Test
    void atTheThresholdItSendsStraightAway() throws Exception {
        JsonNode s = sendToRabi("200");
        assertThat(keys(s)).containsExactly("send.done", "main.menu");
        assertThat(text(s)).startsWith("Sent 200 cedis to Rabi Abdulai. Your balance is 80 cedis.");
        assertThat(walletService.balance(HELPER_PHONE)).isEqualByComparingTo("260");
        assertThat(walletService.held(HERO_PHONE)).isEmpty();
    }

    @Test
    void overTheThresholdItWaitsAndTheReceiverGetsNothingYet() throws Exception {
        JsonNode s = sendToRabi("201");
        assertThat(s.get("state").asText()).isEqualTo("SEND_HELD");
        assertThat(text(s)).isEqualTo("201 cedis will go to Rabi Abdulai in 2 minutes. Press 2 now to cancel, or hash to finish.");
        assertThat(walletService.balance(HERO_PHONE)).isEqualByComparingTo("79");
        assertThat(walletService.balance(HELPER_PHONE)).isEqualByComparingTo("60");
        assertThat(newSms("+233245100001", "WALLET_HELD").get(0).getBody())
                .startsWith("TideWise: GHS201 to Rabi at Kalpohin, Tamale will be sent at ").contains("press 4");
        assertThat(newSms("+233245100003", "WALLET_RECEIVED")).isEmpty();
        // the trusted helper hears now, while there is still time
        assertThat(newSms("+233245100003", "WALLET_ALERT")).hasSize(1);

        assertThat(keys(press(s, "0"))).containsExactly("help.held", "send.held");
        JsonNode menu = press(s, "#");
        assertThat(menu.get("state").asText()).isEqualTo("MAIN_MENU");
    }

    @Test
    void itIsReleasedWhenTheWaitIsOverAndOnlyOnce() throws Exception {
        sendToRabi("201");
        assertThat(releaser.releaseDue()).isZero();           // not due yet
        makeDue();
        assertThat(releaser.releaseDue()).isEqualTo(1);
        assertThat(walletService.balance(HELPER_PHONE)).isEqualByComparingTo("261");
        assertThat(walletService.balance(HERO_PHONE)).isEqualByComparingTo("79");
        assertThat(newSms("+233245100003", "WALLET_RECEIVED")).hasSize(1);
        assertThat(newSms("+233245100001", "WALLET_SENT")).hasSize(1);

        assertThat(releaser.releaseDue()).isZero();
        Long id = transfers.findAll().get(0).getId();
        assertThat(walletService.release(id)).isFalse();
        assertThat(walletService.balance(HELPER_PHONE)).isEqualByComparingTo("261");
        // and it can't be cancelled any more
        assertThat(walletService.cancelHeld(HERO_PHONE, id)).isNull();
        // history now tells it as sent
        assertThat(walletService.history(HERO_PHONE, 1).get(0).type()).isEqualTo("SEND_OUT");
    }

    @Test
    void pressing2RightAwayCancelsAndReturnsTheMoney() throws Exception {
        JsonNode s = press(sendToRabi("201"), "2");
        assertThat(keys(s)).containsExactly("send.held_cancelled", "main.menu");
        assertThat(text(s)).startsWith("Cancelled, 201 cedis is back in your wallet. Your balance is 280 cedis.");
        assertThat(walletService.balance(HERO_PHONE)).isEqualByComparingTo("280");
        assertThat(walletService.balance(HELPER_PHONE)).isEqualByComparingTo("60");
        assertThat(newSms("+233245100001", "WALLET_HELD_CANCELLED")).hasSize(1);
        makeDue();
        assertThat(releaser.releaseDue()).isZero();
        assertThat(walletService.balance(HELPER_PHONE)).isEqualByComparingTo("60");
    }

    @Test
    void aLaterCallOffers4ToCancelWithoutAPin() throws Exception {
        JsonNode held = sendToRabi("201");
        post_("/api/voice/calls/" + held.get("callId").asText() + "/hangup", null, 200);

        JsonNode s = call();
        // Before her PIN: only THAT there is news, and the cancel key; never who or how much
        assertThat(keys(s)).containsExactly("main.welcome", "main.keys", "main.news", "main.menu", "main.cancel_held");
        assertThat(text(s)).contains("Press 4 to cancel the payment that is waiting.").doesNotContain("Rabi").doesNotContain("201");
        // * repeats the menu WITH the cancel key (review #10)
        assertThat(keys(press(s, "*"))).containsExactly("main.menu", "main.cancel_held");
        JsonNode done = press(s, "4");
        assertThat(keys(done)).containsExactly("send.held_cancelled", "main.menu");
        assertThat(walletService.balance(HERO_PHONE)).isEqualByComparingTo("280");
        // nothing waiting now: 4 is just a wrong key again
        assertThat(keys(press(done, "4"))).containsExactly("common.invalid", "main.menu");
    }

    @Test
    void theBalanceAndHistoryTellHerWhatIsWaiting() throws Exception {
        sendToRabi("201");
        JsonNode bal = press(press(call(), "1"), "1234");
        assertThat(keys(bal)).containsExactly("balance.held", "balance.say");
        assertThat(text(bal)).startsWith("201 cedis is waiting to be sent to Rabi Abdulai. Your balance is 79 cedis.");

        JsonNode hist = press(bal, "9");
        assertThat(text(hist)).contains("201 cedis to Rabi at Kalpohin, Tamale, waiting to be sent.");

        press(press(hist, "#"), "4");   // cancel
        JsonNode after = press(press(bal, "#"), "9");
        assertThat(text(after)).contains("201 cedis came back to your wallet. 201 cedis to Rabi at Kalpohin, Tamale, cancelled.");
    }

    @Test
    void aHeldSendCountsAgainstTheDailyLimitUntilCancelled() {
        WalletService.Outcome o = walletService.send(HERO_PHONE, HELPER_PHONE, new BigDecimal("201"), "1234");
        assertThat(o.held()).isTrue();
        assertThat(walletService.remainingToday(HERO_PHONE)).isEqualByComparingTo("299");
        walletService.cancelHeld(HERO_PHONE, o.transferId());
        assertThat(walletService.remainingToday(HERO_PHONE)).isEqualByComparingTo("500");
    }

    @Test
    void onlyTheSenderCanCancel() {
        WalletService.Outcome o = walletService.send(HERO_PHONE, HELPER_PHONE, new BigDecimal("201"), "1234");
        assertThat(walletService.cancelHeld(HELPER_PHONE, o.transferId())).isNull();
        assertThat(walletService.held(HERO_PHONE)).hasSize(1);
    }

    @Test
    void aCashOutNeverWaits() {
        long kofi = agents.findAllByOrderByIdAsc().get(0).getId();
        WalletService.Outcome o = walletService.cashOut(HERO_PHONE, kofi, new BigDecimal("250"), "1234");
        assertThat(o.ok()).isTrue();
        assertThat(o.held()).isFalse();
        assertThat(walletService.balance(HERO_PHONE)).isEqualByComparingTo("30");
    }

    @Test
    void theDemoConsoleCanReleaseNow() throws Exception {
        sendToRabi("201");
        JsonNode r = post_("/api/demo/wallets/" + HERO_PHONE + "/release-held", null, 200);
        assertThat(r.get("released").asInt()).isEqualTo(1);
        assertThat(walletService.balance(HELPER_PHONE)).isEqualByComparingTo("261");
        post_("/api/demo/wallets/0249999999/release-held", null, 404);
    }
}
