package com.tidewise.service;

import com.tidewise.common.Money;
import com.tidewise.domain.Contribution;
import com.tidewise.domain.PaymentMethod;
import com.tidewise.domain.Trader;
import com.tidewise.domain.TxStatus;
import com.tidewise.repo.ContributionRepository;
import com.tidewise.repo.TraderRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

/** End-of-day reconciliation: how much cash the collector should be holding, and who hasn't paid. */
@Service
public class DayService {

    private final ContributionRepository contributions;
    private final TraderRepository traders;

    public DayService(ContributionRepository contributions, TraderRepository traders) {
        this.contributions = contributions;
        this.traders = traders;
    }

    @Transactional
    public Views.DaySummary summary(Long collectorId, LocalDate date) {
        List<Contribution> list = contributions.findByCollectorIdAndContributionDateOrderByRecordedAtDesc(collectorId, date);
        BigDecimal cash = sum(list, PaymentMethod.CASH, TxStatus.COMPLETED);
        BigDecimal momo = sum(list, PaymentMethod.MOMO, TxStatus.COMPLETED);
        BigDecimal pending = sum(list, PaymentMethod.MOMO, TxStatus.PENDING);
        Set<Long> paid = list.stream().filter(c -> c.getStatus() == TxStatus.COMPLETED)
                .map(c -> c.getTrader().getId()).collect(Collectors.toSet());
        List<Trader> all = traders.findByCollectorIdAndActiveTrueOrderByNameAsc(collectorId);
        List<String> notPaid = all.stream().filter(t -> !paid.contains(t.getId())).map(Trader::getName).toList();
        return new Views.DaySummary(date, all.size(), paid.size(), cash, momo, pending,
                (int) list.stream().filter(c -> c.getStatus() == TxStatus.COMPLETED).count(),
                notPaid, list.stream().map(ContributionService::view).toList());
    }

    private static BigDecimal sum(List<Contribution> list, PaymentMethod m, TxStatus s) {
        return Money.of(list.stream().filter(c -> c.getMethod() == m && c.getStatus() == s)
                .map(Contribution::getAmount).reduce(BigDecimal.ZERO, BigDecimal::add));
    }
}
