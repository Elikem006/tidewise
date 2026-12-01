package com.tidewise.voice;

import com.tidewise.common.ApiException;
import com.tidewise.common.TideWiseProperties;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

/**
 * Voice endpoints from docs/VOICE.md, for the browser phone in demo.html (and later an Africa's Talking adapter).
 *
 * PROTOTYPE: the caller is identified by the phone number in the request, as a real voice line identifies her
 * by caller ID. Balance and history need her PIN once per call; moving money needs it every time.
 */
@RestController
public class VoiceController {

    public record PhoneBody(String phone) {}
    /** stepId: the Step being answered. Optional for now; send it, so stale presses are rejected. */
    public record DigitsBody(String digits, Integer stepId) {}
    public record StepBody(Integer stepId) {}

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
        return flow.input(callId, body.digits(), body.stepId());
    }

    @PostMapping("/api/voice/calls/{callId}/timeout")
    public Step timeout(@PathVariable String callId, @RequestBody(required = false) StepBody body) {
        return flow.timeout(callId, body == null ? null : body.stepId());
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

    /**
     * Demo only: un-stick her phone (ends her calls and rings, refuses any cash-out still waiting), so the stage
     * never waits 2 minutes after the browser phone was reloaded mid-call.
     */
    @PostMapping("/api/demo/phones/{phone}/clear")
    public VoiceFlowService.Cleared clear(@PathVariable String phone) {
        if (!demoEnabled) throw ApiException.notFound("Not found");
        return flow.clear(phone);
    }

    /** The browser phone polls this every second. Demo only: a real phone simply rings. */
    @GetMapping("/api/demo/phones/{phone}/incoming")
    public VoiceFlowService.Incoming incoming(@PathVariable String phone) {
        if (!demoEnabled) throw ApiException.notFound("Not found");
        return flow.incoming(phone);
    }
}
