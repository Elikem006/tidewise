package com.tidewise.voice;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PromptsTest {

    final Prompts prompts = new Prompts(Map.of());

    /** Every prompt key named in docs/VOICE.md. */
    static final List<String> CONTRACT_KEYS = List.of("main.welcome", "main.menu", "balance.say", "send.enter_number",
            "send.enter_amount", "send.readback", "pin.enter", "pin.wrong", "pin.locked", "send.done", "main.goodbye",
            "limit.daily", "history.say", "lang.menu", "cashout.readback", "cashout.done");

    @Test
    void everyContractKeyHasEnglishText() {
        assertThat(prompts.keys()).containsAll(CONTRACT_KEYS);
    }

    @Test
    void everyPromptIsAtMostTwoShortSentences() {
        for (String key : Prompts.DEFAULTS.keySet()) {
            if (key.equals("history.say")) continue; // the items are filled in; the frame itself is two sentences
            String t = Prompts.DEFAULTS.get(key);
            assertThat(Prompts.sentences(t)).as(key + ": " + t).isLessThanOrEqualTo(Prompts.MAX_SENTENCES);
            assertThat(t.length()).as(key).isLessThanOrEqualTo(Prompts.MAX_CHARS);
        }
    }

    @Test
    void placeholdersAreFilledAndSplitIntoRecordingParts() {
        Step.Say s = prompts.say("send.readback", Map.of("amount", "12 cedis 50 pesewas", "name", "Abdul Rahman"));
        assertThat(s.text()).isEqualTo("You are sending 12 cedis 50 pesewas to Abdul Rahman. Press 1 to confirm, or 2 to cancel.");
        assertThat(s.parts()).containsExactly(
                new Step.Part("send.readback.1", "You are sending"),
                new Step.Part(null, "12 cedis 50 pesewas"),
                new Step.Part("send.readback.2", "to"),
                new Step.Part(null, "Abdul Rahman"),
                new Step.Part("send.readback.3", ". Press 1 to confirm, or 2 to cancel."));
        assertThat(prompts.say("main.menu").parts()).isNull();
    }

    @Test
    void punctuationAloneGetsNoRecordingPiece() {
        // The "." after a value can't be recorded: no piece for it, so a fully recorded prompt has no missing piece
        Step.Say notes = prompts.say("cashout.notes", Map.of("notes", "one 50-cedi note"));
        assertThat(notes.text()).isEqualTo("You will get one 50-cedi note.");   // the text keeps the full stop
        assertThat(notes.parts()).containsExactly(
                new Step.Part("cashout.notes.1", "You will get"),
                new Step.Part(null, "one 50-cedi note"));
        assertThat(prompts.say("main.welcome", Map.of("name", "Zuweira")).parts())
                .containsExactly(new Step.Part("main.welcome.1", "Welcome to TideWise,"), new Step.Part(null, "Zuweira"));
        assertThat(Prompts.recordable(" . ")).isFalse();
        assertThat(Prompts.recordable(", and ")).isTrue();
        // every recorded piece of every built-in prompt has something to say
        for (String key : Prompts.DEFAULTS.keySet()) {
            Map<String, Object> values = new java.util.HashMap<>();
            Prompts.placeholders(Prompts.DEFAULTS.get(key)).forEach(n -> values.put(n, "X"));
            List<Step.Part> parts = prompts.say(key, values).parts();
            if (parts != null) parts.stream().filter(p -> p.key() != null)
                    .forEach(p -> assertThat(Prompts.recordable(p.text())).as(p.key()).isTrue());
        }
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
