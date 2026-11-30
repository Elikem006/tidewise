package com.tidewise.voice;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PromptsTest {

    final Prompts prompts = new Prompts(Map.of());

    /** Every prompt key named in docs/VOICE.md (except the cash-out ones, added with the agent cash-out API). */
    static final List<String> CONTRACT_KEYS = List.of("main.welcome", "main.menu", "balance.say", "send.enter_number",
            "send.enter_amount", "send.readback", "pin.enter", "pin.wrong", "pin.locked", "send.done", "main.goodbye",
            "limit.daily", "history.say", "lang.menu");

    @Test
    void everyContractKeyHasEnglishText() {
        assertThat(prompts.keys()).containsAll(CONTRACT_KEYS);
    }

    @Test
    void everyPromptIsAtMostTwoShortSentences() {
        for (String key : Prompts.DEFAULTS.keySet()) {
            if (key.equals("history.say")) continue; // the items are filled in; the frame itself is two sentences
            String t = Prompts.DEFAULTS.get(key);
            int sentences = t.split("[.?!](\\s|$)").length;
            assertThat(sentences).as(key + ": " + t).isLessThanOrEqualTo(2);
            assertThat(t.length()).as(key).isLessThanOrEqualTo(110);
        }
    }

    @Test
    void placeholdersAreFilledAndSplitIntoRecordingParts() {
        Step.Say s = prompts.say("send.readback", Map.of("amount", "12 cedis 50 pesewas", "name", "Rabi", "place", "Kalpohin, Tamale"));
        assertThat(s.text()).isEqualTo("You are sending 12 cedis 50 pesewas to Rabi at Kalpohin, Tamale. Press 1 to approve, or 2 to cancel.");
        assertThat(s.parts()).containsExactly(
                new Step.Part("send.readback.1", "You are sending"),
                new Step.Part(null, "12 cedis 50 pesewas"),
                new Step.Part("send.readback.2", "to"),
                new Step.Part(null, "Rabi"),
                new Step.Part("send.readback.3", "at"),
                new Step.Part(null, "Kalpohin, Tamale"),
                new Step.Part("send.readback.4", ". Press 1 to approve, or 2 to cancel."));
        assertThat(prompts.say("main.menu").parts()).isNull();
    }

    @Test
    void theVoiceLanesFileWinsOverTheBuiltInText() {
        Prompts p = new Prompts(Map.of("main.menu", "Press 1 for balance."));
        assertThat(p.say("main.menu").text()).isEqualTo("Press 1 for balance.");
        assertThat(p.say("main.goodbye").text()).isEqualTo(Prompts.DEFAULTS.get("main.goodbye"));
    }

    @Test
    void aMissingValueFailsLoudly() {
        assertThatThrownBy(() -> prompts.say("balance.say", Map.of()))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("{balance}");
    }
}
