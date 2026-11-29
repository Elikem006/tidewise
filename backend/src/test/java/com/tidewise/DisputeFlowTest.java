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

/** "Report a problem" (USSD option 6): trader opens a dispute, collector is told and resolves it, score reacts. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class DisputeFlowTest {

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired SmsMessageRepository sms;

    JsonNode call(org.springframework.test.web.servlet.RequestBuilder rb, int expect) throws Exception {
        MvcResult r = mvc.perform(rb).andExpect(status().is(expect)).andReturn();
        String body = r.getResponse().getContentAsString();
        return body.isBlank() ? null : json.readTree(body);
    }

    String register(String phone) throws Exception {
        JsonNode r = call(post("/api/auth/register").contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\":\"Hajia Amina Iddrisu\",\"phone\":\"" + phone + "\",\"password\":\"secret123\"}"), 201);
        return "Bearer " + r.get("token").asText();
    }

    long trader(String auth, String name, String phone) throws Exception {
        return call(post("/api/traders").header("Authorization", auth).contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\":\"" + name + "\",\"phone\":\"" + phone + "\",\"dailyAmount\":20}"), 201).at("/summary/id").asLong();
    }

    String pay(String auth, long traderId) throws Exception {
        return call(post("/api/contributions").header("Authorization", auth).contentType(MediaType.APPLICATION_JSON)
                .content("{\"traderId\":" + traderId + ",\"method\":\"CASH\",\"confirmExtra\":true}"), 201)
                .at("/contribution/receiptCode").asText();
    }

    String ussd(String phone, String text) throws Exception {
        String s = mvc.perform(post("/api/ussd").param("phoneNumber", phone).param("text", text)
                        .param("sessionId", "d").param("serviceCode", "*384*7788#"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        assertThat(s.length()).as("USSD screen under 160 chars: %s", s).isLessThan(160);
        assertThat(s).doesNotEndWith("...");
        return s;
    }

    JsonNode score(String auth, long traderId) throws Exception {
        return call(get("/api/traders/" + traderId).header("Authorization", auth), 200).get("score");
    }

    @Test
    void traderReportsAPaymentCollectorIsToldAndResolvesIt() throws Exception {
        String auth = register("0200000101");
        long id = trader(auth, "Hawa Seidu", "0209000101");
        String receipt = pay(auth, id);
        assertThat(score(auth, id).at("/metrics/daysSaved").asInt()).isEqualTo(1);

        assertThat(ussd("+233209000101", "")).contains("6. Report a problem");
        assertThat(ussd("+233209000101", "6")).startsWith("CON ").contains("receipt code");
        assertThat(ussd("+233209000101", "6*" + receipt)).startsWith("CON ").contains("1. Not paid").contains("2. Wrong amount").contains("3. Other");
        assertThat(ussd("+233209000101", "6*" + receipt + "*9")).isEqualTo("END Invalid choice. Please dial again.");

        String done = ussd("+233209000101", "6*" + receipt.toLowerCase() + "*2");
        assertThat(done).matches("END Report sent\\. Ref \\d+\\.");
        long disputeId = Long.parseLong(done.replaceAll("\\D", ""));

        // The collector gets an SMS
        assertThat(sms.findTop20ByToOrderByIdDesc("+233200000101"))
                .anyMatch(m -> m.getKind().equals("DISPUTE_OPENED") && m.getBody().contains(receipt) && m.getBody().contains("Wrong amount"));

        // Reporting the same receipt again doesn't open a second dispute
        assertThat(ussd("+233209000101", "6*" + receipt + "*1")).contains("already reported").contains("Ref " + disputeId);

        // Collector sees it; the disputed payment no longer counts in the score
        JsonNode list = call(get("/api/disputes?status=OPEN").header("Authorization", auth), 200);
        assertThat(list.size()).isEqualTo(1);
        assertThat(list.get(0).get("receiptCode").asText()).isEqualTo(receipt);
        assertThat(list.get(0).get("reason").asText()).isEqualTo("WRONG_AMOUNT");
        JsonNode sc = score(auth, id);
        assertThat(sc.get("openDisputes").asInt()).isEqualTo(1);
        assertThat(sc.get("totalDisputes").asInt()).isEqualTo(1);
        assertThat(sc.at("/metrics/daysSaved").asInt()).isEqualTo(0);

        // Another collector can't see or resolve it
        String other = register("0200000102");
        assertThat(call(get("/api/disputes").header("Authorization", other), 200).size()).isZero();
        call(post("/api/disputes/" + disputeId + "/resolve").header("Authorization", other)
                .contentType(MediaType.APPLICATION_JSON).content("{\"note\":\"x\"}"), 404);

        // A note is required; then it resolves and the payment counts again
        call(post("/api/disputes/" + disputeId + "/resolve").header("Authorization", auth)
                .contentType(MediaType.APPLICATION_JSON).content("{\"note\":\"  \"}"), 400);
        JsonNode resolved = call(post("/api/disputes/" + disputeId + "/resolve").header("Authorization", auth)
                .contentType(MediaType.APPLICATION_JSON).content("{\"note\":\"Checked the book, amount was right\"}"), 200);
        assertThat(resolved.get("status").asText()).isEqualTo("RESOLVED");
        assertThat(resolved.get("resolutionNote").asText()).isEqualTo("Checked the book, amount was right");
        call(post("/api/disputes/" + disputeId + "/resolve").header("Authorization", auth)
                .contentType(MediaType.APPLICATION_JSON).content("{\"note\":\"again\"}"), 409);

        sc = score(auth, id);
        assertThat(sc.get("openDisputes").asInt()).isZero();
        assertThat(sc.get("totalDisputes").asInt()).isEqualTo(1);
        assertThat(sc.at("/metrics/daysSaved").asInt()).isEqualTo(1);
    }

    @Test
    void aTraderCannotReportSomeoneElsesReceipt() throws Exception {
        String auth = register("0200000103");
        trader(auth, "Zenabu Fuseini", "0209000103");
        long other = trader(auth, "Abiba Sulemana", "0209000104");
        String hers = pay(auth, other);

        String r = ussd("+233209000103", "6*" + hers);
        assertThat(r).startsWith("END ").contains("not on your account");
        assertThat(ussd("+233209000103", "6*" + hers + "*1")).contains("not on your account");
        assertThat(ussd("+233209000103", "6*TWZZZZZ")).contains("not on your account");
        assertThat(call(get("/api/disputes").header("Authorization", auth), 200).size()).isZero();
    }

    @Test
    void eachTraderHasAtMostThreeOpenReports() throws Exception {
        String auth = register("0200000105");
        long id = trader(auth, "Rahinatu Issah", "0209000105");
        String[] receipts = {pay(auth, id), pay(auth, id), pay(auth, id), pay(auth, id)};
        for (int i = 0; i < 3; i++) {
            assertThat(ussd("+233209000105", "6*" + receipts[i] + "*3")).startsWith("END Report sent");
        }
        String blocked = "You already have 3 open reports";
        assertThat(ussd("+233209000105", "6")).startsWith("END ").contains(blocked);
        assertThat(ussd("+233209000105", "6*" + receipts[3] + "*1")).contains(blocked);
        assertThat(score(auth, id).get("openDisputes").asInt()).isEqualTo(3);
    }
}
