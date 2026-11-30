package com.tidewise.service;

import com.tidewise.common.TideWiseProperties;
import com.tidewise.domain.Trader;
import com.tidewise.repo.ContributionRepository;
import com.tidewise.repo.TraderRepository;
import com.tidewise.sms.SmsService;
import com.tidewise.sms.SmsTemplates;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.util.Set;

/**
 * Optional missed-day reminder (NUDGE_ENABLED, off by default). At 18:00 Accra time, a trader who saved at least
 * once in the last 7 days but has no payment today gets one short SMS, through the normal outbox / Africa's Talking.
 * At most once per day per trader; never on Sundays (not a market day).
 */
@Service
public class NudgeService {

    private static final Logger log = LoggerFactory.getLogger(NudgeService.class);

    private final ContributionRepository contributions;
    private final TraderRepository traders;
    private final SmsService sms;
    private final SmsTemplates templates;
    private final Clock clock;
    private final boolean enabled;

    public NudgeService(ContributionRepository contributions, TraderRepository traders, SmsService sms,
                        SmsTemplates templates, Clock clock, TideWiseProperties props) {
        this.contributions = contributions;
        this.traders = traders;
        this.sms = sms;
        this.templates = templates;
        this.clock = clock;
        this.enabled = props.nudge() != null && props.nudge().enabled();
    }

    /** 18:00 every day, Accra time. Does nothing unless NUDGE_ENABLED=true. */
    @Scheduled(cron = "0 0 18 * * *", zone = "Africa/Accra")
    @Transactional
    public void scheduled() {
        runIfEnabled();
    }

    /** Returns how many reminders were sent (0 when the feature is off). */
    @Transactional
    public int runIfEnabled() {
        if (!enabled) return 0;
        int n = send(LocalDate.now(clock));
        log.info("Missed-day reminders sent: {}", n);
        return n;
    }

    /** Sends today's reminders regardless of the flag (tests and manual runs). */
    @Transactional
    public int sendNudges(LocalDate today) {
        return send(today);
    }

    private int send(LocalDate today) {
        if (today.getDayOfWeek() == DayOfWeek.SUNDAY) return 0;
        Set<Long> ids = new java.util.HashSet<>(contributions.traderIdsSavedBetween(today.minusDays(7), today.minusDays(1)));
        ids.removeAll(contributions.traderIdsPaidOn(today));
        int sent = 0;
        for (Long id : ids) {
            Trader t = traders.findById(id).orElse(null);
            if (t == null || !t.isActive() || today.equals(t.getLastNudgedOn())) continue;
            t.setLastNudgedOn(today);
            traders.save(t);
            sms.queue(t.getPhone(), "NUDGE", templates.nudge(t.getLanguage(), Names.first(t.getName()),
                    Names.first(t.getCollector().getName())));
            sent++;
        }
        return sent;
    }
}
