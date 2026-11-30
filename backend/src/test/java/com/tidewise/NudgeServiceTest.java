package com.tidewise;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.tidewise.domain.Contribution;
import com.tidewise.repo.ContributionRepository;
import com.tidewise.repo.SmsMessageRepository;
import com.tidewise.service.NudgeService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.ZoneId;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Missed-day reminder: regular savers with no payment today get one SMS, at most once a day; off by default. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class NudgeServiceTest {

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired NudgeService nudges;
    @Autowired SmsMessageRepository sms;
    @Autowired ContributionRepository contributions;

    JsonNode call(org.springframework.test.web.servlet.RequestBuilder rb, int expect) throws Exception {
        String body = mvc.perform(rb).andExpect(status().is(expect)).andReturn().getResponse().getContentAsString();
        return body.isBlank() ? null : json.readTree(body);
    }

    long nudgesTo(String e164) {
        return sms.findTop20ByToOrderByIdDesc(e164).stream().filter(m -> m.getKind().equals("NUDGE")).count();
    }

    @Test
    void remindsRegularSaversWhoHaveNotPaidAtMostOncePerDay() throws Exception {
        String auth = "Bearer " + call(post("/api/auth/register").contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\":\"Hajia Amina Iddrisu\",\"phone\":\"0200000501\",\"password\":\"secret123\"}"), 201).get("token").asText();
        long regular = trader(auth, "Fuseina Dawuda", "0209000501");
        trader(auth, "Sala Mumuni", "0209000502");               // never saved: no reminder
        long paidAgain = trader(auth, "Napari Sumani", "0209000503");

        pay(auth, regular);
        pay(auth, paidAgain);
        long second = pay(auth, paidAgain);

        // Run "tomorrow" (skipping Sunday): today's payments are in her last 7 days, nothing yet that day.
        LocalDate day = LocalDate.now(ZoneId.of("Africa/Accra")).plusDays(1);
        if (day.getDayOfWeek() == DayOfWeek.SUNDAY) day = day.plusDays(1);
        // Napari has already paid on that day, so she must not be reminded.
        Contribution c = contributions.findById(second).orElseThrow();
        c.setContributionDate(day);
        contributions.save(c);

        nudges.sendNudges(day);
        assertThat(nudgesTo("+233209000501")).isEqualTo(1);
        assertThat(nudgesTo("+233209000502")).isZero();
        assertThat(nudgesTo("+233209000503")).isZero();
        assertThat(sms.findTop20ByToOrderByIdDesc("+233209000501").get(0).getBody())
                .startsWith("TideWise: Fuseina, we have not seen your susu payment today.").contains("Amina");

        // Running again the same day sends nothing new
        nudges.sendNudges(day);
        nudges.sendNudges(day);
        assertThat(nudgesTo("+233209000501")).isEqualTo(1);

        // Never on a Sunday
        LocalDate sunday = day.with(java.time.temporal.TemporalAdjusters.next(DayOfWeek.SUNDAY));
        assertThat(nudges.sendNudges(sunday)).isZero();
    }

    @Test
    void theScheduledRunDoesNothingUnlessNudgeEnabled() {
        // NUDGE_ENABLED is not set in tests, so the 18:00 job is off
        assertThat(nudges.runIfEnabled()).isZero();
    }

    long trader(String auth, String name, String phone) throws Exception {
        return call(post("/api/traders").header("Authorization", auth).contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\":\"" + name + "\",\"phone\":\"" + phone + "\",\"dailyAmount\":15}"), 201).at("/summary/id").asLong();
    }

    long pay(String auth, long id) throws Exception {
        return call(post("/api/contributions").header("Authorization", auth).contentType(MediaType.APPLICATION_JSON)
                .content("{\"traderId\":" + id + ",\"method\":\"CASH\",\"confirmExtra\":true}"), 201).at("/contribution/id").asLong();
    }
}
