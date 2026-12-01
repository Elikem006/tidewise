package com.tidewise.voice;

import com.tidewise.common.ApiException;
import com.tidewise.common.RealPhones;
import com.tidewise.common.TwilioProperties;
import jakarta.servlet.http.HttpServletRequest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;

/**
 * Twilio voice webhooks: a real phone line running the same call as the browser phone (VOICE_MODE=twilio).
 *
 * Set the Twilio number's "A call comes in" webhook to {@code https://<tunnel>/api/voice/twilio} (POST).
 * - Outbound (we rang her: a cash-out approval, money received, a callback): she answered, so we answer the ring
 *   waiting for her sample wallet. Key presses and silences come back on the URLs in the TwiML, with the stepId.
 * - Inbound (she called our number): FIN-B's free callback. We reject the call, so it is never answered and she
 *   pays nothing, and ring her straight back.
 * - The status callback ({@code /status}) says when the call is over: we hang up our side, which refuses a pending
 *   cash-out, exactly like a hang-up on the browser phone.
 *
 * Every request must carry Twilio's signature (made with our auth token), or it gets 403: the tunnel address is
 * public, and nobody else may press keys on her call. Only phones in REAL_PHONES get anywhere; anyone else who
 * calls the number is rejected and never called back.
 *
 * Twilio's own request logs keep the digits pressed, PIN included (sample PIN only); turn on PCI mode in the Twilio
 * console to redact them (see docs/REAL-PHONE.md). This class never logs the digits.
 */
@RestController
@ConditionalOnProperty(name = "tidewise.voice.mode", havingValue = "twilio")
public class TwilioVoiceController {

    private static final Logger log = LoggerFactory.getLogger(TwilioVoiceController.class);
    private static final String XML = "<?xml version=\"1.0\" encoding=\"UTF-8\"?>";
    /** Package-private so tests can make it 0. */
    static long CALLBACK_DELAY_MS = 3_000;

    private final VoiceFlowService flow;
    private final TwilioTwiml twiml;
    private final VoiceProperties props;
    private final TwilioProperties twilio;
    private final RealPhones realPhones;
    private final Prompts prompts;

    /** Twilio CallSid → our callId */
    private final Map<String, String> sessions = new ConcurrentHashMap<>();
    /** our callId → the last Step sent, to send again if Twilio asks with an old stepId */
    private final Map<String, Step> last = new ConcurrentHashMap<>();

    public TwilioVoiceController(VoiceFlowService flow, TwilioTwiml twiml, VoiceProperties props,
                                 TwilioProperties twilio, RealPhones realPhones, Prompts prompts) {
        this.flow = flow;
        this.twiml = twiml;
        this.props = props;
        this.twilio = twilio;
        this.realPhones = realPhones;
        this.prompts = prompts;
        if (twilio.authToken().isBlank()) log.warn("Voice: VOICE_MODE=twilio without TWILIO_AUTH_TOKEN: every Twilio webhook will be refused");
    }

    @PostMapping(value = "/api/voice/twilio", produces = MediaType.APPLICATION_XML_VALUE)
    public ResponseEntity<String> call(HttpServletRequest req,
                                       @RequestParam(name = "CallSid", required = false) String callSid,
                                       @RequestParam(name = "Direction", required = false, defaultValue = "") String direction,
                                       @RequestParam(name = "From", required = false) String from,
                                       @RequestParam(name = "To", required = false) String to) {
        if (!signed(req)) return forbidden();
        if (direction.toLowerCase().startsWith("inbound")) {
            // Ring back a few seconds later, once her phone has let go of the call we just rejected
            CompletableFuture.runAsync(() -> callBack(from), CompletableFuture.delayedExecutor(CALLBACK_DELAY_MS, TimeUnit.MILLISECONDS));
            return ok(XML + "<Response><Reject reason=\"busy\"/></Response>");
        }

        Optional<String> sample = realPhones.toSample(to);
        if (sample.isEmpty()) return ok(XML + "<Response><Hangup/></Response>");
        try {
            String known = callSid == null ? null : sessions.get(callSid);
            if (known != null) return ok(render(flow.current(known)));   // Twilio asked again on the main URL
            VoiceFlowService.Incoming ring = flow.incoming(sample.get());
            Step s = ring.ringing() ? flow.answer(ring.callId()) : flow.start(sample.get());
            if (callSid != null) sessions.put(callSid, s.callId());
            return ok(render(s));
        } catch (RuntimeException e) {
            return ok(sorry());
        }
    }

    @PostMapping(value = "/api/voice/twilio/{callId}/input", produces = MediaType.APPLICATION_XML_VALUE)
    public ResponseEntity<String> input(HttpServletRequest req, @PathVariable String callId,
                                        @RequestParam(required = false) Integer stepId,
                                        @RequestParam(name = "Digits", required = false, defaultValue = "") String digits) {
        if (!signed(req)) return forbidden();
        try {
            return ok(render(flow.input(callId, AtVoiceController.keys(digits), stepId)));
        } catch (ApiException e) {
            return ok(afterError(callId, e));
        } catch (RuntimeException e) {
            return ok(sorry());
        }
    }

    @PostMapping(value = "/api/voice/twilio/{callId}/timeout", produces = MediaType.APPLICATION_XML_VALUE)
    public ResponseEntity<String> timeout(HttpServletRequest req, @PathVariable String callId,
                                          @RequestParam(required = false) Integer stepId) {
        if (!signed(req)) return forbidden();
        try {
            return ok(render(flow.timeout(callId, stepId)));
        } catch (ApiException e) {
            return ok(afterError(callId, e));
        } catch (RuntimeException e) {
            return ok(sorry());
        }
    }

    /** Twilio's status callback: when the call is over, hang up our side (a pending cash-out is refused). */
    @PostMapping(value = "/api/voice/twilio/status", produces = MediaType.APPLICATION_XML_VALUE)
    public ResponseEntity<String> status(HttpServletRequest req,
                                         @RequestParam(name = "CallSid", required = false) String callSid,
                                         @RequestParam(name = "CallStatus", required = false, defaultValue = "") String status) {
        if (!signed(req)) return forbidden();
        if (Set.of("completed", "busy", "failed", "no-answer", "canceled").contains(status) && callSid != null) {
            String callId = sessions.remove(callSid);
            // Never answered (busy, no answer): no session, and the ring stays answerable on the browser phone
            if (callId != null) {
                flow.hangup(callId);
                last.remove(callId);
            }
        }
        return ok(XML + "<Response/>");
    }

    /** She called our number: ring her back, if she is one of the listed real phones. */
    private void callBack(String from) {
        Optional<String> sample = realPhones.toSample(from);
        if (sample.isEmpty()) {
            log.info("Voice: a call from a number not in REAL_PHONES was rejected, no callback");
            return;
        }
        try {
            flow.flash(sample.get());
        } catch (ApiException e) {
            log.info("Voice: no callback ({})", e.getCode());   // e.g. too many callbacks in 10 minutes
        }
    }

    /** Is this really Twilio? The URL it called (as Twilio saw it) plus the POST parameters, signed with our token. */
    boolean signed(HttpServletRequest req) {
        String query = req.getQueryString();
        String url = base(req) + req.getRequestURI() + (query == null ? "" : "?" + query);
        Set<String> inQuery = new HashSet<>();
        if (query != null) {
            for (String kv : query.split("&")) inQuery.add(java.net.URLDecoder.decode(kv.split("=", 2)[0], java.nio.charset.StandardCharsets.UTF_8));
        }
        Map<String, String[]> form = new HashMap<>(req.getParameterMap());
        form.keySet().removeAll(inQuery);
        boolean ok = TwilioSignature.valid(twilio.authToken(), url, form, req.getHeader("X-Twilio-Signature"));
        if (!ok) log.warn("Voice: refused a Twilio webhook with a missing or wrong signature ({})", req.getRequestURI());
        return ok;
    }

    private String base(HttpServletRequest req) {
        if (!props.publicUrl().isBlank()) return props.publicUrl().replaceAll("/+$", "");
        String full = req.getRequestURL().toString();
        return full.substring(0, full.length() - req.getRequestURI().length());
    }

    private String afterError(String callId, ApiException e) {
        Step was = last.get(callId);
        if ("STALE_STEP".equals(e.getCode()) && was != null) return twiml.render(was, publicBase());
        last.remove(callId);
        return XML + "<Response><Hangup/></Response>";   // the call has ended (or never existed)
    }

    /** "Sorry, something went wrong. Please try again later." then hang up. */
    private String sorry() {
        return XML + "<Response>" + TwilioTwiml.sayTag(prompts.template("common.error")) + "<Hangup/></Response>";
    }

    private String render(Step s) {
        if (s.end()) last.remove(s.callId());
        else last.put(s.callId(), s);
        return twiml.render(s, publicBase());
    }

    private String publicBase() {
        if (!props.publicUrl().isBlank()) return props.publicUrl().replaceAll("/+$", "");
        return org.springframework.web.servlet.support.ServletUriComponentsBuilder.fromCurrentContextPath().build().toUriString();
    }

    private static ResponseEntity<String> ok(String body) {
        return ResponseEntity.ok().contentType(MediaType.APPLICATION_XML).body(body);
    }

    private static ResponseEntity<String> forbidden() {
        return ResponseEntity.status(HttpStatus.FORBIDDEN).contentType(MediaType.APPLICATION_XML).body(XML + "<Response/>");
    }
}
