package com.tidewise;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.tidewise.repo.SmsMessageRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** The pitch demo as a test: collector records → trader gets SMS + uses USSD → lender sees record with consent. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class FullFlowIntegrationTest {

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired SmsMessageRepository sms;

    JsonNode call(org.springframework.test.web.servlet.RequestBuilder rb, int expect) throws Exception {
        MvcResult r = mvc.perform(rb).andExpect(status().is(expect)).andReturn();
        String body = r.getResponse().getContentAsString();
        // Read numbers exactly, so "20.00" stays "20.00" (the API always sends two decimals).
        return body.isBlank() ? null : json.readTree(body);
    }

    static String money(JsonNode n) {
        return n.decimalValue().setScale(2, java.math.RoundingMode.HALF_UP).toPlainString();
    }

    String register(String phone) throws Exception {
        JsonNode r = call(post("/api/auth/register").contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\":\"Hajia Amina Iddrisu\",\"phone\":\"" + phone + "\",\"password\":\"secret123\",\"market\":\"Tamale Central Market\"}"), 201);
        return "Bearer " + r.get("token").asText();
    }

    String ussd(String phone, String text) throws Exception {
        return mvc.perform(post("/api/ussd").param("phoneNumber", phone).param("text", text)
                .param("sessionId", "t").param("serviceCode", "*384*7788#"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
    }

    @Test
    void collectorToTraderToLender() throws Exception {
        String auth = register("0200000001");

        // Collector registers a trader → welcome SMS
        JsonNode trader = call(post("/api/traders").header("Authorization", auth).contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\":\"Fatima Abdulai\",\"phone\":\"0209000001\",\"goods\":\"Yam\",\"dailyAmount\":20}"), 201);
        long traderId = trader.at("/summary/id").asLong();
        assertThat(sms.findTop20ByToOrderByIdDesc("+233209000001")).anyMatch(m -> m.getKind().equals("WELCOME"));

        // Cash payment → completed at once, receipt SMS with the receipt code
        JsonNode rec = call(post("/api/contributions").header("Authorization", auth).contentType(MediaType.APPLICATION_JSON)
                .content("{\"traderId\":" + traderId + ",\"method\":\"CASH\"}"), 201);
        assertThat(rec.at("/contribution/status").asText()).isEqualTo("COMPLETED");
        assertThat(money(rec.at("/contribution/amount"))).isEqualTo("20.00");
        String receipt = rec.at("/contribution/receiptCode").asText();
        assertThat(rec.get("smsPreview").asText()).contains(receipt).contains("GHS20");

        // Same day again → blocked unless confirmed
        call(post("/api/contributions").header("Authorization", auth).contentType(MediaType.APPLICATION_JSON)
                .content("{\"traderId\":" + traderId + ",\"method\":\"CASH\"}"), 409);

        // MoMo (simulated, approves instantly in tests) → pending, then completed on refresh
        JsonNode momo = call(post("/api/contributions").header("Authorization", auth).contentType(MediaType.APPLICATION_JSON)
                .content("{\"traderId\":" + traderId + ",\"method\":\"MOMO\",\"amount\":10,\"confirmExtra\":true}"), 201);
        assertThat(momo.at("/contribution/status").asText()).isEqualTo("PENDING");
        JsonNode refreshed = call(get("/api/contributions/" + momo.at("/contribution/id").asLong()).header("Authorization", auth), 200);
        assertThat(refreshed.get("status").asText()).isEqualTo("COMPLETED");

        // The app then fetches the full receipt for the completed MoMo payment
        long momoId = momo.at("/contribution/id").asLong();
        JsonNode momoReceipt = call(get("/api/contributions/" + momoId + "/receipt").header("Authorization", auth), 200);
        assertThat(momoReceipt.at("/contribution/status").asText()).isEqualTo("COMPLETED");
        assertThat(momoReceipt.get("smsPreview").asText()).contains(momo.at("/contribution/receiptCode").asText()).contains("MoMo");
        assertThat(money(momoReceipt.at("/cycle/totalSaved"))).isEqualTo("30.00");
        call(get("/api/contributions/" + momoId + "/receipt").header("Authorization", register("0200000009")), 404);

        // Trader on USSD: balance shows both payments, receipt check confirms the code
        assertThat(ussd("+233209000001", "")).startsWith("CON ").contains("Fatima");
        assertThat(ussd("+233209000001", "1")).startsWith("END ").contains("GHS30");
        assertThat(ussd("+233209000001", "3*" + receipt.toLowerCase())).contains("Valid");

        // Set PIN, create a share code
        ussd("+233209000001", "4*2468*2468");
        String share = ussd("+233209000001", "4*1*2468*2");
        assertThat(share).contains("share code");
        String code = share.replaceAll("(?s).*share code: (\\d{6}).*", "$1");
        assertThat(code).hasSize(6);
        assertThat(ussd("+233209000001", "4*1*0000")).contains("Wrong PIN");

        // Lender opens the record; trader is told by SMS
        JsonNode lender = call(post("/api/lender/statement").contentType(MediaType.APPLICATION_JSON)
                .content("{\"code\":\"" + code + "\",\"lenderName\":\"Bonzali Rural Bank\"}"), 200);
        assertThat(lender.at("/statement/traderName").asText()).isEqualTo("Fatima Abdulai");
        assertThat(lender.at("/statement/phone").asText()).isEqualTo("020****001");
        assertThat(money(lender.at("/statement/totalSavedAllTime"))).isEqualTo("30.00");
        assertThat(lender.at("/statement/score/band").asText()).isEqualTo("NEW");
        assertThat(sms.findTop20ByToOrderByIdDesc("+233209000001")).anyMatch(m -> m.getKind().equals("SHARE_VIEWED"));

        // Trader stops sharing → code no longer works
        assertThat(ussd("+233209000001", "4*2*2468")).contains("stopped");
        call(post("/api/lender/statement").contentType(MediaType.APPLICATION_JSON)
                .content("{\"code\":\"" + code + "\",\"lenderName\":\"Bonzali Rural Bank\"}"), 404);

        // Early payout in cash: fee is one day's contribution (GHS 20) out of GHS 30
        JsonNode payout = call(post("/api/traders/" + traderId + "/payout").header("Authorization", auth)
                .contentType(MediaType.APPLICATION_JSON).content("{\"method\":\"CASH\"}"), 200);
        assertThat(money(payout.get("grossAmount"))).isEqualTo("30.00");
        assertThat(money(payout.get("fee"))).isEqualTo("20.00");
        assertThat(money(payout.get("netAmount"))).isEqualTo("10.00");
        assertThat(payout.get("status").asText()).isEqualTo("COMPLETED");
    }

    @Test
    void collectorsCannotSeeEachOthersTraders() throws Exception {
        String a = register("0200000002");
        String b = register("0200000003");
        JsonNode t = call(post("/api/traders").header("Authorization", a).contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\":\"Hawa Seidu\",\"phone\":\"0209000002\",\"dailyAmount\":10}"), 201);
        long id = t.at("/summary/id").asLong();
        call(get("/api/traders/" + id).header("Authorization", b), 404);
        call(post("/api/contributions").header("Authorization", b).contentType(MediaType.APPLICATION_JSON)
                .content("{\"traderId\":" + id + "}"), 404);
    }

    @Test
    void protectedRoutesNeedALogin() throws Exception {
        call(get("/api/traders"), 401);
        call(get("/api/traders").header("Authorization", "Bearer not-a-token"), 401);
        call(get("/api/health"), 200);
    }

    @Test
    void unknownNumbersAreToldToRegister() throws Exception {
        assertThat(ussd("+233209999999", "")).startsWith("END ").contains("not registered");
    }

    @Test
    void lenderCodeGuessingIsRateLimited() throws Exception {
        for (int i = 0; i < 8; i++) {
            mvc.perform(post("/api/lender/statement").contentType(MediaType.APPLICATION_JSON).with(r -> { r.setRemoteAddr("10.9.9.9"); return r; })
                    .content("{\"code\":\"00000" + i + "\",\"lenderName\":\"X\"}")).andExpect(status().isNotFound());
        }
        mvc.perform(post("/api/lender/statement").contentType(MediaType.APPLICATION_JSON).with(r -> { r.setRemoteAddr("10.9.9.9"); return r; })
                .content("{\"code\":\"123456\",\"lenderName\":\"X\"}")).andExpect(status().isTooManyRequests());
    }
}
