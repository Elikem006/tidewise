package com.tidewise.agent;

import com.tidewise.voice.VoiceFlowService;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;

/**
 * The agent screen (docs/VOICE.md). The agent enters her number and the amount; her phone rings; the agent
 * polls for the status. The agent never touches her phone and never sees her PIN or balance.
 *
 * PROTOTYPE: agents are picked from sample data with no login. Requests are rate-limited per customer
 * so nobody can make her phone ring over and over.
 */
@RestController
public class AgentController {

    public record CashoutBody(Long agentId, String customerPhone, BigDecimal amount) {}

    private final CashoutService cashouts;
    private final VoiceFlowService voice;

    public AgentController(CashoutService cashouts, VoiceFlowService voice) {
        this.cashouts = cashouts;
        this.voice = voice;
    }

    @PostMapping("/api/agent/cashouts")
    @ResponseStatus(HttpStatus.CREATED)
    public CashoutService.AgentView create(@RequestBody CashoutBody body) {
        CashoutService.AgentView v = cashouts.create(body.agentId(), body.customerPhone(), body.amount());
        voice.ringForCashout(body.customerPhone(), v.id());
        return v;
    }

    @GetMapping("/api/agent/cashouts/{id}")
    public CashoutService.AgentView get(@PathVariable Long id) {
        return cashouts.get(id);
    }
}
