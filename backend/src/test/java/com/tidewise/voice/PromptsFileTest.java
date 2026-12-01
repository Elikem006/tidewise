package com.tidewise.voice;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.io.ClassPathResource;
import org.springframework.test.context.ActiveProfiles;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * The voice lane's wording file (voice/prompts_en.properties) is checked against the backend's keys and the
 * length rule, and backend tests never depend on it.
 */
@SpringBootTest
@ActiveProfiles("test")
class PromptsFileTest {

    @Autowired Prompts prompts;

    /** Joey's lines from joey/talk, 30 Nov. */
    static final Map<String, String> JOEY_30_NOV = Map.of(
            "send.held", "{amount} for {name} is on hold and not sent yet. It will be sent in {wait}. Press 2 now to cancel, or hash to finish.",
            "send.held_cancelled", "Cancelled. {amount} was not sent. Your balance is {balance}.",
            "main.pending", "You have {amount} on hold for {name}. Press 4 to cancel it.",
            "balance.held", "{amount} is on hold for {name} and not sent yet.",
            "history.item.SEND_HELD", "{amount} to {name}, on hold.",
            "history.item.SEND_REFUND", "{amount} was released from hold.");

    @Test
    void theCheckFlagsTheHeldPromptAndTheRetiredKeyInJoeysFile() {
        List<String> problems = Prompts.problems(JOEY_30_NOV);
        assertThat(problems).containsExactly(
                // main.pending was replaced by main.news + main.cancel_held (review: no names or amounts before the PIN)
                "main.pending: not a prompt key (typo?)",
                "send.held: 3 sentences, at most 2",
                "send.held: 117 characters, at most 110");
        // "Cancelled." is a one-word sentence: it doesn't count, so send.held_cancelled is fine
        assertThat(Prompts.sentences(JOEY_30_NOV.get("send.held_cancelled"))).isEqualTo(2);
    }

    @Test
    void unknownKeysAndPlaceholdersThatDontMatchAreFlagged() {
        assertThat(Prompts.problems(Map.of(
                "main.welcom", "Welcome, {name}.",
                "balance.say", "Your balance is {balance}, {name}.",
                "send.done", "Sent. Your balance is {balance}.")))
                .containsExactly(
                        "balance.say: the backend does not fill {name}",
                        "main.welcom: not a prompt key (typo?)",
                        "send.done: leaves out {amount}, {name}, so she would not hear it");
    }

    @Test
    void linesThatWouldBreakACallAreSkippedTheRestIsUsed() {
        Prompts p = new Prompts("voice/test-bad-prompts.properties");
        assertThat(p.template("main.goodbye")).isEqualTo("Thanks for calling TideWise. Goodbye.");   // a good line wins
        assertThat(p.template("balance.say")).isEqualTo(Prompts.DEFAULTS.get("balance.say"));      // {name} would crash: skipped
        assertThat(p.keys()).doesNotContain("main.welcom");
        // a line that only leaves something out still works (she just hears less), so it is used and warned about
        assertThat(p.template("send.done")).isEqualTo("Sent. Your balance is {balance}.");
    }

    @Test
    void backendTestsUseTheBuiltInWordingNotTheVoiceLanesFile() {
        for (String key : Prompts.DEFAULTS.keySet()) {
            assertThat(prompts.template(key)).as(key).isEqualTo(Prompts.DEFAULTS.get(key));
        }
    }

    /** The gate for the voice lane: runs whenever voice/prompts_en.properties is in the build. */
    @Test
    void theVoiceLanesFileFollowsTheRules() {
        assumeTrue(new ClassPathResource(Prompts.FILE).exists(), "no voice/prompts_en.properties in this build yet");
        assertThat(Prompts.problems(Prompts.loadFile(Prompts.FILE))).isEmpty();
    }
}
