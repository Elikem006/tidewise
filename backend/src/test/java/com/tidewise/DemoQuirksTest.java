package com.tidewise;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** The two demo quirks: a pending MoMo payout, and taking cash while a MoMo payment is still pending. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class DemoQuirksTest {

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;

    JsonNode call(org.springframework.test.web.servlet.RequestBuilder rb, int expect) throws Exception {
        String body = mvc.perform(rb).andExpect(status().is(expect)).andReturn().getResponse().getContentAsString();
        return body.isBlank() ? null : json.readTree(body);
    }

    String register(String phone) throws Exception {
        return "Bearer " + call(post("/api/auth/register").contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\":\"Hajia Amina Iddrisu\",\"phone\":\"" + phone + "\",\"password\":\"secret123\"}"), 201).get("token").asText();
    }

    long trader(String auth, String phone) throws Exception {
        return call(post("/api/traders").header("Authorization", auth).contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\":\"Hawa Seidu\",\"phone\":\"" + phone + "\",\"dailyAmount\":20}"), 201).at("/summary/id").asLong();
    }

    JsonNode record(String auth, long id, String method, boolean extra, int expect) throws Exception {
        return call(post("/api/contributions").header("Authorization", auth).contentType(MediaType.APPLICATION_JSON)
                .content("{\"traderId\":" + id + ",\"method\":\"" + method + "\",\"confirmExtra\":" + extra + "}"), expect);
    }

    @Test
    void aPendingMoMoPayoutIsReportedByTheServerSoPayOutIsNotOfferedAgain() throws Exception {
        String auth = register("0200000301");
        long id = trader(auth, "0209000301");
        record(auth, id, "CASH", false, 201);
        record(auth, id, "CASH", true, 201);

        JsonNode p = call(post("/api/traders/" + id + "/payout").header("Authorization", auth)
                .contentType(MediaType.APPLICATION_JSON).content("{\"method\":\"MOMO\"}"), 200);
        assertThat(p.get("status").asText()).isEqualTo("PENDING");

        JsonNode detail = call(get("/api/traders/" + id).header("Authorization", auth), 200);
        assertThat(detail.at("/dueCycles/0/payoutStatus").asText()).isEqualTo("PENDING");
        assertThat(detail.at("/summary/currentCycle/payoutStatus").isNull()).isTrue();

        JsonNode again = call(post("/api/traders/" + id + "/payout").header("Authorization", auth)
                .contentType(MediaType.APPLICATION_JSON).content("{\"method\":\"CASH\"}"), 409);
        assertThat(again.get("code").asText()).isEqualTo("PAYOUT_IN_PROGRESS");
    }

    @Test
    void takingCashWhileMoMoIsPendingGivesADistinctError() throws Exception {
        String auth = register("0200000302");
        long id = trader(auth, "0209000302");
        JsonNode momo = record(auth, id, "MOMO", false, 201);
        assertThat(momo.at("/contribution/status").asText()).isEqualTo("PENDING");

        JsonNode cash = record(auth, id, "CASH", false, 409);
        assertThat(cash.get("code").asText()).isEqualTo("MOMO_PENDING");
        assertThat(cash.get("error").asText()).contains("still waiting for her approval").contains("GHS 20.00");

        // Confirming "another payment" must not get round it: that could charge her twice
        assertThat(record(auth, id, "CASH", true, 409).get("code").asText()).isEqualTo("MOMO_PENDING");

        // Once MoMo has finished, the normal same-day guard applies again
        call(get("/api/contributions/" + momo.at("/contribution/id").asLong()).header("Authorization", auth), 200);
        assertThat(record(auth, id, "CASH", false, 409).get("code").asText()).isEqualTo("ALREADY_PAID_TODAY");
    }
}
