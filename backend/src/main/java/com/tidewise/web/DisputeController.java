package com.tidewise.web;

import com.tidewise.security.CurrentCollector;
import com.tidewise.service.DisputeService;
import com.tidewise.service.Views;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/** Problem reports from the collector's traders (opened on USSD, option 6). */
@RestController
@RequestMapping("/api/disputes")
public class DisputeController {

    public record ResolveRequest(String note) {}

    private final DisputeService disputes;

    public DisputeController(DisputeService disputes) {
        this.disputes = disputes;
    }

    /** Newest first. Optional filters: traderId, status=OPEN|RESOLVED|ALL (default ALL). */
    @GetMapping
    public List<Views.DisputeView> list(@RequestParam(required = false) Long traderId,
                                        @RequestParam(required = false) String status) {
        return disputes.list(CurrentCollector.id(), traderId, status);
    }

    @PostMapping("/{id}/resolve")
    public Views.DisputeView resolve(@PathVariable Long id, @RequestBody(required = false) ResolveRequest req) {
        return disputes.resolve(CurrentCollector.id(), id, req == null ? null : req.note());
    }
}
