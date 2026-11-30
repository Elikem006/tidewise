package com.tidewise;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.tidewise.sms.SmsTemplates;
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

/** "TideWise never holds your money": on her first-ever receipt only, and on the lender page and demo console. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class ReceiptCopyTest {

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;

    JsonNode call(org.springframework.test.web.servlet.RequestBuilder rb, int expect) throws Exception {
        String body = mvc.perform(rb).andExpect(status().is(expect)).andReturn().getResponse().getContentAsString();
        return body.isBlank() ? null : json.readTree(body);
    }

    @Test
    void onlyTheFirstEverReceiptCarriesTheLine() throws Exception {
        String auth = "Bearer " + call(post("/api/auth/register").contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\":\"Hajia Amina Iddrisu\",\"phone\":\"0200000401\",\"password\":\"secret123\"}"), 201).get("token").asText();
        long id = call(post("/api/traders").header("Authorization", auth).contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\":\"Salamatu Abukari\",\"phone\":\"0209000401\",\"dailyAmount\":20}"), 201).at("/summary/id").asLong();

        String first = call(post("/api/contributions").header("Authorization", auth).contentType(MediaType.APPLICATION_JSON)
                .content("{\"traderId\":" + id + ",\"method\":\"CASH\"}"), 201).get("smsPreview").asText();
        String second = call(post("/api/contributions").header("Authorization", auth).contentType(MediaType.APPLICATION_JSON)
                .content("{\"traderId\":" + id + ",\"method\":\"CASH\",\"confirmExtra\":true}"), 201).get("smsPreview").asText();

        assertThat(first).endsWith(SmsTemplates.NEVER_HOLDS);
        assertThat(second).doesNotContain("never holds");
    }

    @Test
    void lenderPageAndDemoConsoleShowTheLine() throws Exception {
        for (String page : new String[]{"/lender.html", "/demo.html"}) {
            String html = mvc.perform(get(page)).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
            assertThat(html).as(page).contains("TideWise never holds your money. Payments go straight to your collector's MoMo.");
        }
    }
}
