package com.tidewise.web;

import com.tidewise.security.CurrentCollector;
import com.tidewise.service.ContributionService;
import com.tidewise.service.DayService;
import com.tidewise.service.Views;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

import java.time.Clock;
import java.time.LocalDate;
import java.util.List;

@RestController
public class ContributionController {

    private final ContributionService contributions;
    private final DayService days;
    private final Clock clock;

    public ContributionController(ContributionService contributions, DayService days, Clock clock) {
        this.contributions = contributions;
        this.days = days;
        this.clock = clock;
    }

    @PostMapping("/api/contributions")
    @ResponseStatus(HttpStatus.CREATED)
    public Views.RecordResult record(@RequestBody ContributionService.RecordRequest req) {
        return contributions.record(CurrentCollector.id(), req);
    }

    /** Poll this after a MoMo request until status is COMPLETED or FAILED. */
    @GetMapping("/api/contributions/{id}")
    public Views.ContributionView get(@PathVariable Long id) {
        return contributions.refresh(CurrentCollector.id(), id);
    }

    /** The full receipt (cycle totals and the SMS text) for a payment, e.g. once MoMo completes. */
    @GetMapping("/api/contributions/{id}/receipt")
    public Views.RecordResult receipt(@PathVariable Long id) {
        return contributions.receipt(CurrentCollector.id(), id);
    }

    @GetMapping("/api/contributions")
    public List<Views.ContributionView> forDay(@RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date) {
        return contributions.forDay(CurrentCollector.id(), date == null ? LocalDate.now(clock) : date);
    }

    @GetMapping("/api/day-summary")
    public Views.DaySummary daySummary(@RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date) {
        return days.summary(CurrentCollector.id(), date == null ? LocalDate.now(clock) : date);
    }
}
