package com.tidewise.service;

import com.tidewise.common.ApiException;
import com.tidewise.common.Money;
import com.tidewise.common.PhoneNumbers;
import com.tidewise.domain.*;
import com.tidewise.repo.CollectorRepository;
import com.tidewise.repo.ContributionRepository;
import com.tidewise.repo.TraderRepository;
import com.tidewise.sms.SmsService;
import com.tidewise.sms.SmsTemplates;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.util.List;

@Service
public class TraderService {

    public record CreateTrader(String name, String phone, String market, String goods, BigDecimal dailyAmount) {}

    /** language: SMS language, EN or DAG (optional). */
    public record UpdateTrader(String name, String market, String goods, BigDecimal dailyAmount, String language) {}

    private final TraderRepository traders;
    private final CollectorRepository collectors;
    private final ContributionRepository contributions;
    private final CycleService cycles;
    private final ScoreService scores;
    private final SmsService sms;
    private final SmsTemplates templates;
    private final Clock clock;

    public TraderService(TraderRepository traders, CollectorRepository collectors, ContributionRepository contributions,
                         CycleService cycles, ScoreService scores, SmsService sms, SmsTemplates templates, Clock clock) {
        this.traders = traders;
        this.collectors = collectors;
        this.contributions = contributions;
        this.cycles = cycles;
        this.scores = scores;
        this.sms = sms;
        this.templates = templates;
        this.clock = clock;
    }

    @Transactional
    public Views.TraderDetail create(Long collectorId, CreateTrader req) {
        Collector collector = collectors.findById(collectorId).orElseThrow(() -> ApiException.unauthorized("Please log in again."));
        if (req.name() == null || req.name().isBlank()) throw ApiException.badRequest("Trader name is required");
        String phone = PhoneNumbers.normalize(req.phone());
        if (traders.existsByPhone(phone)) {
            throw ApiException.conflict("PHONE_TAKEN", PhoneNumbers.toLocal(phone) + " is already registered with TideWise.");
        }
        BigDecimal daily = validAmount(req.dailyAmount());

        Trader t = new Trader();
        t.setName(req.name().trim());
        t.setPhone(phone);
        t.setCollector(collector);
        t.setMarket(blankTo(req.market(), collector.getMarket()));
        t.setGoods(blankTo(req.goods(), null));
        t.setDailyAmount(daily);
        t.setJoinedOn(LocalDate.now(clock));
        t = traders.save(t);
        cycles.open(t, t.getJoinedOn());

        sms.queue(phone, "WELCOME", templates.welcome(t.getLanguage(), Names.first(t.getName()), Names.first(collector.getName()), daily));
        return detail(collectorId, t.getId());
    }

    @Transactional
    public Views.TraderDetail update(Long collectorId, Long traderId, UpdateTrader req) {
        Trader t = owned(collectorId, traderId);
        if (req.name() != null && !req.name().isBlank()) t.setName(req.name().trim());
        if (req.market() != null) t.setMarket(blankTo(req.market(), t.getMarket()));
        if (req.goods() != null) t.setGoods(blankTo(req.goods(), t.getGoods()));
        if (req.dailyAmount() != null) t.setDailyAmount(validAmount(req.dailyAmount()));
        if (req.language() != null && !req.language().isBlank()) {
            try {
                t.setLanguage(com.tidewise.domain.Language.valueOf(req.language().trim().toUpperCase()));
            } catch (IllegalArgumentException e) {
                throw ApiException.badRequest("Language must be EN or DAG");
            }
        }
        traders.save(t);
        return detail(collectorId, traderId);
    }

    /** The trader, if she saves with this collector. 404 otherwise — collectors never see each other's traders. */
    public Trader owned(Long collectorId, Long traderId) {
        Trader t = traders.findById(traderId).orElseThrow(() -> ApiException.notFound("Trader not found"));
        if (!t.getCollector().getId().equals(collectorId) || !t.isActive()) throw ApiException.notFound("Trader not found");
        return t;
    }

    @Transactional
    public List<Views.TraderSummary> list(Long collectorId) {
        return traders.findByCollectorIdAndActiveTrueOrderByNameAsc(collectorId).stream()
                .map(this::summary)
                .toList();
    }

    @Transactional
    public Views.TraderDetail detail(Long collectorId, Long traderId) {
        Trader t = owned(collectorId, traderId);
        Views.TraderSummary s = summary(t);
        List<Views.ContributionView> recent = contributions.findTop20ByTraderIdOrderByRecordedAtDesc(t.getId())
                .stream().map(ContributionService::view).toList();
        List<Views.CycleView> due = cycles.due(t.getId()).stream().map(cycles::view).toList();
        return new Views.TraderDetail(s, t.getJoinedOn(), t.getPinHash() != null,
                Money.of(contributions.sumCompletedForTrader(t.getId())), recent, due, scores.score(t));
    }

    Views.TraderSummary summary(Trader t) {
        LocalDate today = LocalDate.now(clock);
        cycles.rollOver(t, today);
        List<Contribution> todays = contributions.findByTraderIdAndContributionDateAndStatusIn(
                t.getId(), today, List.of(TxStatus.COMPLETED, TxStatus.PENDING));
        BigDecimal todayAmount = todays.stream().map(Contribution::getAmount).reduce(BigDecimal.ZERO, BigDecimal::add);
        String todayStatus = todays.isEmpty() ? "NOT_PAID"
                : todays.stream().anyMatch(c -> c.getStatus() == TxStatus.COMPLETED) ? "PAID" : "PENDING";
        Views.CycleView current = cycles.currentOpen(t.getId()).map(cycles::view).orElse(null);
        Views.ScoreResult sc = scores.score(t);
        return new Views.TraderSummary(t.getId(), t.getName(), PhoneNumbers.toLocal(t.getPhone()), t.getMarket(),
                t.getGoods(), t.getDailyAmount(), "PAID".equals(todayStatus), Money.of(todayAmount), todayStatus,
                current, cycles.due(t.getId()).size(), sc.score(), sc.band());
    }

    static BigDecimal validAmount(BigDecimal v) {
        if (v == null || v.signum() <= 0) throw ApiException.badRequest("Daily amount must be more than GHS 0");
        if (v.compareTo(BigDecimal.valueOf(5000)) > 0) throw ApiException.badRequest("Daily amount looks too high (max GHS 5,000)");
        return Money.of(v);
    }

    private static String blankTo(String v, String fallback) {
        return v == null || v.isBlank() ? fallback : v.trim();
    }
}
