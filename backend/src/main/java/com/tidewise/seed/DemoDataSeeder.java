package com.tidewise.seed;

import com.tidewise.common.Codes;
import com.tidewise.common.Money;
import com.tidewise.common.PhoneNumbers;
import com.tidewise.common.TideWiseProperties;
import com.tidewise.domain.*;
import com.tidewise.repo.*;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.*;
import java.util.*;

/**
 * SAMPLE DATA ONLY — made-up collectors and traders for the hackathon demo.
 *
 * Builds about six months of history with different saving habits (steady, irregular, declining,
 * brand new) so the score has something real to show. Today is left empty so the live demo can
 * record today's payments. Runs once, only when the database has no collectors.
 *
 * Demo logins (password for all: tidewise123):
 *   0244000001  Hajia Amina Iddrisu — Tamale Central Market (fee: one day per cycle)
 *   0244000002  Mariama Alhassan    — Aboabo Market, Tamale (fee: 3.33%)
 *   0244000003  Adwoa Serwaa        — Kejetia Market, Kumasi
 * Demo trader for USSD: Fatima Abdulai 0241000101, PIN 1234, share code 482913.
 * Disputes demo: Ayishetu Mohammed (0241000102) has one OPEN problem report, share code 615204;
 * Memunatu Alhassan (0241000104) has one RESOLVED report.
 */
@Component
public class DemoDataSeeder implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(DemoDataSeeder.class);
    public static final String DEMO_PASSWORD = "tidewise123";
    public static final String DEMO_SHARE_CODE = "482913";
    /** Opens Ayishetu's record on the lender page: shows a trader with an open dispute. */
    public static final String DEMO_DISPUTE_SHARE_CODE = "615204";

    enum Habit {
        STRONG(0.96), GOOD(0.86), FAIR(0.72), IRREGULAR(0.5), DECLINING(0.92), NEW(0.9);
        final double p;
        Habit(double p) { this.p = p; }
    }

    record T(String name, String phone, String goods, int daily, Habit habit, int daysAgo, boolean leaveDue, boolean pin) {}

    private final TideWiseProperties props;
    private final CollectorRepository collectors;
    private final TraderRepository traders;
    private final SavingsCycleRepository cycles;
    private final ContributionRepository contributions;
    private final PayoutRepository payouts;
    private final ShareGrantRepository grants;
    private final DisputeRepository disputes;
    private final PasswordEncoder encoder;
    private final Clock clock;

    public DemoDataSeeder(TideWiseProperties props, CollectorRepository collectors, TraderRepository traders,
                          SavingsCycleRepository cycles, ContributionRepository contributions, PayoutRepository payouts,
                          ShareGrantRepository grants, DisputeRepository disputes, PasswordEncoder encoder, Clock clock) {
        this.props = props;
        this.collectors = collectors;
        this.traders = traders;
        this.cycles = cycles;
        this.contributions = contributions;
        this.payouts = payouts;
        this.grants = grants;
        this.disputes = disputes;
        this.encoder = encoder;
        this.clock = clock;
    }

    @Override
    @Transactional
    public void run(ApplicationArguments args) {
        if (props.seed() == null || !props.seed().enabled() || collectors.count() > 0) return;
        long t0 = System.currentTimeMillis();
        Random rng = new Random(2026);
        Set<String> receipts = new HashSet<>();
        LocalDate today = LocalDate.now(clock);

        Collector amina = collector("Hajia Amina Iddrisu", "0244000001", "Tamale Central Market", FeePolicy.ONE_DAY_PER_CYCLE, null);
        Collector mariama = collector("Mariama Alhassan", "0244000002", "Aboabo Market, Tamale", FeePolicy.PERCENT, new BigDecimal("3.33"));
        Collector adwoa = collector("Adwoa Serwaa", "0244000003", "Kejetia Market, Kumasi", FeePolicy.ONE_DAY_PER_CYCLE, null);

        List<T> aminaTraders = List.of(
                new T("Fatima Abdulai", "0241000101", "Yam", 20, Habit.STRONG, 182, false, true),
                new T("Ayishetu Mohammed", "0241000102", "Maize", 15, Habit.GOOD, 175, false, false),
                new T("Rahinatu Issah", "0241000103", "Onions", 10, Habit.IRREGULAR, 168, false, false),
                new T("Memunatu Alhassan", "0241000104", "Shea butter", 25, Habit.STRONG, 160, false, false),
                new T("Sanatu Yakubu", "0241000105", "Groundnuts", 10, Habit.NEW, 18, false, false),
                new T("Hawa Seidu", "0241000106", "Rice", 30, Habit.GOOD, 155, true, false),
                new T("Zenabu Fuseini", "0241000107", "Tomatoes", 10, Habit.DECLINING, 170, false, false),
                new T("Abiba Sulemana", "0241000108", "Pepper", 5, Habit.FAIR, 140, false, false),
                new T("Mariama Ibrahim", "0241000109", "Beans", 15, Habit.STRONG, 120, false, false),
                new T("Amina Tahiru", "0241000110", "Dawadawa", 10, Habit.GOOD, 100, false, false),
                new T("Salamatu Abukari", "0241000111", "Millet", 20, Habit.FAIR, 90, false, false),
                new T("Asana Mahama", "0241000112", "Yam", 50, Habit.GOOD, 182, false, false),
                new T("Fuseina Dawuda", "0241000113", "Maize", 15, Habit.IRREGULAR, 75, false, false),
                new T("Rukaya Iddi", "0241001000", "Onions", 10, Habit.GOOD, 60, false, false) // MoMo test: number ending 000 declines
        );
        List<T> mariamaTraders = List.of(
                new T("Mary Akanbong", "0241000201", "Shea butter", 20, Habit.STRONG, 182, false, false),
                new T("Asibi Atiah", "0241000202", "Groundnuts", 10, Habit.GOOD, 150, false, false),
                new T("Talata Ayamga", "0241000203", "Millet", 10, Habit.FAIR, 130, false, false),
                new T("Hajara Bukari", "0241000204", "Rice", 25, Habit.GOOD, 160, false, false),
                new T("Wumpini Alhassan", "0241000205", "Tomatoes", 10, Habit.IRREGULAR, 110, false, false),
                new T("Napari Sumani", "0241000206", "Yam", 30, Habit.STRONG, 175, false, false),
                new T("Barikisu Osman", "0241000207", "Beans", 15, Habit.DECLINING, 165, false, false),
                new T("Damata Sule", "0241000208", "Pepper", 5, Habit.GOOD, 95, false, false),
                new T("Habiba Nuhu", "0241000209", "Maize", 20, Habit.FAIR, 80, false, false),
                new T("Sala Mumuni", "0241000210", "Onions", 10, Habit.NEW, 12, false, false)
        );
        List<T> adwoaTraders = List.of(
                new T("Akosua Mensah", "0241000301", "Yam (from Tamale)", 40, Habit.STRONG, 182, false, false),
                new T("Abena Owusu", "0241000302", "Onions (from Bawku)", 30, Habit.GOOD, 170, false, false),
                new T("Yaa Boateng", "0241000303", "Maize (from Ejura)", 25, Habit.FAIR, 150, false, false),
                new T("Afia Frimpong", "0241000304", "Shea butter", 20, Habit.GOOD, 140, false, false),
                new T("Comfort Agyeman", "0241000305", "Groundnuts", 15, Habit.IRREGULAR, 120, false, false),
                new T("Ama Konadu", "0241000306", "Rice", 35, Habit.STRONG, 100, false, false)
        );

        int count = 0;
        for (var e : Map.of(amina, aminaTraders, mariama, mariamaTraders, adwoa, adwoaTraders).entrySet()) {
            for (T spec : e.getValue()) {
                seedTrader(e.getKey(), spec, today, rng, receipts);
                count++;
            }
        }

        // A ready-made share code for the hero trader, so the lender view can be demoed without USSD.
        Trader fatima = traders.findByPhone(PhoneNumbers.normalize("0241000101")).orElseThrow();
        ShareGrant g = new ShareGrant();
        g.setTrader(fatima);
        g.setCode(DEMO_SHARE_CODE);
        g.setCreatedAt(Instant.now(clock));
        g.setExpiresAt(Instant.now(clock).plus(Duration.ofDays(30)));
        grants.save(g);

        seedDisputes();

        log.info("Seeded SAMPLE data: 3 collectors, {} traders, {} contributions in {} ms",
                count, contributions.count(), System.currentTimeMillis() - t0);
    }

    /** One OPEN and one RESOLVED problem report (never on Fatima, whose demo flow must stay unchanged). */
    private void seedDisputes() {
        Trader ayishetu = traders.findByPhone(PhoneNumbers.normalize("0241000102")).orElseThrow();
        Trader memunatu = traders.findByPhone(PhoneNumbers.normalize("0241000104")).orElseThrow();
        Instant now = Instant.now(clock);

        List<Contribution> a = contributions.findTop5ByTraderIdAndStatusOrderByRecordedAtDesc(ayishetu.getId(), TxStatus.COMPLETED);
        if (a.size() >= 2) {
            Dispute open = new Dispute();
            open.setPayment(a.get(1));
            open.setTrader(ayishetu);
            open.setCollector(ayishetu.getCollector());
            open.setReason(Dispute.Reason.WRONG_AMOUNT);
            open.setStatus(Dispute.Status.OPEN);
            open.setCreatedAt(now.minus(Duration.ofHours(20)));
            disputes.save(open);
        }
        List<Contribution> m = contributions.findTop5ByTraderIdAndStatusOrderByRecordedAtDesc(memunatu.getId(), TxStatus.COMPLETED);
        if (m.size() >= 4) {
            Dispute done = new Dispute();
            done.setPayment(m.get(3));
            done.setTrader(memunatu);
            done.setCollector(memunatu.getCollector());
            done.setReason(Dispute.Reason.NOT_PAID);
            done.setStatus(Dispute.Status.RESOLVED);
            done.setCreatedAt(now.minus(Duration.ofDays(4)));
            done.setResolvedAt(now.minus(Duration.ofDays(3)));
            done.setResolutionNote("Checked with Memunatu at her stall: she had paid, the entry is correct.");
            disputes.save(done);
        }

        ShareGrant g = new ShareGrant();
        g.setTrader(ayishetu);
        g.setCode(DEMO_DISPUTE_SHARE_CODE);
        g.setCreatedAt(now);
        g.setExpiresAt(now.plus(Duration.ofDays(30)));
        grants.save(g);
    }

    private Collector collector(String name, String phone, String market, FeePolicy policy, BigDecimal pct) {
        Collector c = new Collector();
        c.setName(name);
        c.setPhone(PhoneNumbers.normalize(phone));
        c.setPasswordHash(encoder.encode(DEMO_PASSWORD));
        c.setMarket(market);
        c.setFeePolicy(policy);
        c.setFeePercent(pct);
        c.setCycleLengthDays(31);
        return collectors.save(c);
    }

    private void seedTrader(Collector col, T spec, LocalDate today, Random rng, Set<String> receipts) {
        Trader t = new Trader();
        t.setName(spec.name());
        t.setPhone(PhoneNumbers.normalize(spec.phone()));
        t.setCollector(col);
        t.setMarket(col.getMarket());
        t.setGoods(spec.goods());
        t.setDailyAmount(Money.of(spec.daily()));
        // Hawa's cycles are aligned so one ended yesterday and is waiting for payout (demo of the payout flow).
        LocalDate joined = spec.leaveDue() ? today.minusDays(31L * 5) : today.minusDays(spec.daysAgo());
        t.setJoinedOn(joined);
        t.setCreatedAt(joined.atTime(8, 0).atZone(ZoneId.of("Africa/Accra")).toInstant());
        if (spec.pin()) t.setPinHash(encoder.encode("1234"));
        t = traders.save(t);

        int len = col.getCycleLengthDays();
        SavingsCycle cycle = newCycle(t, joined, len);
        BigDecimal cycleTotal = BigDecimal.ZERO;
        long totalDays = Duration.between(joined.atStartOfDay(), today.atStartOfDay()).toDays();
        boolean inGap = false;

        for (LocalDate d = joined; d.isBefore(today); d = d.plusDays(1)) {
            if (d.isAfter(cycle.getEndDate())) {
                if (cycleTotal.signum() == 0) {
                    // Nothing saved: same rule as CycleService — slide the empty cycle forward.
                    cycle.setStartDate(cycle.getEndDate().plusDays(1));
                    cycle.setEndDate(cycle.getStartDate().plusDays(len - 1));
                    cycles.save(cycle);
                } else {
                    boolean lastEnded = !cycle.getEndDate().plusDays(len).isBefore(today);
                    closeCycle(t, col, cycle, cycleTotal, spec.leaveDue() && lastEnded, rng);
                    cycle = newCycle(t, cycle.getEndDate().plusDays(1), len);
                    cycleTotal = BigDecimal.ZERO;
                }
            }
            if (d.getDayOfWeek() == DayOfWeek.SUNDAY) continue;

            double p = spec.habit().p;
            long dayIndex = Duration.between(joined.atStartOfDay(), d.atStartOfDay()).toDays();
            if (spec.habit() == Habit.DECLINING && dayIndex > totalDays - 60) p = 0.5;
            if (spec.habit() == Habit.IRREGULAR) {
                // Irregular savers miss whole stretches (illness, travel to the farm), not random single days.
                if (!inGap && rng.nextDouble() < 0.06) inGap = true;
                else if (inGap && rng.nextDouble() < 0.25) inGap = false;
                if (inGap) continue;
                p = 0.75;
            }
            if (rng.nextDouble() > p) continue;

            BigDecimal amount = t.getDailyAmount();
            if (rng.nextDouble() < 0.04) amount = amount.multiply(BigDecimal.valueOf(2)); // paid for yesterday too
            if (spec.habit() == Habit.DECLINING && dayIndex > totalDays - 60 && rng.nextBoolean()) {
                amount = Money.of(Math.max(5, amount.doubleValue() / 2));
            }
            Contribution c = new Contribution();
            c.setTrader(t);
            c.setCollector(col);
            c.setCycle(cycle);
            c.setAmount(Money.of(amount));
            c.setMethod(rng.nextDouble() < 0.3 ? PaymentMethod.MOMO : PaymentMethod.CASH);
            c.setStatus(TxStatus.COMPLETED);
            c.setContributionDate(d);
            c.setRecordedAt(d.atTime(7 + rng.nextInt(10), rng.nextInt(60)).atZone(ZoneId.of("Africa/Accra")).toInstant());
            String code;
            do { code = Codes.receipt(); } while (!receipts.add(code));
            c.setReceiptCode(code);
            if (c.getMethod() == PaymentMethod.MOMO) c.setMomoReferenceId(UUID.randomUUID().toString());
            contributions.save(c);
            cycleTotal = cycleTotal.add(c.getAmount());
        }
        // The cycle that ends today or later stays OPEN for live payments.
        if (cycle.getEndDate().isBefore(today) && cycleTotal.signum() > 0) {
            closeCycle(t, col, cycle, cycleTotal, spec.leaveDue(), rng);
            newCycle(t, cycle.getEndDate().plusDays(1), len);
        }
    }

    private SavingsCycle newCycle(Trader t, LocalDate start, int len) {
        SavingsCycle c = new SavingsCycle();
        c.setTrader(t);
        c.setStartDate(start);
        c.setEndDate(start.plusDays(len - 1));
        c.setStatus(CycleStatus.OPEN);
        return cycles.save(c);
    }

    private void closeCycle(Trader t, Collector col, SavingsCycle c, BigDecimal total, boolean leaveDue, Random rng) {
        BigDecimal fee = col.getFeePolicy() == FeePolicy.PERCENT
                ? total.multiply(col.getFeePercent()).divide(BigDecimal.valueOf(100), 2, java.math.RoundingMode.HALF_UP)
                : t.getDailyAmount().min(total);
        c.setTotalSaved(Money.of(total));
        c.setFee(Money.of(fee));
        c.setPayoutAmount(Money.of(total.subtract(fee)));
        if (leaveDue) {
            c.setStatus(CycleStatus.DUE);
            cycles.save(c);
            return;
        }
        c.setStatus(CycleStatus.PAID_OUT);
        c.setClosedAt(c.getEndDate().plusDays(1).atTime(10, 0).atZone(ZoneId.of("Africa/Accra")).toInstant());
        cycles.save(c);

        Payout p = new Payout();
        p.setCycle(c);
        p.setTrader(t);
        p.setGrossAmount(c.getTotalSaved());
        p.setFee(c.getFee());
        p.setNetAmount(c.getPayoutAmount());
        p.setMethod(rng.nextDouble() < 0.4 ? PaymentMethod.MOMO : PaymentMethod.CASH);
        p.setStatus(TxStatus.COMPLETED);
        p.setCreatedAt(c.getClosedAt());
        payouts.save(p);
    }
}
