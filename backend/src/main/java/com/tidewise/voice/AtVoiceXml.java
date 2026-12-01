package com.tidewise.voice;

import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Turns a {@link Step} into Africa's Talking voice XML, so a real phone line runs the exact same call as the
 * browser phone.
 *
 * - A prompt plays its native-speaker recording ({@code /voice/{lang}/{key}.mp3}) when there is one; a prompt with
 *   placeholders plays its recorded pieces around the spoken values when every piece is recorded; otherwise AT
 *   speaks the English text. Dagbani is never text-to-speech.
 * - An input becomes {@code <GetDigits>} around the prompt (so a key press interrupts it), followed by a
 *   {@code <Redirect>} to our timeout URL: AT runs that when she presses nothing. Both URLs carry the stepId, so
 *   stale-step protection works on a real line too.
 * - {@code end}: just the prompts; AT hangs up when the XML is done.
 * The PIN is never in the XML: Steps never contain it, and AT doesn't repeat key presses aloud.
 */
@Component
public class AtVoiceXml {

    private final Map<String, Boolean> recorded = new ConcurrentHashMap<>();

    public String render(Step s, String base) {
        StringBuilder x = new StringBuilder("<?xml version=\"1.0\" encoding=\"UTF-8\"?><Response>");
        StringBuilder prompts = new StringBuilder();
        for (Step.Say say : s.say()) prompts.append(play(say, s.lang(), base));

        if (s.input() != null && !s.end()) {
            Step.Input in = s.input();
            String callback = base + "/api/voice/at/" + s.callId() + "/input?stepId=" + s.stepId();
            String timeout = base + "/api/voice/at/" + s.callId() + "/timeout?stepId=" + s.stepId();
            // A number or amount ("... then press hash") waits for the #: if AT sent it at the last digit, the # she
            // was told to press would interrupt the next prompt. The PIN's prompt never asks for #, so it goes at 4.
            int numDigits = "#".equals(in.finishOnKey()) && !in.secret() ? in.maxDigits() + 1 : in.maxDigits();
            x.append("<GetDigits numDigits=\"").append(numDigits)
                    .append("\" timeout=\"").append(in.timeoutSec())
                    .append("\" finishOnKey=\"#\" callbackUrl=\"").append(esc(callback)).append("\">")
                    .append(prompts)
                    .append("</GetDigits>")
                    .append("<Redirect>").append(esc(timeout)).append("</Redirect>");
        } else {
            x.append(prompts);
        }
        return x.append("</Response>").toString();
    }

    private String play(Step.Say say, String lang, String base) {
        if (say.key() != null && has(lang, say.key())) return playTag(base, lang, say.key());
        if (say.parts() != null && say.parts().stream().allMatch(p -> p.key() == null || has(lang, p.key()))
                && say.parts().stream().anyMatch(p -> p.key() != null)) {
            StringBuilder b = new StringBuilder();
            for (Step.Part p : say.parts()) b.append(p.key() != null ? playTag(base, lang, p.key()) : sayTag(p.text()));
            return b.toString();
        }
        return sayTag(say.text());
    }

    private boolean has(String lang, String key) {
        return recorded.computeIfAbsent(lang + "/" + key,
                k -> new ClassPathResource("static/voice/" + k + ".mp3").exists());
    }

    private static String playTag(String base, String lang, String key) {
        return "<Play url=\"" + esc(base + "/voice/" + lang + "/" + key + ".mp3") + "\"/>";
    }

    private static String sayTag(String text) {
        return text == null || text.isBlank() ? "" : "<Say playBeep=\"false\">" + esc(text) + "</Say>";
    }

    static String esc(String s) {
        return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
                .replace("\"", "&quot;").replace("'", "&apos;");
    }
}
