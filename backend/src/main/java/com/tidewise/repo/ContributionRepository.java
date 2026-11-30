package com.tidewise.repo;

import com.tidewise.domain.Contribution;
import com.tidewise.domain.TxStatus;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

public interface ContributionRepository extends JpaRepository<Contribution, Long> {

    Optional<Contribution> findByReceiptCode(String receiptCode);

    Optional<Contribution> findByMomoReferenceId(String momoReferenceId);

    List<Contribution> findByTraderIdAndStatusAndContributionDateBetweenOrderByContributionDateAsc(
            Long traderId, TxStatus status, LocalDate from, LocalDate to);

    List<Contribution> findTop5ByTraderIdAndStatusOrderByRecordedAtDesc(Long traderId, TxStatus status);

    List<Contribution> findTop20ByTraderIdOrderByRecordedAtDesc(Long traderId);

    List<Contribution> findByCollectorIdAndContributionDateOrderByRecordedAtDesc(Long collectorId, LocalDate date);

    List<Contribution> findByTraderIdAndContributionDateAndStatusIn(Long traderId, LocalDate date, List<TxStatus> statuses);

    List<Contribution> findByStatusAndRecordedAtBefore(TxStatus status, Instant before);

    long countByTraderIdAndStatus(Long traderId, TxStatus status);

    @Query("select coalesce(sum(c.amount), 0) from Contribution c where c.cycle.id = :cycleId and c.status = com.tidewise.domain.TxStatus.COMPLETED")
    BigDecimal sumCompletedInCycle(@Param("cycleId") Long cycleId);

    @Query("select count(distinct c.contributionDate) from Contribution c where c.cycle.id = :cycleId and c.status = com.tidewise.domain.TxStatus.COMPLETED")
    long countDaysSavedInCycle(@Param("cycleId") Long cycleId);

    @Query("select coalesce(sum(c.amount), 0) from Contribution c where c.trader.id = :traderId and c.status = com.tidewise.domain.TxStatus.COMPLETED")
    BigDecimal sumCompletedForTrader(@Param("traderId") Long traderId);
}
