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

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Every USSD screen fits a basic phone (under 160 characters, never cut off), and option 1 shows the next payout. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class UssdScreensTest {

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;

    JsonNode call(org.springframework.test.web.servlet.RequestBuilder rb, int expect) throws Exception {
        String body = mvc.perform(rb).andExpect(status().is(expect)).andReturn().getResponse().getContentAsString();
        return body.isBlank() ? null : json.readTree(body);
    }

    String ussd(String phone, String text) throws Exception {
        String s = mvc.perform(post("/api/ussd").param("phoneNumber", phone).param("text", text)
                        .param("sessionId", "s").param("serviceCode", "*384*7788#"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        assertThat(s).as("screen for '%s'", text).matches("(?s)(CON|END) .+");
        assertThat(s.length()).as("screen for '%s' is under 160 chars: %s", text, s).isLessThan(160);
        assertThat(s).as("screen for '%s' was cut off", text).doesNotEndWith("...");
        return s;
    }

    @Test
    void everyScreenFitsAndOptionOneShowsTheNextPayout() throws Exception {
        String auth = "Bearer " + call(post("/api/auth/register").contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\":\"Hajia Amina Iddrisu\",\"phone\":\"0200000201\",\"password\":\"secret123\"}"), 201).get("token").asText();
        long id = call(post("/api/traders").header("Authorization", auth).contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\":\"Memunatu Alhassan\",\"phone\":\"0209000201\",\"goods\":\"Shea butter\",\"dailyAmount\":25}"), 201)
                .at("/summary/id").asLong();
        String phone = "+233209000201";

        // Before any payment: new saver
        assertThat(ussd(phone, "1")).contains("nothing saved yet").contains("Save GHS25 a day for ~GHS");

        String receipt = call(post("/api/contributions").header("Authorization", auth).contentType(MediaType.APPLICATION_JSON)
                .content("{\"traderId\":" + id + ",\"method\":\"CASH\"}"), 201).at("/contribution/receiptCode").asText();

        String one = ussd(phone, "1");
        assertThat(one).contains("GHS25 in 1 day, fee GHS25").containsPattern("Day \\d+ of 31\\. (Next payout ~|Payout )GHS\\d+");

        // Walk every menu path
        ussd(phone, "");
        ussd(phone, "2");
        ussd(phone, "3");
        ussd(phone, "3*" + receipt);
        ussd(phone, "3*TWZZZZZ");
        ussd(phone, "4");          // create PIN
        ussd(phone, "4*1");
        ussd(phone, "4*12");
        ussd(phone, "4*1357");
        ussd(phone, "4*1357*2468");
        ussd(phone, "4*1357*1357");
        ussd(phone, "4");          // share menu
        ussd(phone, "4*1");
        ussd(phone, "4*1*1357");
        ussd(phone, "4*1*1357*2");
        ussd(phone, "4*1*1357*9");
        ussd(phone, "4*3*1357");
        ussd(phone, "4*2*1357");
        ussd(phone, "4*9");
        ussd(phone, "5");
        ussd(phone, "6");
        ussd(phone, "6*" + receipt);
        ussd(phone, "9");
        for (String t : List.of("", "1", "6")) ussd("+233209999999", t); // unregistered number
    }

    @Test
    void optionOneSaysWhenAMoMoPayoutIsOnItsWay() throws Exception {
        String auth = "Bearer " + call(post("/api/auth/register").contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\":\"Mariama Alhassan\",\"phone\":\"0200000202\",\"password\":\"secret123\"}"), 201).get("token").asText();
        long id = call(post("/api/traders").header("Authorization", auth).contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\":\"Asana Mahama\",\"phone\":\"0209000202\",\"dailyAmount\":50}"), 201).at("/summary/id").asLong();
        call(post("/api/contributions").header("Authorization", auth).contentType(MediaType.APPLICATION_JSON)
                .content("{\"traderId\":" + id + ",\"method\":\"CASH\"}"), 201);
        call(post("/api/contributions").header("Authorization", auth).contentType(MediaType.APPLICATION_JSON)
                .content("{\"traderId\":" + id + ",\"method\":\"CASH\",\"amount\":30,\"confirmExtra\":true}"), 201);

        JsonNode p = call(post("/api/traders/" + id + "/payout").header("Authorization", auth)
                .contentType(MediaType.APPLICATION_JSON).content("{\"method\":\"MOMO\"}"), 200);
        assertThat(p.get("status").asText()).isEqualTo("PENDING");

        assertThat(ussd("+233209000202", "1")).contains("Payout GHS30 is on its way to your MoMo.").doesNotContain("Ready to collect");
    }
}
