package com.tidewise.voice;

import com.tidewise.common.ApiException;
import com.tidewise.common.PhoneNumbers;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Africa's Talking voice webhook: a real phone line running the same call as the browser phone.
 *
 * Point the AT voice number's callback URL at {@code https://<host>/api/voice/at}. AT posts form fields:
 * - {@code isActive=1}, a new {@code sessionId}: a call starts. Inbound (she dialled us) starts a call for
 *   {@code callerNumber}; outbound (we rang her, see {@link VoiceDialer}) answers the ring waiting for
 *   {@code destinationNumber} (a cash-out approval, money received, a helper alert, a callback).
 * - {@code isActive=0}: the call is over; we hang up our side (which refuses a pending cash-out).
 * Key presses and silences come back on the URLs inside the XML ({@code /input}, {@code /timeout}), with the
 * stepId, so the stale-step protection works here too.
 *
 * Only exists when VOICE_MODE=africastalking: in browser mode (the demo) nobody can post to it, so nobody can
 * answer a call ringing for someone else through it.
 *
 * PROTOTYPE: public like the rest of /api/voice. A real deployment would also check the request comes from AT
 * (a shared secret in the callback URL).
 */
@RestController
@ConditionalOnProperty(name = "tidewise.voice.mode", havingValue = "africastalking")
public class AtVoiceController {

    private final VoiceFlowService flow;
    private final AtVoiceXml xml;
    private final VoiceProperties props;
    private final Prompts prompts;
    private final com.tidewise.common.RealPhones realPhones;

    /** AT sessionId → our callId */
    private final Map<String, String> sessions = new ConcurrentHashMap<>();
    /** our callId → the last Step sent, to send again if AT asks with an old stepId, and to read its input */
    private final Map<String, Step> last = new ConcurrentHashMap<>();

    public AtVoiceController(VoiceFlowService flow, AtVoiceXml xml, VoiceProperties props, Prompts prompts,
                             com.tidewise.common.RealPhones realPhones) {
        this.flow = flow;
        this.xml = xml;
        this.props = props;
        this.prompts = prompts;
        this.realPhones = realPhones;
    }

    @PostMapping(value = "/api/voice/at", produces = MediaType.APPLICATION_XML_VALUE)
    public String call(@RequestParam(required = false) String sessionId,
                       @RequestParam(required = false, defaultValue = "1") String isActive,
                       @RequestParam(required = false) String direction,
                       @RequestParam(required = false) String callerNumber,
                       @RequestParam(required = false) String destinationNumber) {
        if ("0".equals(isActive)) {
            String callId = sessionId == null ? null : sessions.remove(sessionId);
            if (callId != null) {
                flow.hangup(callId);
                last.remove(callId);
            }
            return empty();
        }
        String known = sessionId == null ? null : sessions.get(sessionId);
        try {
            if (known != null) return render(flow.current(known));   // AT asked again on the main URL
            Step s = "outbound".equalsIgnoreCase(direction) ? answer(sampleOf(customer(callerNumber, destinationNumber)))
                    : flow.start(sampleOf(callerNumber));
            if (sessionId != null) sessions.put(sessionId, s.callId());
            return render(s);
        } catch (RuntimeException e) {
            return sorry();   // e.g. not a phone number we can use, or a fault: say so, then end the call
        }
    }

    /**
     * On an outbound call one number is ours and one is hers. Take whichever isn't our AT number, so it works
     * whichever field AT puts her number in.
     */
    String customer(String callerNumber, String destinationNumber) {
        String ours = PhoneNumbers.tryNormalize(props.atNumber());
        String dest = PhoneNumbers.tryNormalize(destinationNumber);
        String caller = PhoneNumbers.tryNormalize(callerNumber);
        if (dest != null && !dest.equals(ours)) return dest;
        if (caller != null && !caller.equals(ours)) return caller;
        throw ApiException.badRequest("No customer number on this call");
    }

    /** A real phone listed in REAL_PHONES stands for its sample wallet; any other number is itself. */
    private String sampleOf(String number) {
        return realPhones.toSample(number).orElse(number);
    }

    @PostMapping(value = "/api/voice/at/{callId}/input", produces = MediaType.APPLICATION_XML_VALUE)
    public String input(@PathVariable String callId,
                        @RequestParam(required = false) Integer stepId,
                        @RequestParam(required = false, defaultValue = "") String dtmfDigits) {
        try {
            return render(flow.input(callId, keys(dtmfDigits), stepId));
        } catch (ApiException e) {
            return afterError(callId, e);
        } catch (RuntimeException e) {
            return sorry();
        }
    }

    @PostMapping(value = "/api/voice/at/{callId}/timeout", produces = MediaType.APPLICATION_XML_VALUE)
    public String timeout(@PathVariable String callId, @RequestParam(required = false) Integer stepId) {
        try {
            return render(flow.timeout(callId, stepId));
        } catch (ApiException e) {
            return afterError(callId, e);
        } catch (RuntimeException e) {
            return sorry();
        }
    }

    /**
     * What she pressed, as the backend expects it. AT sends the digits without the finishing #:
     * - a * anywhere means "repeat" (on a phone line she can't send * on its own while typing);
     * - nothing means she pressed # alone (AT's finish key): "#", which is "back" everywhere, and which the
     *   backend ignores once right after a number or PIN that was sent at its last digit (the "then press hash").
     */
    static String keys(String dtmf) {
        String d = dtmf == null ? "" : dtmf.trim();
        if (d.contains("*")) return "*";
        return d.isEmpty() ? "#" : d;
    }

    /** We rang her and she picked up: answer the ring waiting for her number (or, if it expired, a normal call). */
    private Step answer(String destinationNumber) {
        String phone = PhoneNumbers.normalize(destinationNumber);
        VoiceFlowService.Incoming ring = flow.incoming(phone);
        return ring.ringing() ? flow.answer(ring.callId()) : flow.start(phone);
    }

    private String afterError(String callId, ApiException e) {
        Step was = last.get(callId);
        if ("STALE_STEP".equals(e.getCode()) && was != null) return xml.render(was, base());
        last.remove(callId);
        return empty();   // the call has ended (or never existed): AT hangs up
    }

    /** "Sorry, something went wrong. Please try again later." then AT hangs up. */
    private String sorry() {
        return "<?xml version=\"1.0\" encoding=\"UTF-8\"?><Response><Say playBeep=\"false\">"
                + AtVoiceXml.esc(prompts.template("common.error")) + "</Say></Response>";
    }

    private String render(Step s) {
        if (s.end()) last.remove(s.callId());
        else last.put(s.callId(), s);
        return xml.render(s, base());
    }

    private String base() {
        if (!props.publicUrl().isBlank()) return props.publicUrl().replaceAll("/+$", "");
        return ServletUriComponentsBuilder.fromCurrentContextPath().build().toUriString();
    }

    private static String empty() {
        return "<?xml version=\"1.0\" encoding=\"UTF-8\"?><Response/>";
    }
}
