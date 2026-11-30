package com.tidewise.voice;

import com.tidewise.common.ApiException;
import com.tidewise.common.TideWiseProperties;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

/**
 * Voice endpoints from docs/VOICE.md, for the browser phone in demo.html (and later an Africa's Talking adapter).
 *
 * PROTOTYPE: the caller is identified by the phone number in the request, as a real voice line identifies her
 * by caller ID. Balance and history need no PIN (like most MoMo menus); moving money always does.
 */
@RestController
public class VoiceController {

    public record PhoneBody(String phone) {}
    public record DigitsBody(String digits) {}

    private final VoiceFlowService flow;
    private final boolean demoEnabled;

    public VoiceController(VoiceFlowService flow, TideWiseProperties props) {
        this.flow = flow;
        this.demoEnabled = props.demo() != null && props.demo().enabled();
    }

    @PostMapping("/api/voice/calls")
    public Step start(@RequestBody PhoneBody body) {
        return flow.start(body.phone());
    }

    @PostMapping("/api/voice/calls/{callId}/input")
    public Step input(@PathVariable String callId, @RequestBody DigitsBody body) {
        return flow.input(callId, body.digits());
    }

    @PostMapping("/api/voice/calls/{callId}/timeout")
    public Step timeout(@PathVariable String callId) {
        return flow.timeout(callId);
    }

    @PostMapping("/api/voice/calls/{callId}/answer")
    public Step answer(@PathVariable String callId) {
        return flow.answer(callId);
    }

    @PostMapping("/api/voice/calls/{callId}/hangup")
    public Map<String, Object> hangup(@PathVariable String callId) {
        flow.hangup(callId);
        return Map.of("ok", true);
    }

    @PostMapping("/api/voice/flash")
    public Map<String, Object> flash(@RequestBody PhoneBody body) {
        flow.flash(body.phone());
        return Map.of("ok", true);
    }

    /** The browser phone polls this every second. Demo only: a real phone simply rings. */
    @GetMapping("/api/demo/phones/{phone}/incoming")
    public VoiceFlowService.Incoming incoming(@PathVariable String phone) {
        if (!demoEnabled) throw ApiException.notFound("Not found");
        return flow.incoming(phone);
    }
}
