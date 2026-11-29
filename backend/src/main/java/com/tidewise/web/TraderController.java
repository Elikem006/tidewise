package com.tidewise.web;

import com.tidewise.security.CurrentCollector;
import com.tidewise.service.*;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/traders")
public class TraderController {

    private final TraderService traders;
    private final PayoutService payouts;
    private final StatementService statements;

    public TraderController(TraderService traders, PayoutService payouts, StatementService statements) {
        this.traders = traders;
        this.payouts = payouts;
        this.statements = statements;
    }

    @GetMapping
    public List<Views.TraderSummary> list() {
        return traders.list(CurrentCollector.id());
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public Views.TraderDetail create(@RequestBody TraderService.CreateTrader req) {
        return traders.create(CurrentCollector.id(), req);
    }

    @GetMapping("/{id}")
    public Views.TraderDetail detail(@PathVariable Long id) {
        return traders.detail(CurrentCollector.id(), id);
    }

    @PatchMapping("/{id}")
    public Views.TraderDetail update(@PathVariable Long id, @RequestBody TraderService.UpdateTrader req) {
        return traders.update(CurrentCollector.id(), id, req);
    }

    @PostMapping("/{id}/payout")
    public Views.PayoutView payout(@PathVariable Long id, @RequestBody(required = false) PayoutService.PayoutRequest req) {
        return payouts.payout(CurrentCollector.id(), id, req);
    }

    /** The collector can preview exactly what a lender would see. */
    @GetMapping("/{id}/statement")
    public Views.Statement statement(@PathVariable Long id) {
        return statements.build(traders.owned(CurrentCollector.id(), id));
    }
}
