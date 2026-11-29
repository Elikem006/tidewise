package com.tidewise.web;

import com.tidewise.momo.MoMoGateway;
import com.tidewise.sms.LogOnlySmsGateway;
import com.tidewise.sms.SmsGateway;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

@RestController
public class HealthController {

    private final MoMoGateway momo;
    private final SmsGateway sms;

    public HealthController(MoMoGateway momo, SmsGateway sms) {
        this.momo = momo;
        this.sms = sms;
    }

    @GetMapping("/api/health")
    public Map<String, Object> health() {
        return Map.of("status", "ok", "service", "tidewise",
                "momo", momo.mode(), "sms", sms instanceof LogOnlySmsGateway ? "outbox" : "africastalking");
    }
}
