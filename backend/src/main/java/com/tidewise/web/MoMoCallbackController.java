package com.tidewise.web;

import com.tidewise.service.ContributionService;
import com.tidewise.service.PayoutService;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

/**
 * MTN calls this when a payment or transfer finishes. We never trust the body — we take the
 * reference and ask MTN for the real status ourselves (the same check the poller does).
 */
@RestController
public class MoMoCallbackController {

    private final ContributionService contributions;
    private final PayoutService payouts;

    public MoMoCallbackController(ContributionService contributions, PayoutService payouts) {
        this.contributions = contributions;
        this.payouts = payouts;
    }

    @PutMapping("/api/momo/callback")
    public ResponseEntity<?> callbackPut(@RequestBody(required = false) Map<String, Object> body) {
        return callback(body);
    }

    @PostMapping("/api/momo/callback")
    public ResponseEntity<?> callback(@RequestBody(required = false) Map<String, Object> body) {
        Object ref = body == null ? null : body.get("externalId");
        if (ref != null) {
            contributions.checkByReference(ref.toString());
            payouts.checkByReference(ref.toString());
        }
        return ResponseEntity.ok(Map.of("received", true));
    }
}
