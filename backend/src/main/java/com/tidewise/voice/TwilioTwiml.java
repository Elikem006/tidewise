package com.tidewise.voice;

import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Turns a Step into Twilio TwiML: the same call as the browser phone, on a real line.
 *
 * - The prompt plays inside a {@code <Gather>}, so she can press a key while it is still speaking.
 * - Menus collect every key, # and * included ({@code finishOnKey=""}, one digit): on Twilio a # pressed alone with
 *   # as the finish key looks exactly like silence, and # alone means "back".
 * - A number or amount ("... then press hash") finishes on #, so the # she was told to press is not a stray key
 *   on the next prompt. Known limit on this line: # alone while typing counts as silence (the prompt repeats).
 * - The PIN is sent at its 4th digit. It is never in the TwiML: Steps never contain it.
 * - No key before the timeout: {@code <Redirect>} to /timeout, which repeats, then helps, then says goodbye.
 * - Recorded pieces play when the voice lane has the file; otherwise Twilio reads the text.
 */
@Component
public class TwilioTwiml {

    private final Map<String, Boolean> recorded = new ConcurrentHashMap<>();

    public String render(Step s, String base) {
        StringBuilder x = new StringBuilder("<?xml version=\"1.0\" encoding=\"UTF-8\"?><Response>");
        StringBuilder prompts = new StringBuilder();
        for (Step.Say say : s.say()) prompts.append(play(say, s.lang(), base));

        if (s.input() != null && !s.end()) {
            Step.Input in = s.input();
            String input = base + "/api/voice/twilio/" + s.callId() + "/input?stepId=" + s.stepId();
            String timeout = base + "/api/voice/twilio/" + s.callId() + "/timeout?stepId=" + s.stepId();
            boolean typing = "#".equals(in.finishOnKey());
            int numDigits = typing && !in.secret() ? in.maxDigits() + 1 : in.maxDigits();
            x.append("<Gather input=\"dtmf\" numDigits=\"").append(numDigits)
                    .append("\" timeout=\"").append(in.timeoutSec())
                    .append("\" finishOnKey=\"").append(typing ? "#" : "")
                    .append("\" action=\"").append(esc(input)).append("\" method=\"POST\">")
                    .append(prompts)
                    .append("</Gather>")
                    .append("<Redirect method=\"POST\">").append(esc(timeout)).append("</Redirect>");
        } else {
            x.append(prompts).append("<Hangup/>");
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
        return "<Play>" + esc(base + "/voice/" + lang + "/" + key + ".mp3") + "</Play>";
    }

    static String sayTag(String text) {
        return text == null || text.isBlank() ? "" : "<Say>" + esc(text) + "</Say>";
    }

    static String esc(String s) {
        return AtVoiceXml.esc(s);
    }
}
