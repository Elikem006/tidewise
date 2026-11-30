package com.tidewise.wallet;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.tidewise.common.ApiException;
import com.tidewise.common.TideWiseProperties;
import com.tidewise.domain.SmsMessage;
import com.tidewise.repo.SmsMessageRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.util.List;

import static com.tidewise.wallet.WalletDemoSeeder.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** The simulated wallet: money only moves with a correct PIN, funds and limit are checked after it, receipts follow. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class WalletServiceTest {

    static final String PIN = "1234";

    @Autowired WalletService service;
    @Autowired WalletDemoSeeder seeder;
    @Autowired WalletRepository wallets;
    @Autowired WalletTxRepository txs;
    @Autowired PendingTransferRepository transfers;
    @Autowired AgentRepository agents;
    @Autowired PinGuard pins;
    @Autowired SmsMessageRepository sms;
    @Autowired TransactionTemplate tx;
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;

    long kofi;
    long smsMark;

    @BeforeEach
    void freshSampleData() {
        transfers.deleteAll();
        txs.deleteAll();
        wallets.deleteAll();
        agents.deleteAll();
        for (String p : List.of("+233245100001", "+233245100002", "+233245100003")) pins.unlock(p);
        assertThat(seeder.seed()).isTrue();
        kofi = agents.findAllByOrderByIdAsc().get(0).getId();
        smsMark = sms.findAll().stream().mapToLong(SmsMessage::getId).max().orElse(0);
    }

    List<SmsMessage> newSms(String e164, String kind) {
        return sms.findTop20ByToOrderByIdDesc(e164).stream()
                .filter(m -> m.getId() > smsMark && m.getKind().equals(kind)).toList();
    }

    static BigDecimal ghs(String v) { return new BigDecimal(v).setScale(2); }

    @Test
    void theStageCashOutEndsOn230Cedis() {
        assertThat(service.balance(HERO_PHONE)).isEqualTo(ghs("280"));

        WalletService.Outcome o = service.cashOut(HERO_PHONE, kofi, new BigDecimal("50"), PIN);

        assertThat(o.status()).isEqualTo(WalletService.Status.OK);
        assertThat(o.balanceAfter()).isEqualTo(ghs("230"));
        assertThat(o.counterparty()).isEqualTo("Kofi at Aboabo Market");
        assertThat(service.balance(HERO_PHONE)).isEqualTo(ghs("230"));
        List<SmsMessage> receipt = newSms("+233245100001", "WALLET_CASHOUT");
        assertThat(receipt).hasSize(1);
        assertThat(receipt.get(0).getBody()).startsWith("TideWise: You withdrew GHS50 at Kofi at Aboabo Market, ")
                .contains("Notes 1x50.")
                .contains("Balance GHS230. Ref " + o.receipt()).doesNotContain(PIN);
        // 50 is below the alert threshold: her daughter is not texted
        assertThat(newSms("+233245100003", "WALLET_ALERT")).isEmpty();
    }

    @Test
    void sendMovesMoneyBothWaysUnderOneReceipt() {
        WalletService.Outcome o = service.send(HERO_PHONE, HELPER_PHONE, new BigDecimal("30"), PIN);

        assertThat(o.ok()).isTrue();
        assertThat(o.counterparty()).isEqualTo("Rabi at Kalpohin, Tamale");
        assertThat(service.balance(HERO_PHONE)).isEqualTo(ghs("250"));
        assertThat(service.balance(HELPER_PHONE)).isEqualTo(ghs("90"));

        WalletService.TxView out = service.history(HERO_PHONE, 3).get(0);
        WalletService.TxView in = service.history(HELPER_PHONE, 3).get(0);
        assertThat(out.type()).isEqualTo("SEND_OUT");
        assertThat(out.balanceAfter()).isEqualTo(ghs("250"));
        assertThat(in.type()).isEqualTo("SEND_IN");
        assertThat(in.counterparty()).isEqualTo("Zuweira at Aboabo, Tamale");
        assertThat(in.receipt()).isEqualTo(out.receipt()).isEqualTo(o.receipt());

        assertThat(newSms("+233245100001", "WALLET_SENT").get(0).getBody())
                .startsWith("TideWise: You sent GHS30 to Rabi at Kalpohin, Tamale on ").contains("Balance GHS250");
        assertThat(newSms("+233245100003", "WALLET_RECEIVED").get(0).getBody())
                .startsWith("TideWise: You received GHS30 from Zuweira at Aboabo, Tamale on ").contains("Balance GHS90");
    }

    @Test
    void historyIsNewestFirstAndIncludesTheSampleSend() {
        List<WalletService.TxView> h = service.history(HERO_PHONE, 3);
        assertThat(h).extracting(WalletService.TxView::type).containsExactly("SEND_OUT", "DEPOSIT");
        assertThat(h.get(0).counterparty()).isEqualTo("Issahaku at Lamashegu, Tamale");
        assertThat(service.balance(PARTIAL_PHONE)).isEqualTo(ghs("150"));
    }

    @Test
    void wrongPinMovesNothingAndThreeWrongPinsLock() {
        WalletService.Outcome first = service.send(HERO_PHONE, HELPER_PHONE, new BigDecimal("10"), "0000");
        assertThat(first.status()).isEqualTo(WalletService.Status.WRONG_PIN);
        assertThat(first.attemptsLeft()).isEqualTo(2);
        assertThat(service.cashOut(HERO_PHONE, kofi, new BigDecimal("10"), "12").attemptsLeft()).isEqualTo(1);
        assertThat(service.send(HERO_PHONE, HELPER_PHONE, new BigDecimal("10"), null).status())
                .isEqualTo(WalletService.Status.PIN_LOCKED);

        // Locked: even the right PIN is refused
        assertThat(service.cashOut(HERO_PHONE, kofi, new BigDecimal("10"), PIN).status())
                .isEqualTo(WalletService.Status.PIN_LOCKED);
        assertThat(service.isLocked(HERO_PHONE)).isTrue();
        assertThat(service.balance(HERO_PHONE)).isEqualTo(ghs("280"));
        assertThat(service.balance(HELPER_PHONE)).isEqualTo(ghs("60"));
        assertThat(newSms("+233245100001", "WALLET_SENT")).isEmpty();
        assertThat(newSms("+233245100001", "WALLET_CASHOUT")).isEmpty();
        // Someone else's wallet is not affected by her lock
        assertThat(service.isLocked(HELPER_PHONE)).isFalse();
    }

    @Test
    void aRightPinResetsTheWrongPinCount() {
        service.send(HERO_PHONE, HELPER_PHONE, new BigDecimal("1"), "9999");
        service.send(HERO_PHONE, HELPER_PHONE, new BigDecimal("1"), "9999");
        assertThat(service.send(HERO_PHONE, HELPER_PHONE, new BigDecimal("1"), PIN).ok()).isTrue();
        assertThat(service.send(HERO_PHONE, HELPER_PHONE, new BigDecimal("1"), "9999").attemptsLeft()).isEqualTo(2);
    }

    @Test
    void fundsAreOnlyCheckedAfterTheRightPin() {
        // Rabi has 60: a wrong PIN must not reveal that 100 is more than she has
        assertThat(service.send(HELPER_PHONE, HERO_PHONE, new BigDecimal("100"), "0000").status())
                .isEqualTo(WalletService.Status.WRONG_PIN);
        assertThat(service.send(HELPER_PHONE, HERO_PHONE, new BigDecimal("100"), PIN).status())
                .isEqualTo(WalletService.Status.INSUFFICIENT_FUNDS);
        assertThat(service.cashOut(HELPER_PHONE, kofi, new BigDecimal("61"), PIN).status())
                .isEqualTo(WalletService.Status.INSUFFICIENT_FUNDS);
        assertThat(service.balance(HELPER_PHONE)).isEqualTo(ghs("60"));
        assertThat(service.balance(HERO_PHONE)).isEqualTo(ghs("280"));
    }

    @Test
    void dailyLimitCoversSendAndCashOutAndIgnoresYesterday() {
        Wallet hero = wallets.findByPhone("+233245100001").orElseThrow();
        hero.setDailyLimit(new BigDecimal("100"));
        wallets.save(hero);

        // Yesterday's 20-cedi sample send doesn't count against today
        assertThat(service.remainingToday(HERO_PHONE)).isEqualTo(ghs("100"));
        assertThat(service.cashOut(HERO_PHONE, kofi, new BigDecimal("60"), PIN).ok()).isTrue();
        assertThat(service.send(HERO_PHONE, HELPER_PHONE, new BigDecimal("30"), PIN).ok()).isTrue();
        assertThat(service.remainingToday(HERO_PHONE)).isEqualTo(ghs("10"));

        assertThat(service.cashOut(HERO_PHONE, kofi, new BigDecimal("11"), PIN).status())
                .isEqualTo(WalletService.Status.OVER_LIMIT);
        assertThat(service.send(HERO_PHONE, HELPER_PHONE, new BigDecimal("10"), PIN).ok()).isTrue();
        assertThat(service.balance(HERO_PHONE)).isEqualTo(ghs("180"));
    }

    @Test
    void theDefaultDailyLimitIs500() {
        assertThat(service.remainingToday(PARTIAL_PHONE)).isEqualTo(ghs("500"));
    }

    @Test
    void trustedContactIsAlertedAtTheThresholdWithoutBalanceOrPin() {
        Wallet hero = wallets.findByPhone("+233245100001").orElseThrow();
        hero.setBalance(new BigDecimal("1000"));
        hero.setDailyLimit(new BigDecimal("1000"));
        wallets.save(hero);

        assertThat(service.cashOut(HERO_PHONE, kofi, new BigDecimal("199"), PIN).ok()).isTrue();   // cash is whole cedis
        assertThatThrownBy(() -> service.cashOut(HERO_PHONE, kofi, new BigDecimal("12.50"), PIN))
                .isInstanceOf(ApiException.class).extracting("code").isEqualTo("BAD_REQUEST");
        assertThat(newSms("+233245100003", "WALLET_ALERT")).isEmpty();

        assertThat(service.cashOut(HERO_PHONE, kofi, new BigDecimal("200"), PIN).ok()).isTrue();
        List<SmsMessage> alert = newSms("+233245100003", "WALLET_ALERT");
        assertThat(alert).hasSize(1);
        assertThat(alert.get(0).getBody())
                .startsWith("TideWise alert: Zuweira withdrew GHS200 cash at Kofi at Aboabo Market on ")
                .doesNotContain("Balance").doesNotContain(PIN);

        assertThat(service.send(HERO_PHONE, PARTIAL_PHONE, new BigDecimal("250"), PIN).ok()).isTrue();
        assertThat(newSms("+233245100003", "WALLET_ALERT").get(0).getBody())
                .startsWith("TideWise alert: Zuweira sent GHS250 to Issahaku at Lamashegu, Tamale on ");
    }

    @Test
    void badCallsAreErrorsNotOutcomes() {
        assertThatThrownBy(() -> service.send(HERO_PHONE, "024 510 0001", BigDecimal.TEN, PIN))
                .isInstanceOf(ApiException.class).extracting("code").isEqualTo("SEND_TO_SELF");
        assertThatThrownBy(() -> service.send(HERO_PHONE, "0249999999", BigDecimal.TEN, PIN))
                .isInstanceOf(ApiException.class).extracting("code").isEqualTo("WALLET_NOT_FOUND");
        assertThatThrownBy(() -> service.cashOut(HERO_PHONE, 999_999L, BigDecimal.TEN, PIN))
                .isInstanceOf(ApiException.class).extracting("code").isEqualTo("AGENT_NOT_FOUND");
        assertThatThrownBy(() -> service.send(HERO_PHONE, HELPER_PHONE, BigDecimal.ZERO, PIN))
                .isInstanceOf(ApiException.class).extracting("code").isEqualTo("BAD_REQUEST");
        assertThatThrownBy(() -> service.send(HERO_PHONE, HELPER_PHONE, new BigDecimal("1.234"), PIN))
                .isInstanceOf(ApiException.class).extracting("code").isEqualTo("BAD_REQUEST");
        assertThat(service.find("0249999999")).isEmpty();
        assertThat(service.find("not a number")).isEmpty();
        // None of those touched a wrong-PIN counter
        assertThat(service.send(HERO_PHONE, HELPER_PHONE, BigDecimal.ONE, "0000").attemptsLeft()).isEqualTo(2);
    }

    @Test
    void noReceiptIsTextedForAPaymentThatRollsBack() {
        tx.executeWithoutResult(status -> {
            assertThat(service.send(HERO_PHONE, HELPER_PHONE, new BigDecimal("40"), PIN).ok()).isTrue();
            status.setRollbackOnly();
        });
        assertThat(service.balance(HERO_PHONE)).isEqualTo(ghs("280"));
        assertThat(newSms("+233245100001", "WALLET_SENT")).isEmpty();
        assertThat(newSms("+233245100003", "WALLET_RECEIVED")).isEmpty();
    }

    @Test
    void seederRunsOnlyOnce() {
        assertThat(seeder.seed()).isFalse();
        assertThat(wallets.count()).isEqualTo(3);
        assertThat(agents.count()).isEqualTo(2);
    }

    @Test
    void demoEndpointsListSampleUsersAndAgentsWithoutAnyPin() throws Exception {
        String body = mvc.perform(get("/api/demo/wallets")).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        JsonNode list = json.readTree(body);
        assertThat(list).hasSize(3);
        assertThat(list.get(0).get("phone").asText()).isEqualTo(HERO_PHONE);
        assertThat(list.get(0).get("firstName").asText()).isEqualTo("Zuweira");
        assertThat(list.get(0).get("balance").decimalValue()).isEqualByComparingTo("280");
        assertThat(list.get(0).get("lang").asText()).isEqualTo("en");
        assertThat(list.get(0).get("locked").asBoolean()).isFalse();
        assertThat(list.get(1).get("lang").asText()).isEqualTo("dag");
        assertThat(body.toLowerCase()).doesNotContain("pin").doesNotContain("$2a$");

        JsonNode agentList = json.readTree(mvc.perform(get("/api/demo/agents")).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString());
        assertThat(agentList).hasSize(2);
        assertThat(agentList.get(0).get("name").asText()).isEqualTo("Kofi Mensah");
        assertThat(agentList.get(0).get("place").asText()).isEqualTo("Aboabo Market");
    }

    @Test
    void demoUnlockClearsARehearsalLock() throws Exception {
        for (int i = 0; i < 3; i++) service.cashOut(HERO_PHONE, kofi, BigDecimal.ONE, "0000");
        assertThat(service.isLocked(HERO_PHONE)).isTrue();
        mvc.perform(post("/api/demo/wallets/" + HERO_PHONE + "/unlock")).andExpect(status().isOk());
        assertThat(service.cashOut(HERO_PHONE, kofi, BigDecimal.ONE, PIN).ok()).isTrue();
        mvc.perform(post("/api/demo/wallets/0249999999/unlock")).andExpect(status().isNotFound());
    }

    @Test
    void demoEndpointsAreRefusedWhenDemoModeIsOff() {
        TideWiseProperties off = new TideWiseProperties(null, null, null, null,
                new TideWiseProperties.Demo(false), null, null, null);
        DemoWalletController c = new DemoWalletController(service, pins, null, off);
        assertThatThrownBy(c::wallets).isInstanceOf(ApiException.class).extracting("code").isEqualTo("NOT_FOUND");
        assertThatThrownBy(c::agents).isInstanceOf(ApiException.class);
        assertThatThrownBy(() -> c.unlock(HERO_PHONE)).isInstanceOf(ApiException.class);
        assertThatThrownBy(() -> c.firstCall(HERO_PHONE)).isInstanceOf(ApiException.class);
    }
}
