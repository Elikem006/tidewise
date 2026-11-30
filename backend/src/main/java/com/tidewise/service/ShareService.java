package com.tidewise.service;

import com.tidewise.common.ApiException;
import com.tidewise.common.Codes;
import com.tidewise.common.RateLimiter;
import com.tidewise.domain.LenderAccess;
import com.tidewise.domain.ShareGrant;
import com.tidewise.domain.Trader;
import com.tidewise.repo.LenderAccessRepository;
import com.tidewise.repo.ShareGrantRepository;
import com.tidewise.sms.SmsService;
import com.tidewise.sms.SmsTemplates;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

/**
 * Consent. Nobody sees a trader's record unless she creates a share code herself (USSD + PIN),
 * she can revoke it any time, and she gets an SMS every time a lender opens it.
 */
@Service
public class ShareService {

    private static final int MAX_FAILURES = 8;
    private static final long FAILURE_WINDOW_MS = Duration.ofMinutes(15).toMillis();

    private final ShareGrantRepository grants;
    private final LenderAccessRepository access;
    private final StatementService statements;
    private final RateLimiter limiter;
    private final SmsService sms;
    private final SmsTemplates templates;
    private final Clock clock;

    public ShareService(ShareGrantRepository grants, LenderAccessRepository access, StatementService statements,
                        RateLimiter limiter, SmsService sms, SmsTemplates templates, Clock clock) {
        this.grants = grants;
        this.access = access;
        this.statements = statements;
        this.limiter = limiter;
        this.sms = sms;
        this.templates = templates;
        this.clock = clock;
    }

    @Transactional
    public ShareGrant create(Trader t, int days) {
        Instant now = Instant.now(clock);
        String code;
        int tries = 0;
        do {
            code = Codes.shareCode();
            if (++tries > 20) throw new IllegalStateException("Could not generate a share code");
        } while (!grants.findByCodeAndRevokedAtIsNullAndExpiresAtAfter(code, now).isEmpty());

        ShareGrant g = new ShareGrant();
        g.setTrader(t);
        g.setCode(code);
        g.setCreatedAt(now);
        g.setExpiresAt(now.plus(Duration.ofDays(days)));
        g = grants.save(g);
        sms.queue(t.getPhone(), "SHARE_CODE", templates.shareCode(t.getLanguage(), code, LocalDate.now(clock).plusDays(days)));
        return g;
    }

    @Transactional
    public int revokeAll(Trader t) {
        Instant now = Instant.now(clock);
        List<ShareGrant> active = grants.findByTraderIdAndRevokedAtIsNullAndExpiresAtAfter(t.getId(), now);
        active.forEach(g -> g.setRevokedAt(now));
        grants.saveAll(active);
        sms.queue(t.getPhone(), "SHARE_STOPPED", templates.sharingStopped(t.getLanguage(), active.size()));
        return active.size();
    }

    public List<LenderAccess> recentViews(Trader t) {
        return access.findTop10ByGrantTraderIdOrderByViewedAtDesc(t.getId());
    }

    /** A lender opens a record with the code the trader gave them. */
    @Transactional
    public Views.LenderView open(String code, String lenderName, String ip) {
        String key = "lender:" + (ip == null ? "unknown" : ip);
        if (limiter.isBlocked(key, MAX_FAILURES, FAILURE_WINDOW_MS)) {
            throw ApiException.tooMany("Too many wrong codes. Please wait 15 minutes and try again.");
        }
        String clean = code == null ? "" : code.replaceAll("[^0-9]", "");
        if (lenderName == null || lenderName.isBlank()) throw ApiException.badRequest("Enter your institution's name");
        if (clean.length() != 6) {
            limiter.recordFailure(key, FAILURE_WINDOW_MS);
            throw ApiException.badRequest("A share code has 6 digits");
        }
        Instant now = Instant.now(clock);
        List<ShareGrant> found = grants.findByCodeAndRevokedAtIsNullAndExpiresAtAfter(clean, now);
        if (found.isEmpty()) {
            limiter.recordFailure(key, FAILURE_WINDOW_MS);
            throw ApiException.notFound("This code is not valid. It may have expired or been stopped by the trader.");
        }
        limiter.reset(key);
        ShareGrant g = found.get(0);
        String lender = lenderName.trim();

        // Tell the trader — but not on every page refresh by the same lender.
        boolean recentlyNotified = access.findTop10ByGrantTraderIdOrderByViewedAtDesc(g.getTrader().getId()).stream()
                .anyMatch(a -> a.getLenderName().equalsIgnoreCase(lender)
                        && a.getViewedAt().isAfter(now.minus(Duration.ofMinutes(30))));
        LenderAccess a = new LenderAccess();
        a.setGrant(g);
        a.setLenderName(lender);
        a.setIpAddress(ip);
        a.setViewedAt(now);
        access.save(a);
        g.setViewCount(g.getViewCount() + 1);
        grants.save(g);
        if (!recentlyNotified) {
            sms.queue(g.getTrader().getPhone(), "SHARE_VIEWED", templates.shareViewed(g.getTrader().getLanguage(), lender, now));
        }
        return new Views.LenderView(statements.build(g.getTrader()), g.getExpiresAt(), g.getViewCount());
    }
}
